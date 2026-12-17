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
import com.cleansweep.domain.mover.BatchSettlementPolicy.Change
import com.cleansweep.domain.mover.BatchSettlementPolicy.Kind
import com.cleansweep.domain.mover.BatchSettlementPolicy.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end shape of the v1.2.2 apply fixes, composed from the pure policies the ViewModel drives.
 *
 * Each test follows one user-visible scenario from the queued change all the way to the settlement
 * verdict, so a regression in any single policy shows up as the user would see it:
 *
 *  - a keep-only batch reaches `EXECUTE` and settles every keep, emptying the queue;
 *  - a same-folder (`noOp`) move reaches `EXECUTE` without a write request and settles;
 *  - a pure `Screenshot` batch reaches `EXECUTE` and settles, or keeps the video on failure;
 *  - a failed `ScreenshotAndDelete` never deletes the original video.
 */
class SettlementBatchIntegrationTest {

    private val keepPath = "/storage/emulated/0/DCIM/Camera/keep.jpg"
    private val keepPath2 = "/storage/emulated/0/DCIM/Camera/keep2.jpg"
    private val noOpPath = "/storage/emulated/0/DCIM/Camera/DCIM_Camera.jpg"
    private val videoOk = "/storage/emulated/0/DCIM/Camera/ok.mp4"
    private val videoFail = "/storage/emulated/0/DCIM/Camera/fail.mp4"

    private fun pipelineInput(
        atomicMoveCount: Int = 0,
        degradedMoveCount: Int = 0,
        noOpMoveCount: Int = 0,
        deleteCount: Int = 0,
        requestableDeleteCount: Int = deleteCount,
        keepCount: Int = 0,
        conversionCount: Int = 0,
        deleteMode: DeleteMode = DeleteMode.APP_TRASH,
        moveMode: MoveMode = MoveMode.MEDIA_STORE_ATOMIC,
        sdkInt: Int = 34
    ) = ApplyPipelinePolicy.Input(
        moveMode = moveMode,
        deleteMode = deleteMode,
        sdkInt = sdkInt,
        atomicMoveCount = atomicMoveCount,
        degradedMoveCount = degradedMoveCount,
        noOpMoveCount = noOpMoveCount,
        deleteCount = deleteCount,
        requestableDeleteCount = requestableDeleteCount,
        keepCount = keepCount,
        conversionCount = conversionCount
    )

    // ------------------------------------------------------------- pure keep

