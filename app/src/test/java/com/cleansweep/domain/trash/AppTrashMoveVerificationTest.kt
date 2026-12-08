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

package com.cleansweep.domain.trash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the guard that made the app recycle bin stop losing files.
 *
 * The bug these tests describe: on Android 11+ the `/sdcard` FUSE layer tells MediaProvider about
 * the `renameTo` into `.PhotoSweepTrash`, MediaProvider keeps the *same* `_ID` and rewrites
 * `_DATA`, and the old cleanup deleted the row by `_ID` - which also deleted the file we had just
 * hidden. [AppTrashMoveVerification] is the check that decides whether a moved file may be
 * recorded at all, so keeping it honest keeps the bin non-empty.
 */
class AppTrashMoveVerificationTest {

    @Test
    fun `move with matching size is verified`() {
        val check = AppTrashMoveVerification.check(
            expectedSize = 1024L,
            destinationExists = true,
            destinationIsFile = true,
            destinationLength = 1024L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.VERIFIED, check)
        assertTrue(AppTrashMoveVerification.isRecordable(check))
    }

    @Test
    fun `missing destination is not recordable`() {
        val check = AppTrashMoveVerification.check(
            expectedSize = 1024L,
            destinationExists = false,
            destinationIsFile = false,
            destinationLength = 0L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.MISSING, check)
        assertFalse(AppTrashMoveVerification.isRecordable(check))
    }

    @Test
    fun `directory at the destination is not recordable`() {
        val check = AppTrashMoveVerification.check(
            expectedSize = 1024L,
            destinationExists = true,
            destinationIsFile = false,
            destinationLength = 1024L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.NOT_A_FILE, check)
        assertFalse(AppTrashMoveVerification.isRecordable(check))
    }

    @Test
    fun `truncated copy is a size mismatch`() {
        val check = AppTrashMoveVerification.check(
            expectedSize = 4096L,
            destinationExists = true,
            destinationIsFile = true,
            destinationLength = 2048L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.SIZE_MISMATCH, check)
        assertFalse(AppTrashMoveVerification.isRecordable(check))
    }

    @Test
    fun `empty source file is trusted once it exists`() {
        // A zero byte source cannot be compared by length, so existence alone decides - otherwise
        // every empty file would be treated as a failed move.
        val check = AppTrashMoveVerification.check(
            expectedSize = 0L,
            destinationExists = true,
            destinationIsFile = true,
            destinationLength = 0L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.VERIFIED, check)
    }

    @Test
    fun `unknown source size is trusted once it exists`() {
        val check = AppTrashMoveVerification.check(
            expectedSize = -1L,
            destinationExists = true,
            destinationIsFile = true,
            destinationLength = 512L
        )
        assertEquals(AppTrashMoveVerification.MoveCheck.VERIFIED, check)
    }

    @Test
    fun `cleanup paths are trimmed, de-duplicated and drop blanks`() {
        val paths = AppTrashMoveVerification.mediaStoreCleanupPaths(
            listOf(
                " /storage/emulated/0/DCIM/a.jpg ",
                "/storage/emulated/0/DCIM/a.jpg",
                "",
                "   ",
                "/storage/emulated/0/DCIM/b.jpg"
            )
        )
        assertEquals(
            listOf("/storage/emulated/0/DCIM/a.jpg", "/storage/emulated/0/DCIM/b.jpg"),
            paths
        )
    }

    @Test
    fun `cleanup paths of nothing is empty`() {
        assertTrue(AppTrashMoveVerification.mediaStoreCleanupPaths(emptyList()).isEmpty())
    }

    @Test
    fun `cleanup never targets the trash directory itself`() {
        // The scan request must only ever mention the *original* path. A path that already points
        // into the bin would ask MediaProvider to index the hidden directory and expose what the
        // user just deleted.
        val paths = AppTrashMoveVerification.mediaStoreCleanupPaths(
            listOf(
                "/storage/emulated/0/DCIM/Camera/IMG_1.jpg",
                " /storage/emulated/0/.PhotoSweepTrash/IMG_1.jpg "
            )
        )
        assertEquals(listOf("/storage/emulated/0/DCIM/Camera/IMG_1.jpg"), paths)
    }
}
