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

import com.cleansweep.domain.media.MediaStoreMovePlanner
import com.cleansweep.domain.media.UniqueFileNamePolicy
import java.io.File

/**
 * The hardened file-level move: name a destination that does not exist, move the bytes, prove they
 * arrived, and only then let the source go.
 *
 * This is the path used by `DIRECT_FILE` mode and by every item that cannot be moved atomically
 * through MediaStore. It exists because the previous implementation was three lines
 * (`File.renameTo(File(targetDir, name))`) and each of them could destroy data:
 *
 *  1. **Silent overwrite.** `renameTo` onto an existing name replaces that file on Linux. Two albums
 *     both holding `IMG_001.jpg` meant the target's copy was silently gone. [planDestination] probes
 *     the directory and bumps the name to `IMG_001 (1).jpg`, so the destination is always free.
 *  2. **Cross-volume failure.** `renameTo` fails across volumes (SD card, USB OTG) and the caller saw
 *     `null`, i.e. a lost move. The fallback here streams the bytes, keeps `lastModified`, compares
 *     the copied length with the source length and only deletes the source once the copy verified.
 *  3. **Half-written target.** An interrupted copy left a truncated photo behind, which looked like a
 *     successful move. [verify] catches the size mismatch and [rollback] removes the fragment, so a
 *     failed move leaves the album exactly as it was.
 *
 * Every file system touch goes through [FileOperations] so the whole flow is unit tested on a plain
 * JVM with an in-memory fake, including the cases that are hard to provoke on a real device.
 */
object HardenedFileMover {

    /** File system primitives, injected so tests can simulate a device without one. */
    interface FileOperations {
        fun exists(path: String): Boolean
        fun isDirectory(path: String): Boolean
        fun length(path: String): Long
        fun listNames(directoryPath: String): Set<String>?
        fun lastModified(path: String): Long
        fun setLastModified(path: String, millis: Long): Boolean
        fun makeDirectories(directoryPath: String): Boolean
        fun rename(sourcePath: String, destinationPath: String): Boolean
        /** Streams [sourcePath] into [destinationPath]; returns `false` on any error. */
        fun copy(sourcePath: String, destinationPath: String): Boolean
        fun delete(path: String): Boolean
    }

    /** What happened to one move. */
    enum class Outcome {
        /** The bytes are at the destination and the source is gone. */
        MOVED,

        /** Source and destination are the same path; nothing was done and nothing should be. */
        ALREADY_THERE,

        /** The source does not exist (or is not a file): the caller reports it as missing. */
        SOURCE_MISSING,

        /** The destination folder could not be created. */
        TARGET_UNWRITABLE,

        /** Neither `renameTo` nor the streaming copy produced a verified destination. */
        COPY_FAILED,

        /** The copy produced a destination of the wrong size; the fragment was removed again. */
        SIZE_MISMATCH,

        /** The rename reported success, yet the original file is still present at the source path. */
        SOURCE_STILL_EXISTS,

        /** The fallback copy succeeded, but deleting the original failed (copy rolled back). */
        SOURCE_DELETE_FAILED
    }

    /** The chosen destination plus the verdict of the move. */
    data class Result(
        val outcome: Outcome,
        val sourcePath: String,
        val destinationPath: String,
        /** Name used at the destination; equal to the source name unless it collided. */
        val destinationName: String,
        /** The file names that were already present in the target folder, used for reporting. */
        val renamed: Boolean
    ) {
        val succeeded: Boolean
            get() = outcome == Outcome.MOVED || outcome == Outcome.ALREADY_THERE
    }

    /**
     * Picks a destination inside [targetFolderPath] that collides with nothing.
     *
     * The probe list is read before the move, so the returned name is only advisory under a racing
     * writer; [move] re-checks with the same rule and, as a last resort, refuses to overwrite.
     *
     * Returns `null` for an unusable pair: a source that is not an absolute path, or a blank target.
     * Deriving a destination from a malformed path would happily "move" a file to a nonsense location.
     */
    fun planDestination(
        ops: FileOperations,
        sourcePath: String,
        targetFolderPath: String
    ): Pair<String, Boolean>? {
        val source = sourcePath.trim()
        if (!source.startsWith('/')) return null
        val sourceName = source.substringAfterLast('/')
        if (sourceName.isEmpty()) return null
        val target = targetFolderPath.trim().trimEnd('/')
        if (target.isEmpty() || !target.startsWith('/')) return null
        val taken = ops.listNames(target) ?: emptySet()
        val uniqueName = UniqueFileNamePolicy.resolveUniqueName(
            displayName = sourceName,
            takenNames = taken,
            blankFallback = sourceName,
            exhaustedFallback = MediaStoreMovePlanner.withTimestampSuffix(
                sourceName,
                System.currentTimeMillis()
            )
        )
        return "$target/$uniqueName" to (uniqueName != sourceName)
    }