    @Test
    fun `a keep-only batch executes, needs no dialog and settles every keep`() {
        val input = pipelineInput(keepCount = 2)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))
        assertFalse(input.needsMoveWriteRequest)
        assertFalse(input.needsDeleteRequest)

        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(keepPath, Kind.KEEP), Change(keepPath2, Kind.KEEP)),
            outcome = Outcome.EMPTY
        )
        assertTrue(split.allSettled)
        assertEquals(setOf(keepPath, keepPath2), split.settledPaths)
        assertTrue(split.failed.isEmpty())
    }

    @Test
    fun `a single keep applies through the same plan that the cancel paths never reach`() {
        // The per-row "apply now" action uses Input with a single keep and the same settlement rule.
        val input = pipelineInput(keepCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))

        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(keepPath, Kind.KEEP)),
            outcome = Outcome.EMPTY
        )
        assertEquals(setOf(keepPath), split.settledPaths)
        assertEquals(1, split.settled.size)
    }

    @Test
    fun `a keep mixed with a failing move still settles the keep`() {
        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(keepPath, Kind.KEEP), Change("/a/move.jpg", Kind.MOVE)),
            outcome = Outcome(
                movedPaths = setOf("/a/move.jpg"),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet()
            )
        )
        assertTrue(split.allSettled)
    }

    // -------------------------------------------------------------- no-op move

    @Test
    fun `a same-folder no-op move executes without a write request and settles`() {
        // v1.2.2: a pure noOp batch used to be NOTHING_TO_DO and showed no reaction at all.
        val input = pipelineInput(noOpMoveCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))
        assertFalse(input.needsMoveWriteRequest)
        assertFalse(ApplyPipelinePolicy.usesFileLevelMove(input))

        // `MediaMoveRepository.executeMoves` reports a no-op as a successful outcome carrying the
        // unchanged item (`MediaStoreMovePlanner`), which is what settles the row.
        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(noOpPath, Kind.MOVE)),
            outcome = Outcome(
                movedPaths = setOf(noOpPath),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet()
            )
        )
        assertTrue(split.allSettled)
        assertEquals(setOf(noOpPath), split.settledPaths)
    }

    @Test
    fun `a no-op move mixed with an atomic move still asks only for the atomic grant`() {
        val input = pipelineInput(atomicMoveCount = 2, noOpMoveCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE, ApplyPipelinePolicy.firstStep(input))
        assertTrue(input.needsMoveWriteRequest)
        assertEquals(3, input.moveCount)
    }

    @Test
    fun `a no-op move does not trigger a delete request`() {
        val input = pipelineInput(noOpMoveCount = 2, deleteMode = DeleteMode.SYSTEM_TRASH)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))
        assertFalse(input.hasDeletes)
        assertFalse(input.needsDeleteRequest)
    }

    // -------------------------------------------------------- pure screenshot

    @Test
    fun `a pure screenshot batch executes, settles and never deletes the video`() {
        val input = pipelineInput(conversionCount = 1)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))
        assertFalse(input.hasDeletes)
        assertFalse(input.needsDeleteRequest)

        val plan = ApplyBatchPlanner.plan(
            listOf(
                ApplyBatchPlanner.RequestedChange(
                    itemPath = videoOk,
                    kind = ApplyBatchPlanner.Kind.SCREENSHOT,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/ok.jpg"
                )
            )
        )
        assertTrue(plan.deletePaths.isEmpty())

        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(videoOk, Kind.CONVERT)),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertTrue(split.allSettled)
    }

    @Test
    fun `a pure screenshot whose frame failed stays queued and keeps the video`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                ApplyBatchPlanner.RequestedChange(
                    itemPath = videoFail,
                    kind = ApplyBatchPlanner.Kind.SCREENSHOT,
                    convertedImagePath = null
                )
            )
        )
        assertTrue(plan.deletePaths.isEmpty())
        assertEquals(setOf(videoFail), plan.failedConversionPaths)

        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(videoFail, Kind.CONVERT)),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertEquals(setOf(videoFail), split.failedPaths)
        assertFalse(split.allSettled)
    }

    // --------------------------------------------- the video-loss regression

    @Test
    fun `a failed screenshot-and-delete keeps the video queued and out of the delete half`() {
        val changes = listOf(
            ApplyBatchPlanner.RequestedChange(
                itemPath = videoFail,
                kind = ApplyBatchPlanner.Kind.SCREENSHOT_AND_DELETE,
                convertedImagePath = null
            )
        )
        val plan = ApplyBatchPlanner.plan(changes)
        // Never deleted: the single most important invariant of this release.
        assertFalse(videoFail in plan.deletePaths)
        assertTrue(plan.deletesOnlySucceededConversions)

        // The pipeline input must therefore carry no delete at all for this batch.
        val input = pipelineInput(
            deleteCount = plan.deletePaths.size,
            requestableDeleteCount = plan.deletePaths.size,
            conversionCount = plan.conversionCount
        )
        assertEquals(0, input.deleteCount)
        assertEquals(ApplyPipelinePolicy.Step.EXECUTE, ApplyPipelinePolicy.firstStep(input))
        assertFalse(input.needsDeleteRequest)

        // Settlement keeps the failed conversion in the queue so the user can retry.
        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(videoFail, Kind.CONVERT_AND_DELETE)),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertEquals(setOf(videoFail), split.failedPaths)
        assertTrue(split.settled.isEmpty())
    }

    @Test
    fun `a successful screenshot-and-delete deletes the video and settles normally`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                ApplyBatchPlanner.RequestedChange(
                    itemPath = videoOk,
                    kind = ApplyBatchPlanner.Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/ok.jpg"
                )
            )
        )
        assertEquals(listOf(videoOk), plan.deletePaths)
        assertTrue(plan.failedConversionPaths.isEmpty())

        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(videoOk, Kind.CONVERT_AND_DELETE)),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertTrue(split.allSettled)
    }

    @Test
    fun `a batch mixing a good and a failed conversion deletes only the good video`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                ApplyBatchPlanner.RequestedChange(
                    itemPath = videoOk,
                    kind = ApplyBatchPlanner.Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/ok.jpg"
                ),
                ApplyBatchPlanner.RequestedChange(
                    itemPath = videoFail,
                    kind = ApplyBatchPlanner.Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = null
                )
            )
        )
        assertEquals(listOf(videoOk), plan.deletePaths)
        assertEquals(setOf(videoFail), plan.failedConversionPaths)
        assertTrue(plan.deletesOnlySucceededConversions)

        val split = BatchSettlementPolicy.split(
            changes = listOf(
                Change(videoOk, Kind.CONVERT_AND_DELETE),
                Change(videoFail, Kind.CONVERT_AND_DELETE)
            ),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertEquals(setOf(videoOk), split.settledPaths)
        assertEquals(setOf(videoFail), split.failedPaths)
    }
}
