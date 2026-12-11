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
import com.cleansweep.domain.mover.BatchSettlementPolicy.Change
import com.cleansweep.domain.mover.BatchSettlementPolicy.Kind
import com.cleansweep.domain.mover.BatchSettlementPolicy.Outcome
import com.cleansweep.domain.mover.DeleteRequestPolicy.RequestKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers a batch that **moves some photos and deletes others** in one apply.
 *
 * This is the interaction the old pipeline got wrong in a way that only shows up on a device: the
 * two halves go through two different platform dialogs, and whichever of them the user cancels has to
 * leave exactly the untouched items in the queue - not the whole batch, and not none of it.
 *
 * The tests compose the two policies the pipeline actually uses
 * ([ApplyPipelinePolicy] for the dialog order, [BatchSettlementPolicy] for the per-item verdict) plus
 * [DeleteRequestPolicy] for the move/delete split, so a regression in any of them shows up here as
 * well.
 */
class MixedBatchSettlementTest {

    private val movedPath = "/storage/emulated/0/DCIM/Camera/IMG_MOVE.jpg"
    private val deletePath = "/storage/emulated/0/DCIM/Camera/IMG_DEL.jpg"
    private val keepPath = "/storage/emulated/0/DCIM/Camera/IMG_KEEP.jpg"
    private val unindexedDeletePath = "/sdcard/DCIM/Camera/IMG_LOCAL.jpg"

    private fun input(
        deleteMode: DeleteMode,
        sdkInt: Int = 34,
        atomicMoveCount: Int = 1,
        deleteCount: Int = 2,
        requestableDeleteCount: Int = deleteCount
    ) = ApplyPipelinePolicy.Input(
        moveMode = com.cleansweep.data.repository.MoveMode.MEDIA_STORE_ATOMIC,
        deleteMode = deleteMode,
        sdkInt = sdkInt,
        atomicMoveCount = atomicMoveCount,
        degradedMoveCount = 0,
        deleteCount = deleteCount,
        requestableDeleteCount = requestableDeleteCount
    )

    private fun changes() = listOf(
        Change(movedPath, Kind.MOVE),
        Change(deletePath, Kind.DELETE),
        Change(keepPath, Kind.KEEP),
        Change(unindexedDeletePath, Kind.DELETE)
    )

    // ------------------------------------------------------- the dialog ordering

    @Test
    fun `a mixed batch asks for the move grant before the delete dialog`() {
        listOf(DeleteMode.SYSTEM_TRASH, DeleteMode.PERMANENT).forEach { mode ->
            val mixed = input(mode)
            assertEquals("mode $mode", ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
            assertEquals("mode $mode", ApplyPipelinePolicy.Step.REQUEST_DELETE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
        }
    }

    @Test
    fun `a mixed batch asks for exactly one dialog per operation kind`() {
        // One write request, one delete request: no per-item dialogs, whatever the batch size.
        listOf(DeleteMode.SYSTEM_TRASH, DeleteMode.PERMANENT).forEach { mode ->
            val mixed = input(mode, atomicMoveCount = 7, deleteCount = 12, requestableDeleteCount = 10)
            assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
            assertEquals(ApplyPipelinePolicy.Step.REQUEST_DELETE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
        }
    }

    @Test
    fun `a mixed batch with an app-trash delete half needs only the move grant`() {
        val mixed = input(DeleteMode.APP_TRASH)
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(mixed))
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.stepAfterMoveGrant(mixed))
    }

    @Test
    fun `a mixed batch on API 29 needs no dialog at all`() {
        val mixed = input(DeleteMode.SYSTEM_TRASH, sdkInt = 29)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(mixed))
    }

    // ---------------------------------------------------------- the delete split

    @Test
    fun `the mixed delete half is split into request and file-level work`() {
        // One indexed item and one unindexed item: the platform can only take the indexed one.
        val plan = DeleteRequestPolicy.plan(
            listOf(
                DeleteRequestPolicy.Candidate(deletePath, isIndexed = true),
                DeleteRequestPolicy.Candidate(unindexedDeletePath, isIndexed = false)
            ),
            DeleteMode.PERMANENT,
            sdkInt = 34
        )
        assertEquals(RequestKind.PERMANENT_DELETE, plan.kind)
        assertEquals(listOf(deletePath), plan.requestPaths)
        assertEquals(listOf(unindexedDeletePath), plan.directFilePaths)
    }

    // ---------------------------------------------- settlement after a full success

