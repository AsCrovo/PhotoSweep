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

import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.MoveMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the order in which one applied batch walks through the platform dialogs.
 *
 * The user-visible promises these tests pin down:
 *  - `MEDIA_STORE_ATOMIC` asks for the media write grant **once**, and only when something can
 *    actually be moved atomically;
 *  - `DIRECT_FILE` asks for nothing, so the silent mode really is silent;
 *  - a mixed move+delete batch grants its writes before raising the trash dialog;
 *  - cancelling the write request never degrades to a file-level move.
 */
class ApplyPipelinePolicyTest {

    private fun input(
        moveMode: MoveMode = MoveMode.MEDIA_STORE_ATOMIC,
        deleteMode: DeleteMode = DeleteMode.APP_TRASH,
        sdkInt: Int = 33,
        atomicMoveCount: Int = 0,
        degradedMoveCount: Int = 0,
        deleteCount: Int = 0
    ) = ApplyPipelinePolicy.Input(
        moveMode = moveMode,
        deleteMode = deleteMode,
        sdkInt = sdkInt,
        atomicMoveCount = atomicMoveCount,
        degradedMoveCount = degradedMoveCount,
        deleteCount = deleteCount
    )

    // ---------------------------------------------------------- the first step

    @Test
    fun `atomic moves ask for the write grant first`() {
        val step = ApplyPipelinePolicy.firstStep(input(atomicMoveCount = 3))
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, step)
    }

    @Test
    fun `direct file mode never asks for a grant`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(moveMode = MoveMode.DIRECT_FILE, atomicMoveCount = 3)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `a fully degraded atomic batch skips the grant and just executes`() {
        // Nothing can be done atomically, so a dialog would be pointless; the files are moved directly.
        val step = ApplyPipelinePolicy.firstStep(
            input(atomicMoveCount = 0, degradedMoveCount = 4)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `system trash without moves asks for the trash dialog first`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.SYSTEM_TRASH, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_SYSTEM_TRASH, step)
    }

    @Test
    fun `an app trash batch shows no dialog at all`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.APP_TRASH, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `permanent deletes show no dialog`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.PERMANENT, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `an empty batch has nothing to do`() {
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.firstStep(input()))
    }

    @Test
    fun `a batch with only keeps has nothing to do`() {
        assertEquals(
            ApplyPipelinePolicy.Step.NOTHING_TO_DO,
            ApplyPipelinePolicy.firstStep(input(atomicMoveCount = 0, degradedMoveCount = 0, deleteCount = 0))
        )
    }

    // ------------------------------------------------------------- platform gate

    @Test
    fun `API 29 cannot ask for a write request and executes directly`() {
        val step = ApplyPipelinePolicy.firstStep(input(sdkInt = 29, atomicMoveCount = 2))
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `API 29 cannot ask for a trash request either`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(sdkInt = 29, deleteMode = DeleteMode.SYSTEM_TRASH, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `API 30 is the first level that can ask`() {
        assertEquals(
            ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE,
            ApplyPipelinePolicy.firstStep(input(sdkInt = 30, atomicMoveCount = 1))
        )
        assertEquals(
            ApplyPipelinePolicy.Step.REQUEST_SYSTEM_TRASH,
            ApplyPipelinePolicy.firstStep(input(sdkInt = 30, deleteMode = DeleteMode.SYSTEM_TRASH, deleteCount = 1))
        )
    }

    // ------------------------------------------------------------ mixed batches

    @Test
    fun `a mixed batch grants its moves before its deletes`() {
        val mixed = input(deleteMode = DeleteMode.SYSTEM_TRASH, atomicMoveCount = 2, deleteCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
        // Only after the write request was granted does the trash dialog come up.
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_SYSTEM_TRASH, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
    }

    @Test
    fun `a move only batch executes right after the grant`() {
        val moveOnly = input(atomicMoveCount = 2)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.stepAfterMoveGrant(moveOnly))
    }

    @Test
    fun `a move plus app trash batch executes right after the grant`() {
        val mixed = input(deleteMode = DeleteMode.APP_TRASH, atomicMoveCount = 2, deleteCount = 3)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
    }

    // -------------------------------------------------------------- cancelling

    @Test
    fun `cancelling the write request never degrades to a file level move`() {
        // This is the whole point of plan A: a silent renameTo is what makes a cloud album restore a
        // duplicate, so a cancelled dialog has to stop the batch, not fall back.
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.stepAfterMoveCancelled())
    }

    // ---------------------------------------------------------------- scanning

    @Test
    fun `only file level moves are scanned and each path only once`() {
        val scans = ApplyPipelinePolicy.scanPathsForFileMoves(
            listOf(
                ApplyPipelinePolicy.FileMovedItem(
                    sourcePath = "/a/IMG_1.jpg",
                    resultingPath = "/b/IMG_1.jpg",
                    succeeded = true,
                    usedFileLevelMove = true
                ),
                // An atomic move must not be scanned again: that would be the double provider write.
                ApplyPipelinePolicy.FileMovedItem(
                    sourcePath = "/a/IMG_2.jpg",
                    resultingPath = "/b/IMG_2.jpg",
                    succeeded = true,
                    usedFileLevelMove = false
                ),
                // A failed move is not scanned: its old path still holds the file.
                ApplyPipelinePolicy.FileMovedItem(
                    sourcePath = "/a/IMG_3.jpg",
                    resultingPath = "/b/IMG_3.jpg",
                    succeeded = false,
                    usedFileLevelMove = true
                )
            )
        )
        assertEquals(listOf("/a/IMG_1.jpg", "/b/IMG_1.jpg"), scans)
    }

    @Test
    fun `an empty batch scans nothing`() {
        assertTrue(ApplyPipelinePolicy.scanPathsForFileMoves(emptyList()).isEmpty())
    }

    @Test
    fun `the same path twice is scanned once`() {
        val scans = ApplyPipelinePolicy.scanPathsForFileMoves(
            listOf(
                ApplyPipelinePolicy.FileMovedItem("/a/x.jpg", "/b/x.jpg", succeeded = true, usedFileLevelMove = true),
                ApplyPipelinePolicy.FileMovedItem("/b/x.jpg", "/c/x.jpg", succeeded = true, usedFileLevelMove = true)
            )
        )
        assertEquals(listOf("/a/x.jpg", "/b/x.jpg", "/c/x.jpg"), scans)
    }

    @Test
    fun `blank paths are dropped from the scan request`() {
        val scans = ApplyPipelinePolicy.scanPathsForFileMoves(
            listOf(ApplyPipelinePolicy.FileMovedItem("", "  ", succeeded = true, usedFileLevelMove = true))
        )
        assertTrue(scans.isEmpty())
    }

    // ---------------------------------------------------------------- shortcuts

    @Test
    fun `needsWriteRequest is false when nothing is atomic`() {
        assertFalse(input(atomicMoveCount = 0).needsMoveWriteRequest)
        assertFalse(input(atomicMoveCount = 0, degradedMoveCount = 2).needsMoveWriteRequest)
        assertTrue(input(atomicMoveCount = 1).needsMoveWriteRequest)
    }

    @Test
    fun `usesFileLevelMove only reports real degradation`() {
        assertFalse(ApplyPipelinePolicy.usesFileLevelMove(input(atomicMoveCount = 2)))
        assertTrue(ApplyPipelinePolicy.usesFileLevelMove(input(atomicMoveCount = 2, degradedMoveCount = 1)))
    }

    @Test
    fun `move and delete counts add up`() {
        val full = input(atomicMoveCount = 2, degradedMoveCount = 3, deleteCount = 4)
        assertEquals(5, full.moveCount)
        assertTrue(full.hasMoves)
        assertTrue(full.hasDeletes)
    }
}
