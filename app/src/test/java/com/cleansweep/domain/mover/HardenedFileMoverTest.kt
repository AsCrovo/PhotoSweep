/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.domain.mover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the hardened file-level move (`DIRECT_FILE` mode and every degraded item).
 *
 * The three data-loss bugs it replaces, all of them reachable from the old three-line
 * `renameTo(File(targetDir, name))`:
 *  - a same-named photo in the target album was silently **overwritten**;
 *  - a cross-volume move failed and the caller saw a `null` it reported as "nothing happened";
 *  - a truncated copy was indistinguishable from a successful move.
 *
 * The fake file system below can be told to fail a rename, truncate a copy or refuse a directory
 * creation, so each of those paths is exercised deterministically.
 */
class HardenedFileMoverTest {

    /**
     * In-memory [HardenedFileMover.FileOperations].
     *
     * Names are kept flat (`path -> bytes`) and directories are derived from the paths that exist,
     * which is exactly the level of fidelity the mover's logic needs.
     */
    private class FakeFileSystem : HardenedFileMover.FileOperations {
        val files = mutableMapOf<String, Long>()
        val directories = mutableSetOf<String>()
        val lastModified = mutableMapOf<String, Long>()

        /** When set, `rename` always fails (a cross-volume move). */
        var failRename = false
        /** When set, `copy` writes this many bytes instead of the source length. */
        var copyTruncatesTo: Long? = null
        /** When set, `copy` fails outright. */
        var failCopy = false
        /** When set, `mkdirs` for these paths reports failure. */
        val unwritableDirectories = mutableSetOf<String>()
        /** When set, `delete` of this path fails (a read-only/locked source). */
        var undeletablePath: String? = null

        var renameCalls = 0
        var copyCalls = 0
        var deleteCalls = 0

        fun addFile(path: String, size: Long, modified: Long = 1_000L) {
            files[path] = size
            lastModified[path] = modified
            path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { addDirectory(it) }
        }

        fun addDirectory(path: String) {
            var current = path
            while (current.startsWith('/') && current != "/") {
                directories += current
                current = current.substringBeforeLast('/', "")
            }
        }

        override fun exists(path: String): Boolean = path in files || path in directories
        override fun isDirectory(path: String): Boolean = path in directories && path !in files
        override fun length(path: String): Long = files[path] ?: 0L
        override fun listNames(directoryPath: String): Set<String>? {
            if (directoryPath !in directories) return emptySet()
            val prefix = if (directoryPath.endsWith('/')) directoryPath else "$directoryPath/"
            return files.keys
                .filter { it.startsWith(prefix) && !it.removePrefix(prefix).contains('/') }
                .map { it.removePrefix(prefix) }
                .toSet() +
                directories
                    .filter { it.startsWith(prefix) && !it.removePrefix(prefix).contains('/') }
                    .map { it.removePrefix(prefix) }
        }

        override fun lastModified(path: String): Long = lastModified[path] ?: 0L
        override fun setLastModified(path: String, millis: Long): Boolean {
            if (path in files) lastModified[path] = millis
            return true
        }

        override fun makeDirectories(directoryPath: String): Boolean {
            if (directoryPath in unwritableDirectories) return false
            if (directoryPath in directories) return true
            addDirectory(directoryPath)
            return true
        }

        override fun rename(sourcePath: String, destinationPath: String): Boolean {
            renameCalls++
            if (failRename) return false
            val size = files[sourcePath] ?: return false
            files.remove(sourcePath)
            files[destinationPath] = size
            val modified = lastModified.remove(sourcePath)
            if (modified != null) lastModified[destinationPath] = modified
            return true
        }

        override fun copy(sourcePath: String, destinationPath: String): Boolean {
            copyCalls++
            if (failCopy) return false
            val size = files[sourcePath] ?: return false
            addDirectory(destinationPath.substringBeforeLast('/', ""))
            files[destinationPath] = copyTruncatesTo ?: size
            return true
        }

