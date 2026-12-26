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

package com.cleansweep.domain.media

import com.cleansweep.domain.media.MediaStoreMovePlanner.DegradeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the plan A decision: which requested moves keep their MediaStore row, and which degrade to the
 * hardened file-level move.
 *
 * The rule this pins down is "never lose a photo and never lie about it": an item that cannot be moved
 * atomically is *degraded*, not dropped, and the reason is reported so the UI can explain it. A move
 * that is silently skipped here would leave a photo in the queue forever.
 */
class MediaStoreMovePlannerTest {

    private val roots = listOf("/storage/emulated/0", "/sdcard")
    private val alwaysEmpty: (String) -> Set<String>? = { emptySet() }

    private fun request(
        source: String = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
        target: String = "/storage/emulated/0/Pictures/Anime",
        displayName: String = "IMG_001.jpg",
        isVideo: Boolean = false,
        rowId: Long? = 42L
    ) = MediaStoreMovePlanner.MoveRequest(
        sourcePath = source,
        targetFolderPath = target,
        displayName = displayName,
        isVideo = isVideo,
        mediaStoreRowId = rowId
    )

    // -------------------------------------------------------------- happy path

    @Test
    fun `an indexed photo under Pictures becomes one atomic move`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request()),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )

        assertEquals(1, plan.atomicMoves.size)
        assertTrue(plan.degradedMoves.isEmpty())
        assertTrue(plan.isFullyAtomic)

        val move = plan.atomicMoves.single()
        assertEquals("Pictures/Anime/", move.relativePath)
        assertEquals("IMG_001.jpg", move.displayName)
        assertEquals("/storage/emulated/0/Pictures/Anime/IMG_001.jpg", move.expectedPath)
    }

    @Test
    fun `a video under Movies is allowed`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(
                    source = "/storage/emulated/0/DCIM/Camera/VID_001.mp4",
                    target = "/storage/emulated/0/Movies/Clips",
                    displayName = "VID_001.mp4",
                    isVideo = true
                )
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals("Movies/Clips/", plan.atomicMoves.single().relativePath)
    }

    @Test
    fun `the sdcard spelling of the target is normalised the same way`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/sdcard/DCIM/Screenshots")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals("DCIM/Screenshots/", plan.atomicMoves.single().relativePath)
    }

    // ---------------------------------------------------------------- degrading

    @Test
    fun `an unindexed file degrades instead of being dropped`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(rowId = null)),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertTrue(plan.atomicMoves.isEmpty())
        assertEquals(DegradeReason.NOT_INDEXED, plan.degradedMoves.single().reason)
        assertTrue(plan.hasDegradedMoves)
    }

    @Test
    fun `a target on the sd card degrades as a cross volume move`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/storage/ABCD-1234/Pictures/Anime")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(DegradeReason.CROSS_VOLUME, plan.degradedMoves.single().reason)
    }

    @Test
    fun `a target outside the allowed top level directories degrades`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/storage/emulated/0/Download/Anime")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(DegradeReason.NOT_ALLOWED_DIRECTORY, plan.degradedMoves.single().reason)
    }

    @Test
    fun `a custom non standard root degrades`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/storage/emulated/0/MyStuff/Anime")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(DegradeReason.NOT_ALLOWED_DIRECTORY, plan.degradedMoves.single().reason)
    }

    @Test
    fun `an unsupported platform degrades every request`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(), request(source = "/storage/emulated/0/DCIM/Camera/IMG_002.jpg")),
            storageRoots = roots,
            platformSupportsAtomicMove = false,
            takenNamesIn = alwaysEmpty
        )
        assertTrue(plan.atomicMoves.isEmpty())
        assertEquals(2, plan.degradedMoves.size)
        assertTrue(plan.degradedMoves.all { it.reason == DegradeReason.UNSUPPORTED_PLATFORM })
    }

    @Test
    fun `direct file mode degrades on purpose with its own reason`() {
        // The user asked for the silent path; reporting a platform problem would be misleading.
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(), request(source = "/storage/emulated/0/DCIM/Camera/IMG_002.jpg")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty,
            atomicRequested = false
        )
        assertTrue(plan.atomicMoves.isEmpty())
        assertEquals(2, plan.degradedMoves.size)
        assertTrue(plan.degradedMoves.all { it.reason == DegradeReason.DIRECT_FILE_MODE })
    }

    @Test
    fun `a blank or relative path degrades`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(source = ""),
                request(target = "Pictures/Anime"),
                request(source = "DCIM/Camera/relative.jpg")
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(3, plan.degradedMoves.size)
        assertTrue(plan.degradedMoves.all { it.reason == DegradeReason.INVALID_PATH })
    }

    @Test
    fun `an unknown destination listing degrades rather than risking an overwrite`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request()),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = { null }
        )
        assertEquals(DegradeReason.INVALID_PATH, plan.degradedMoves.single().reason)
    }

    @Test
    fun `the in-app trash folder is not a valid atomic target`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/storage/emulated/0/.PhotoSweepTrash")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(DegradeReason.NOT_ALLOWED_DIRECTORY, plan.degradedMoves.single().reason)
    }

    // ------------------------------------------------------------------- no-ops

    @Test
    fun `moving into the folder the photo already lives in is a no-op`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(target = "/storage/emulated/0/DCIM/Camera")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertTrue(plan.atomicMoves.isEmpty())
        assertTrue(plan.degradedMoves.isEmpty())
        assertEquals(1, plan.noOps.size)
    }

    @Test
    fun `moving into the same folder via sdcard alias is also a no-op`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(
                    source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
                    target = "/sdcard/DCIM/Camera/"
                )
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertTrue(plan.atomicMoves.isEmpty())
        assertTrue(plan.degradedMoves.isEmpty())
        assertEquals(1, plan.noOps.size)
    }

    @Test
    fun `an empty request list plans nothing`() {
        val plan = MediaStoreMovePlanner.plan(emptyList(), roots, true, alwaysEmpty)
        assertTrue(plan.isEmpty)
        assertFalse(plan.isFullyAtomic)
    }

    // ------------------------------------------------------------ name conflicts

    @Test
    fun `a name already present in the target is bumped before the update`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request()),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = { setOf("IMG_001.jpg") }
        )
        val move = plan.atomicMoves.single()
        assertEquals("IMG_001 (1).jpg", move.displayName)
        assertEquals("/storage/emulated/0/Pictures/Anime/IMG_001 (1).jpg", move.expectedPath)
    }

    @Test
    fun `two photos with the same name in one batch claim two different destinations`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg"),
                request(source = "/storage/emulated/0/DCIM/Screenshots/IMG_001.jpg")
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(2, plan.atomicMoves.size)
        val names = plan.atomicMoves.map { it.displayName }.toSet()
        assertEquals(setOf("IMG_001.jpg", "IMG_001 (1).jpg"), names)
    }

    @Test
    fun `names are only reserved within the same target folder`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg", target = "/storage/emulated/0/Pictures/Anime"),
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_002.jpg", target = "/storage/emulated/0/Pictures/Other"),
                request(source = "/storage/emulated/0/DCIM/Screenshots/IMG_001.jpg", target = "/storage/emulated/0/Pictures/Other")
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(3, plan.atomicMoves.size)
        // The first two go to different folders, so neither needed a suffix; the third collides with
        // the second one inside `Pictures/Other` and is bumped there.
        val namesPerFolder = plan.atomicMoves.groupBy { it.relativePath }
            .mapValues { (_, moves) -> moves.map { it.displayName } }
        assertEquals(listOf("IMG_001.jpg"), namesPerFolder["Pictures/Anime/"])
        assertEquals(listOf("IMG_001.jpg", "IMG_001 (1).jpg"), namesPerFolder["Pictures/Other/"])
    }

    @Test
    fun `an unusable display name degrades`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(displayName = "Anime/IMG_001.jpg")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(DegradeReason.INVALID_PATH, plan.degradedMoves.single().reason)
    }

    @Test
    fun `a saturated destination still moves with a timestamped name`() {
        val saturated = (mutableSetOf("a.jpg") + (1..UniqueFileNamePolicy.MAX_NUMBERED_ATTEMPTS).map { "a ($it).jpg" }).toSet()
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(request(displayName = "a.jpg")),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = { saturated }
        )
        val move = plan.atomicMoves.single()
        assertTrue(move.displayName.startsWith("a ("))
        assertTrue(move.displayName.endsWith(").jpg"))
        assertTrue(move.displayName !in saturated)
    }

    // ------------------------------------------------------------- mixed batches

    @Test
    fun `a mixed batch keeps the atomic items and degrades only the rest`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg"),
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_002.jpg", rowId = null),
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_003.jpg", target = "/storage/ABCD-1234/Pictures/X")
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        assertEquals(1, plan.atomicMoves.size)
        assertEquals(2, plan.degradedMoves.size)
        assertFalse(plan.isFullyAtomic)
    }

    @Test
    fun `degrade reasons are summarised for the log`() {
        val plan = MediaStoreMovePlanner.plan(
            requests = listOf(
                request(rowId = null),
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_002.jpg", rowId = null),
                request(source = "/storage/emulated/0/DCIM/Camera/IMG_003.jpg", target = "/storage/ABCD-1234/Pictures/X")
            ),
            storageRoots = roots,
            platformSupportsAtomicMove = true,
            takenNamesIn = alwaysEmpty
        )
        val summary = MediaStoreMovePlanner.describeDegradeReasons(plan.degradedMoves)
        assertTrue(summary.contains("not_indexed=2"))
        assertTrue(summary.contains("cross_volume=1"))
    }

    @Test
    fun `describing no degradations gives an empty string`() {
        assertEquals("", MediaStoreMovePlanner.describeDegradeReasons(emptyList()))
    }

    @Test
    fun `the timestamp suffix keeps the extension`() {
        assertEquals(
            "IMG_001 (1234567890).jpg",
            MediaStoreMovePlanner.withTimestampSuffix("IMG_001.jpg", 1_234_567_890L)
        )
        assertEquals("clip (99)", MediaStoreMovePlanner.withTimestampSuffix("clip", 99L))
    }

    @Test
    fun `the source folder of a request is exposed without a trailing separator`() {
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            request().sourceFolderPath
        )
        assertNull(
            MediaStoreMovePlanner.plan(
                emptyList(), roots, true, alwaysEmpty
            ).atomicMoves.firstOrNull()
        )
    }
}
