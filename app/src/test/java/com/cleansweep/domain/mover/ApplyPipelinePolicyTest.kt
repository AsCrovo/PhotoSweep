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
 *  - a mixed move+delete batch grants its writes before raising the delete dialog;
 *  - `PERMANENT` raises a platform delete request on Android 11+ instead of deleting at the file
 *    level, because only the platform grant stops a cloud album from restoring the photo;
 *  - cancelling any request never degrades to a file-level operation.
 */
class ApplyPipelinePolicyTest {

    private fun input(
        moveMode: MoveMode = MoveMode.MEDIA_STORE_ATOMIC,
        deleteMode: DeleteMode = DeleteMode.APP_TRASH,
        sdkInt: Int = 33,
        atomicMoveCount: Int = 0,
        degradedMoveCount: Int = 0,
        deleteCount: Int = 0,
        requestableDeleteCount: Int = deleteCount
    ) = ApplyPipelinePolicy.Input(
        moveMode = moveMode,
        deleteMode = deleteMode,
        sdkInt = sdkInt,
        atomicMoveCount = atomicMoveCount,
        degradedMoveCount = degradedMoveCount,
        deleteCount = deleteCount,
        requestableDeleteCount = requestableDeleteCount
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
    fun `system trash without moves asks for the delete dialog first`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.SYSTEM_TRASH, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, step)
    }

    @Test
    fun `an app trash batch shows no dialog at all`() {
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.APP_TRASH, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
    }

    @Test
    fun `a permanent delete asks for the delete request on Android 11+`() {
        // The fix: a permanent delete is no longer a silent `ContentResolver.delete` / `File.delete`.
        val step = ApplyPipelinePolicy.firstStep(
            input(deleteMode = DeleteMode.PERMANENT, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, step)
        assertTrue(
            input(deleteMode = DeleteMode.PERMANENT, deleteCount = 2).needsPermanentDeleteRequest
        )
    }

    @Test
    fun `a permanent delete shows no dialog on API 29`() {
        // No `createDeleteRequest` below Android 11: the mode still deletes, just at the file level.
        val step = ApplyPipelinePolicy.firstStep(
            input(sdkInt = 29, deleteMode = DeleteMode.PERMANENT, deleteCount = 2)
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, step)
        assertFalse(input(sdkInt = 29, deleteMode = DeleteMode.PERMANENT, deleteCount = 2).needsDeleteRequest)
    }

    @Test
    fun `a purely unindexed delete batch raises no dialog`() {
        // Both request builders reject a batch with no media item in it, so a dialog could only fail.
        val unindexed = input(
            deleteMode = DeleteMode.PERMANENT,
            deleteCount = 3,
            requestableDeleteCount = 0
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(unindexed))
        assertFalse(unindexed.needsDeleteRequest)
        assertTrue(unindexed.hasDeletes)
    }

    @Test
    fun `a partly indexed delete batch still raises the dialog`() {
        val mixed = input(
            deleteMode = DeleteMode.SYSTEM_TRASH,
            deleteCount = 3,
            requestableDeleteCount = 2
        )
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, ApplyPipelinePolicy.firstStep(mixed))
        assertTrue(mixed.needsDeleteRequest)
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
            ApplyPipelinePolicy.Step.REQUEST_DELETE,
            ApplyPipelinePolicy.firstStep(input(sdkInt = 30, deleteMode = DeleteMode.SYSTEM_TRASH, deleteCount = 1))
        )
        assertEquals(
            ApplyPipelinePolicy.Step.REQUEST_DELETE,
            ApplyPipelinePolicy.firstStep(input(sdkInt = 30, deleteMode = DeleteMode.PERMANENT, deleteCount = 1))
        )
    }

    // ------------------------------------------------------------ mixed batches

    @Test
    fun `a mixed batch grants its moves before its deletes`() {
        val mixed = input(deleteMode = DeleteMode.SYSTEM_TRASH, atomicMoveCount = 2, deleteCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
        // Only after the write request was granted does the delete dialog come up.
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
    }

    @Test
    fun `a mixed batch with a permanent delete also grants moves first`() {
        val mixed = input(deleteMode = DeleteMode.PERMANENT, atomicMoveCount = 2, deleteCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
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

    @Test
    fun `a mixed batch whose deletes are all unindexed executes after the move grant`() {
        val mixed = input(
            deleteMode = DeleteMode.SYSTEM_TRASH,
            atomicMoveCount = 2,
            deleteCount = 2,
            requestableDeleteCount = 0
        )
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
    }

    // -------------------------------------------------------------- cancelling

    @Test
    fun `cancelling the write request never degrades to a file level move`() {
        // This is the whole point of plan A: a silent renameTo is what makes a cloud album restore a
        // duplicate, so a cancelled dialog has to stop the batch, not fall back.
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.stepAfterMoveCancelled())
    }

    @Test
    fun `cancelling a delete request never degrades either`() {
        // Same rule for deletes: a cancelled `createDeleteRequest` must not become `File.delete()`,
        // which is exactly what a cloud album reads as data loss and repairs by restoring the photo.
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.stepAfterDeleteCancelled())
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

    @Test
    fun `only one delete mode is ever requested at a time`() {
        listOf(DeleteMode.APP_TRASH, DeleteMode.SYSTEM_TRASH, DeleteMode.PERMANENT).forEach { mode ->
            val configured = input(deleteMode = mode, deleteCount = 2)
            val requested = configured.needsSystemTrashRequest to configured.needsPermanentDeleteRequest
            assertFalse("mode $mode requested both kinds", requested.first && requested.second)
        }
    }

    @Test
    fun `a delete request is never raised without a delete`() {
        DeleteMode.entries.forEach { mode ->
            val configured = input(deleteMode = mode, deleteCount = 0, requestableDeleteCount = 0)
            assertFalse("mode $mode", configured.needsDeleteRequest)
        }
    }
}