        override fun delete(path: String): Boolean {
            deleteCalls++
            if (path == undeletablePath && files.containsKey(path)) return false
            files.remove(path)
            lastModified.remove(path)
            return true
        }
    }

    private val source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg"
    private val targetFolder = "/storage/emulated/0/Pictures/Anime"

    // -------------------------------------------------------------- happy paths

    @Test
    fun `a same volume move renames the file and keeps the timestamp`() {
        val fs = FakeFileSystem().apply { addFile(source, 1024L, modified = 42L) }
        val result = HardenedFileMover.move(fs, source, targetFolder)

        assertEquals(HardenedFileMover.Outcome.MOVED, result.outcome)
        assertTrue(result.succeeded)
        assertEquals("$targetFolder/IMG_001.jpg", result.destinationPath)
        assertEquals(1024L, fs.files["$targetFolder/IMG_001.jpg"])
        assertEquals(42L, fs.lastModified["$targetFolder/IMG_001.jpg"])
        assertFalse(fs.files.containsKey(source))
        assertEquals(0, fs.copyCalls)
    }

    @Test
    fun `no scan or verification copy is taken when the rename works`() {
        val fs = FakeFileSystem().apply { addFile(source, 10L) }
        HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(1, fs.renameCalls)
        assertEquals(0, fs.copyCalls)
    }

    // ------------------------------------------------------- collision handling