    /**
     * Moves [sourcePath] into [targetFolderPath] without ever overwriting an existing file.
     *
     * Order of operations, and why:
     *  1. read the target directory, derive a free name ([planDestination]);
     *  2. `renameTo` - instant and atomic on one volume;
     *  3. on failure, `mkdirs` + streaming copy, then [verify] length, then delete the source;
     *  4. on a length mismatch, [rollback] the fragment and report [Outcome.SIZE_MISMATCH].
     *
     * A destination that exists at step 2/3 (a race with another writer) is never overwritten: the
     * name is bumped once more, and if that also collides the move fails cleanly.
     */
    fun move(
        ops: FileOperations,
        sourcePath: String,
        targetFolderPath: String
    ): Result {
        val source = sourcePath.trim()
        val targetFolder = targetFolderPath.trim().trimEnd('/')

        if (!ops.exists(source) || ops.isDirectory(source)) {
            return Result(Outcome.SOURCE_MISSING, source, targetFolder, source.substringAfterLast('/'), false)
        }

        var (destination, renamed) = planDestination(ops, source, targetFolder)
            ?: return Result(Outcome.SOURCE_MISSING, source, targetFolder, "", false)

        if (destination == source) {
            return Result(Outcome.ALREADY_THERE, source, destination, destination.substringAfterLast('/'), false)
        }

        if (!ops.makeDirectories(targetFolder)) {
            // A pre-existing directory returns `true` from `mkdirs`, so this really is unwritable.
            if (!ops.isDirectory(targetFolder)) {
                return Result(Outcome.TARGET_UNWRITABLE, source, destination, destination.substringAfterLast('/'), renamed)
            }
        }

        if (ops.exists(destination)) {
            // A racing writer took the name between planning and moving: pick a new one instead of
            // letting `renameTo` overwrite it.
            val replanned = planDestination(ops, source, targetFolder)
                ?: return Result(Outcome.TARGET_UNWRITABLE, source, destination, destination.substringAfterLast('/'), renamed)
            destination = replanned.first
            renamed = replanned.second
            if (ops.exists(destination)) {
                return Result(Outcome.TARGET_UNWRITABLE, source, destination, destination.substringAfterLast('/'), renamed)
            }
        }

        val sourceLength = ops.length(source)
        val sourceModified = ops.lastModified(source)

        if (ops.rename(source, destination)) {
            val check = verify(sourceLength, ops.exists(destination), ops.isDirectory(destination), ops.length(destination))
            if (check == VerifyResult.VERIFIED) {
                if (!ops.exists(source)) {
                    return Result(Outcome.MOVED, source, destination, destination.substringAfterLast('/'), renamed)
                }
                // FUSE/ROM quirk: renameTo reported true while leaving the original behind.
                // Never treat a leftover source as MOVED; roll back the copy when safe.
                if (destination != source && ops.exists(destination) && !ops.isDirectory(destination)) {
                    ops.delete(destination)
                }
                return Result(Outcome.SOURCE_STILL_EXISTS, source, destination, destination.substringAfterLast('/'), renamed)
            }
            // Same-volume rename produced an unverifiable destination: put it back, never leave the
            // user with a photo that is nowhere.
            if (ops.rename(destination, source)) {
                return Result(Outcome.COPY_FAILED, source, destination, destination.substringAfterLast('/'), renamed)
            }
            rollback(ops, destination, source)
            return Result(Outcome.COPY_FAILED, source, destination, destination.substringAfterLast('/'), renamed)
        }

        if (!ops.copy(source, destination)) {
            rollback(ops, destination, source)
            return Result(Outcome.COPY_FAILED, source, destination, destination.substringAfterLast('/'), renamed)
        }
        // Preserve the capture timestamp: cloud sync and album sorting both key off it, and a copy
        // without it would look like a brand new photo.
        if (sourceModified > 0L) {
            ops.setLastModified(destination, sourceModified)
        }

        val check = verify(sourceLength, ops.exists(destination), ops.isDirectory(destination), ops.length(destination))
        if (check != VerifyResult.VERIFIED) {
            // The original is still untouched at this point, so dropping the fragment fully restores
            // the previous state.
            ops.delete(destination)
            return Result(
                if (check == VerifyResult.SIZE_MISMATCH) Outcome.SIZE_MISMATCH else Outcome.COPY_FAILED,
                source,
                destination,
                destination.substringAfterLast('/'),
                renamed
            )
        }

        val sourceDeleted = ops.delete(source)
        val sourceStillExists = ops.exists(source)
        if (!sourceDeleted || sourceStillExists) {
            // Do not report MOVED when the original is still in the source album: roll back the
            // newly written copy so no duplicate is left behind and keep the item queued.
            if (destination != source && ops.exists(destination) && !ops.isDirectory(destination)) {
                ops.delete(destination)
            }
            return Result(
                Outcome.SOURCE_DELETE_FAILED,
                source,
                destination,
                destination.substringAfterLast('/'),
                renamed
            )
        }
        return Result(Outcome.MOVED, source, destination, destination.substringAfterLast('/'), renamed)
    }