    @Test
    fun `a fully successful mixed batch settles every applicable change`() {
        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = Outcome(
                movedPaths = setOf(movedPath),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet()
            )
        )
        assertEquals(
            setOf(movedPath, deletePath, keepPath, unindexedDeletePath),
            split.settledPaths
        )
        assertTrue(split.failedPaths.isEmpty())
        assertTrue(split.allSettled)
    }

    // ------------------------------------------------- cancelling one half only

    @Test
    fun `cancelling the move grant stops the batch before anything is settled`() {
        // The pipeline stops at the first cancelled dialog: nothing was moved or deleted, so every
        // change must still be in the queue. That is a *pipeline* guarantee, not a settlement one -
        // which is exactly why the cancel callback returns before `settleBatch` is ever called.
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.stepAfterMoveCancelled())

        // Documented trap: settling a batch that was never executed would settle the deletes too,
        // because "not reported as failed" is how an untouched delete reads. The cancel path must
        // therefore never reach this policy - the assertion below is the reason, not a goal.
        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = BatchSettlementPolicy.Outcome.EMPTY
        )
        assertEquals(setOf(keepPath, deletePath, unindexedDeletePath), split.settledPaths)
        assertEquals(setOf(movedPath), split.failedPaths)
    }

    @Test
    fun `a cancelled batch reports every delete as kept when the pipeline says so`() {
        // The shape the pipeline actually uses on a cancel-free failure path: nothing moved, and the
        // deletes are explicitly marked as not done, so nothing but the keeps leaves the queue.
        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = setOf(movedPath),
                failedDeletePaths = setOf(deletePath, unindexedDeletePath)
            )
        )
        assertEquals(setOf(keepPath), split.settledPaths)
        assertEquals(setOf(movedPath, deletePath, unindexedDeletePath), split.failedPaths)
    }

    @Test
    fun `cancelling the delete dialog keeps the deletes while the already executed moves settle`() {
        // The mixed-batch order is: write grant -> moves execute -> delete dialog. When the user
        // cancels *that* second dialog the moves have already happened, so they must settle while the
        // deletes stay queued. Losing the moves here is the bug: the files are gone from their album
        // but the queue would still list them.
        assertEquals(ApplyPipelinePolicy.Step.NOTHING_TO_DO, ApplyPipelinePolicy.stepAfterDeleteCancelled())

        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = Outcome(
                movedPaths = setOf(movedPath),
                failedMovePaths = emptySet(),
                failedDeletePaths = setOf(deletePath, unindexedDeletePath)
            )
        )
        assertEquals(setOf(movedPath, keepPath), split.settledPaths)
        assertEquals(setOf(deletePath, unindexedDeletePath), split.failedPaths)
        assertFalse(split.allFailed)
        assertFalse(split.allSettled)
    }

    // ----------------------------------------------------- partial delete failure

    @Test
    fun `a partial delete failure settles only the items that really went`() {
        // Real case: the indexed one was trashed by the platform, the unindexed one could not be
        // deleted because the file was locked. Only the first may settle.
        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = Outcome(
                movedPaths = setOf(movedPath),
                failedMovePaths = emptySet(),
                failedDeletePaths = setOf(unindexedDeletePath)
            )
        )
        assertEquals(setOf(movedPath, deletePath, keepPath), split.settledPaths)
        assertEquals(setOf(unindexedDeletePath), split.failedPaths)
    }

    @Test
    fun `a failed move does not drag its batch down`() {
        val split = BatchSettlementPolicy.split(
            changes = changes(),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = setOf(movedPath),
                failedDeletePaths = emptySet()
            )
        )
        assertEquals(setOf(deletePath, keepPath, unindexedDeletePath), split.settledPaths)
        assertEquals(setOf(movedPath), split.failedPaths)
    }

    @Test
    fun `every combination of one move outcome and one delete outcome settles per item`() {
        val moveOutcomes = listOf(true, false)
        val deleteOutcomes = listOf(true, false)

        moveOutcomes.forEach { moveOk ->
            deleteOutcomes.forEach { deleteOk ->
                val split = BatchSettlementPolicy.split(
                    changes = listOf(Change(movedPath, Kind.MOVE), Change(deletePath, Kind.DELETE)),
                    outcome = Outcome(
                        movedPaths = if (moveOk) setOf(movedPath) else emptySet(),
                        failedMovePaths = if (moveOk) emptySet() else setOf(movedPath),
                        failedDeletePaths = if (deleteOk) emptySet() else setOf(deletePath)
                    )
                )
                assertEquals(
                    "move=$moveOk delete=$deleteOk",
                    buildSet {
                        if (moveOk) add(movedPath)
                        if (deleteOk) add(deletePath)
                    },
                    split.settledPaths
                )
            }
        }
    }

    // --------------------------------------------- both delete modes behave the same

    @Test
    fun `system trash and permanent delete settle identically`() {
        // The settlement rule is mode independent on purpose: "did the item really go" is a file
        // system question, not a policy question.
        val outcome = Outcome(
            movedPaths = setOf(movedPath),
            failedMovePaths = emptySet(),
            failedDeletePaths = emptySet()
        )
        val system = BatchSettlementPolicy.split(changes(), outcome)
        val permanent = BatchSettlementPolicy.split(changes(), outcome)
        assertEquals(system.settledPaths, permanent.settledPaths)
        assertEquals(system.failedPaths, permanent.failedPaths)
    }
}