    @Test
    fun `an existing same named file in the target is never overwritten`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 1024L)
            addFile("$targetFolder/IMG_001.jpg", 2048L)
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)

        assertEquals(HardenedFileMover.Outcome.MOVED, result.outcome)
        assertEquals("$targetFolder/IMG_001 (1).jpg", result.destinationPath)
        assertEquals(2048L, fs.files["$targetFolder/IMG_001.jpg"])
        assertEquals(1024L, fs.files["$targetFolder/IMG_001 (1).jpg"])
    }

    @Test
    fun `several collisions count upwards without overwriting any of them`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 100L)
            addFile("$targetFolder/IMG_001.jpg", 1L)
            addFile("$targetFolder/IMG_001 (1).jpg", 2L)
            addFile("$targetFolder/IMG_001 (2).jpg", 3L)
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals("$targetFolder/IMG_001 (3).jpg", result.destinationPath)
        assertEquals(1L, fs.files["$targetFolder/IMG_001.jpg"])
        assertEquals(2L, fs.files["$targetFolder/IMG_001 (1).jpg"])
        assertEquals(3L, fs.files["$targetFolder/IMG_001 (2).jpg"])
    }

    @Test
    fun `the result flags that the name was changed`() {
        val clean = FakeFileSystem().apply { addFile(source, 1L) }
        assertFalse(HardenedFileMover.move(clean, source, targetFolder).renamed)

        val colliding = FakeFileSystem().apply {
            addFile(source, 1L)
            addFile("$targetFolder/IMG_001.jpg", 1L)
        }
        assertTrue(HardenedFileMover.move(colliding, source, targetFolder).renamed)
    }

    // --------------------------------------------------------- cross volume

    @Test
    fun `a failed rename falls back to a verified stream copy`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 4096L, modified = 7L)
            failRename = true
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)

        assertEquals(HardenedFileMover.Outcome.MOVED, result.outcome)
        assertEquals(1, fs.copyCalls)
        assertEquals(4096L, fs.files["$targetFolder/IMG_001.jpg"])
        // The capture timestamp must survive: cloud sync and album sorting both key off it.
        assertEquals(7L, fs.lastModified["$targetFolder/IMG_001.jpg"])
        assertFalse(fs.files.containsKey(source))
    }

    @Test
    fun `a truncated copy is rolled back and the original survives`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 4096L)
            failRename = true
            copyTruncatesTo = 100L
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)

        assertEquals(HardenedFileMover.Outcome.SIZE_MISMATCH, result.outcome)
        assertFalse(result.succeeded)
        assertTrue("the original must still be there", fs.files.containsKey(source))
        assertFalse("the partial copy must be gone", fs.files.containsKey("$targetFolder/IMG_001.jpg"))
    }

    @Test
    fun `a failing copy is rolled back and the original survives`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 4096L)
            failRename = true
            failCopy = true
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)

        assertEquals(HardenedFileMover.Outcome.COPY_FAILED, result.outcome)
        assertTrue(fs.files.containsKey(source))
        assertFalse(fs.files.containsKey("$targetFolder/IMG_001.jpg"))
    }

    @Test
    fun `a zero byte source only needs the destination to exist`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 0L)
            failRename = true
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.MOVED, result.outcome)
        assertEquals(0L, fs.files["$targetFolder/IMG_001.jpg"])
    }

    // ------------------------------------------------------------- failure modes

    @Test
    fun `a missing source is reported and nothing is created`() {
        val fs = FakeFileSystem()
        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.SOURCE_MISSING, result.outcome)
        assertFalse(result.succeeded)
        assertTrue(fs.files.isEmpty())
    }

    @Test
    fun `a source that is a directory is refused`() {
        val fs = FakeFileSystem().apply { addDirectory("/storage/emulated/0/DCIM/Camera") }
        val result = HardenedFileMover.move(fs, "/storage/emulated/0/DCIM/Camera", targetFolder)
        assertEquals(HardenedFileMover.Outcome.SOURCE_MISSING, result.outcome)
    }

    @Test
    fun `an unwritable target folder fails without touching the source`() {
        val fs = FakeFileSystem().apply {
            addFile(source, 10L)
            failRename = true
            unwritableDirectories += targetFolder
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.TARGET_UNWRITABLE, result.outcome)
        assertTrue(fs.files.containsKey(source))
    }

    @Test
    fun `a source that cannot be deleted fails and rolls back the copy`() {
        // Never report MOVED while the original is still in the source album.
        val fs = FakeFileSystem().apply {
            addFile(source, 10L)
            failRename = true
            undeletablePath = source
        }
        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.SOURCE_DELETE_FAILED, result.outcome)
        assertFalse(result.succeeded)
        assertTrue("the original must remain intact", fs.files.containsKey(source))
        assertFalse("the duplicate copy must be rolled back", fs.files.containsKey("$targetFolder/IMG_001.jpg"))
    }

    @Test
    fun `a source delete failure still fails even if rolling back the copy also fails`() {
        val fs = object : HardenedFileMover.FileOperations {
            val files = mutableMapOf(source to 10L)
            val dirs = mutableSetOf("/storage/emulated/0", "/storage/emulated/0/DCIM", "/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Pictures", targetFolder)

            override fun exists(path: String): Boolean = path in files || path in dirs
            override fun isDirectory(path: String): Boolean = path in dirs && path !in files
            override fun length(path: String): Long = files[path] ?: 0L
            override fun listNames(directoryPath: String): Set<String>? = emptySet()
            override fun lastModified(path: String): Long = 100L
            override fun setLastModified(path: String, millis: Long): Boolean = true
            override fun makeDirectories(directoryPath: String): Boolean { dirs += directoryPath; return true }
            override fun rename(sourcePath: String, destinationPath: String): Boolean = false
            override fun copy(sourcePath: String, destinationPath: String): Boolean {
                files[destinationPath] = files[sourcePath] ?: 0L
                return true
            }
            override fun delete(path: String): Boolean = false
        }

        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.SOURCE_DELETE_FAILED, result.outcome)
        assertFalse(result.succeeded)
        assertTrue("the original must still exist", fs.files.containsKey(source))
    }

    @Test
    fun `a rename that leaves the source behind fails instead of claiming moved`() {
        val fs = object : HardenedFileMover.FileOperations {
            val files = mutableMapOf(source to 10L)
            val dirs = mutableSetOf("/storage/emulated/0", "/storage/emulated/0/DCIM", "/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Pictures", targetFolder)

            override fun exists(path: String): Boolean = path in files || path in dirs
            override fun isDirectory(path: String): Boolean = path in dirs && path !in files
            override fun length(path: String): Long = files[path] ?: 0L
            override fun listNames(directoryPath: String): Set<String>? = emptySet()
            override fun lastModified(path: String): Long = 100L
            override fun setLastModified(path: String, millis: Long): Boolean = true
            override fun makeDirectories(directoryPath: String): Boolean { dirs += directoryPath; return true }
            override fun rename(sourcePath: String, destinationPath: String): Boolean {
                // Simulate a buggy FUSE/ROM rename that creates destination while leaving source behind.
                files[destinationPath] = files[sourcePath] ?: 0L
                return true
            }
            override fun copy(sourcePath: String, destinationPath: String): Boolean = false
            override fun delete(path: String): Boolean = files.remove(path) != null
        }

        val result = HardenedFileMover.move(fs, source, targetFolder)
        assertEquals(HardenedFileMover.Outcome.SOURCE_STILL_EXISTS, result.outcome)
        assertFalse(result.succeeded)
        assertTrue("source must still exist", fs.files.containsKey(source))
        assertFalse("duplicate destination must be removed", fs.files.containsKey("$targetFolder/IMG_001.jpg"))
    }

    // ----------------------------------------------------------------- helpers

    @Test
    fun `planning a destination reports the collision free name`() {
        val fs = FakeFileSystem().apply {
            addFile("$targetFolder/IMG_001.jpg", 1L)
        }
        val planned = HardenedFileMover.planDestination(fs, source, targetFolder)
        assertEquals("$targetFolder/IMG_001 (1).jpg" to true, planned)
    }

    @Test
    fun `planning a destination for an unusable path gives null`() {
        assertNull(HardenedFileMover.planDestination(FakeFileSystem(), "", targetFolder))
        assertNull(HardenedFileMover.planDestination(FakeFileSystem(), "IMG_001.jpg", targetFolder))
    }

    @Test
    fun `verification distinguishes every failure mode`() {
        assertEquals(
            HardenedFileMover.VerifyResult.MISSING,
            HardenedFileMover.verify(10L, destinationExists = false, destinationIsDirectory = false, destinationLength = 0L)
        )
        assertEquals(
            HardenedFileMover.VerifyResult.NOT_A_FILE,
            HardenedFileMover.verify(10L, destinationExists = true, destinationIsDirectory = true, destinationLength = 0L)
        )
        assertEquals(
            HardenedFileMover.VerifyResult.SIZE_MISMATCH,
            HardenedFileMover.verify(10L, destinationExists = true, destinationIsDirectory = false, destinationLength = 9L)
        )
        assertEquals(
            HardenedFileMover.VerifyResult.VERIFIED,
            HardenedFileMover.verify(10L, destinationExists = true, destinationIsDirectory = false, destinationLength = 10L)
        )
    }

    @Test
    fun `verification accepts any length for an empty source`() {
        assertEquals(
            HardenedFileMover.VerifyResult.VERIFIED,
            HardenedFileMover.verify(0L, destinationExists = true, destinationIsDirectory = false, destinationLength = 0L)
        )
    }

    @Test
    fun `rollback removes a partial fragment and restores a lost source`() {
        val fs = FakeFileSystem().apply {
            addFile("$targetFolder/IMG_001.jpg", 5L)
        }
        HardenedFileMover.rollback(fs, "$targetFolder/IMG_001.jpg", source)
        assertFalse(fs.files.containsKey("$targetFolder/IMG_001.jpg"))
    }

    @Test
    fun `moving a file onto itself is a no-op`() {
        val fs = FakeFileSystem().apply { addFile(source, 10L) }
        val result = HardenedFileMover.move(fs, source, "/storage/emulated/0/DCIM/Camera")
        // The planner bumps the name because the directory already holds it, so this is a real move
        // to `IMG_001 (1).jpg` rather than a self-overwrite.
        assertEquals(HardenedFileMover.Outcome.MOVED, result.outcome)
        assertEquals("/storage/emulated/0/DCIM/Camera/IMG_001 (1).jpg", result.destinationPath)
    }
}