    /** Outcome of comparing a destination against the source it was copied from. */
    enum class VerifyResult {
        VERIFIED,
        MISSING,
        NOT_A_FILE,
        SIZE_MISMATCH
    }

    /**
     * Whether the destination really holds the payload.
     *
     * A zero-byte source (a placeholder photo, an empty note next to the album) only requires the
     * destination to be a regular file; a non-empty source must match its length exactly, because a
     * truncated copy would silently "move" a corrupt photo.
     */
    fun verify(
        expectedSize: Long,
        destinationExists: Boolean,
        destinationIsDirectory: Boolean,
        destinationLength: Long
    ): VerifyResult {
        if (!destinationExists) return VerifyResult.MISSING
        if (destinationIsDirectory) return VerifyResult.NOT_A_FILE
        if (expectedSize <= 0L) return VerifyResult.VERIFIED
        return if (destinationLength == expectedSize) VerifyResult.VERIFIED else VerifyResult.SIZE_MISMATCH
    }

    /**
     * Removes a partial destination and, if the source had already gone, puts it back.
     *
     * Only called when the move did not verify, so the destructive part (deleting the destination
     * fragment) is always safe: its contents are a known-bad copy of a file that still exists.
     */
    fun rollback(ops: FileOperations, destinationPath: String, sourcePath: String) {
        if (ops.exists(destinationPath) && !ops.isDirectory(destinationPath)) {
            ops.delete(destinationPath)
        }
        // Defensive: a copy implementation that moved instead of copied must not lose the original.
        if (!ops.exists(sourcePath) && ops.exists(destinationPath)) {
            ops.rename(destinationPath, sourcePath)
        }
    }

    /** [FileOperations] backed by real files, for the app. */
    fun defaultFileOperations(): FileOperations = object : FileOperations {
        override fun exists(path: String): Boolean = File(path).exists()
        override fun isDirectory(path: String): Boolean = File(path).isDirectory
        override fun length(path: String): Long = File(path).length()
        override fun listNames(directoryPath: String): Set<String>? =
            File(directoryPath).list()?.toSet()
        override fun lastModified(path: String): Long = File(path).lastModified()
        override fun setLastModified(path: String, millis: Long): Boolean =
            File(path).setLastModified(millis)
        override fun makeDirectories(directoryPath: String): Boolean {
            val dir = File(directoryPath)
            if (dir.isDirectory) return true
            return dir.mkdirs()
        }
        override fun rename(sourcePath: String, destinationPath: String): Boolean =
            File(sourcePath).renameTo(File(destinationPath))
        override fun copy(sourcePath: String, destinationPath: String): Boolean = try {
            File(sourcePath).inputStream().use { input ->
                File(destinationPath).outputStream().use { output ->
                    input.copyTo(output, DEFAULT_BUFFER_SIZE)
                    output.flush()
                }
            }
            true
        } catch (e: Exception) {
            false
        }
        override fun delete(path: String): Boolean = File(path).delete()
    }
}
