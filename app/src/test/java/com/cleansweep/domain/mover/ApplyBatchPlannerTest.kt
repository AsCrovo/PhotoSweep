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

import com.cleansweep.domain.mover.ApplyBatchPlanner.Kind
import com.cleansweep.domain.mover.ApplyBatchPlanner.RequestedChange
import com.cleansweep.domain.mover.BatchSettlementPolicy.Change
import com.cleansweep.domain.mover.BatchSettlementPolicy.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins down the data-safety rules of the apply pipeline.
 *
 * The headline regression: a `ScreenshotAndDelete` whose frame extraction failed used to put the
 * original video into the delete half anyway, so a failed conversion destroyed the only copy of the
 * video. The planner now keeps such a change in `failedConversionPaths` and out of `deletePaths`,
 * and the settlement policy keeps it queued for a retry.
 */
class ApplyBatchPlannerTest {

    private val videoA = "/storage/emulated/0/DCIM/Camera/A.mp4"
    private val videoB = "/storage/emulated/0/DCIM/Camera/B.mp4"
    private val photo = "/storage/emulated/0/DCIM/Camera/IMG.jpg"
    private val moveTarget = "/storage/emulated/0/Pictures/Sorted"

    // ------------------------------------------------------- keep-only batches

    @Test
    fun `a keep never moves or deletes anything`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(RequestedChange(photo, Kind.KEEP))
        )
        assertTrue(plan.moveTargets.isEmpty())
        assertTrue(plan.deletePaths.isEmpty())
        assertTrue(plan.failedConversionPaths.isEmpty())
        assertEquals(0, plan.conversionCount)
        assertTrue(plan.deletesOnlySucceededConversions)
    }

    // ------------------------------------------------- pure screenshot batches

    @Test
    fun `a successful screenshot neither moves nor deletes the video`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/A.jpg"
                )
            )
        )
        assertTrue(plan.deletePaths.isEmpty())
        assertTrue(plan.moveTargets.isEmpty())
        assertTrue(plan.failedConversionPaths.isEmpty())
        assertEquals(setOf(videoA), plan.succeededConversionPaths)
        assertEquals(1, plan.conversionCount)
    }

    @Test
    fun `a failed screenshot keeps the video and reports the failure`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(RequestedChange(itemPath = videoA, kind = Kind.SCREENSHOT, convertedImagePath = null))
        )
        assertTrue(plan.deletePaths.isEmpty())
        assertEquals(setOf(videoA), plan.failedConversionPaths)
        assertTrue(plan.succeededConversionPaths.isEmpty())
        assertTrue(plan.deletesOnlySucceededConversions)
    }

    // ------------------------------------- screenshot-and-delete (the bug)

    @Test
    fun `a failed screenshot-and-delete must NEVER delete the original video`() {
        // The exact regression: frame extraction returned nothing, but the old code added the
        // video to `itemsToDelete` unconditionally. The video has to survive, the change stays
        // queued and the failure is reported.
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = null
                )
            )
        )
        assertFalse("a failed conversion must never be deleted", videoA in plan.deletePaths)
        assertTrue(plan.deletePaths.isEmpty())
        assertEquals(setOf(videoA), plan.failedConversionPaths)
        assertTrue(plan.deletesOnlySucceededConversions)
    }

    @Test
    fun `a successful screenshot-and-delete deletes only the original video`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/A.jpg"
                )
            )
        )
        assertEquals(listOf(videoA), plan.deletePaths)
        assertTrue(plan.failedConversionPaths.isEmpty())
        assertEquals(setOf(videoA), plan.succeededConversionPaths)
    }

    @Test
    fun `a converted frame can itself be moved to the target folder`() {
        val imagePath = "/storage/emulated/0/DCIM/Camera/A.jpg"
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    targetFolderPath = moveTarget,
                    convertedImagePath = imagePath
                )
            )
        )
        assertEquals(mapOf(imagePath to moveTarget), plan.moveTargets)
        assertEquals(listOf(videoA), plan.deletePaths)
    }

    @Test
    fun `a failed conversion with a move target does not move the video either`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    targetFolderPath = moveTarget,
                    convertedImagePath = null
                )
            )
        )
        assertTrue(plan.moveTargets.isEmpty())
        assertTrue(plan.deletePaths.isEmpty())
    }

    @Test
    fun `a mixed conversion batch deletes only the videos whose frame succeeded`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(
                    itemPath = videoA,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = "/storage/emulated/0/DCIM/Camera/A.jpg"
                ),
                RequestedChange(
                    itemPath = videoB,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = null
                )
            )
        )
        assertEquals(listOf(videoA), plan.deletePaths)
        assertEquals(setOf(videoB), plan.failedConversionPaths)
        assertEquals(setOf(videoA), plan.succeededConversionPaths)
        assertEquals(2, plan.conversionCount)
        assertTrue(plan.deletesOnlySucceededConversions)
    }

    // --------------------------------------------------- ordinary move/delete

    @Test
    fun `a plain move targets the original item`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(RequestedChange(photo, Kind.MOVE, targetFolderPath = moveTarget))
        )
        assertEquals(mapOf(photo to moveTarget), plan.moveTargets)
        assertTrue(plan.deletePaths.isEmpty())
    }

    @Test
    fun `a plain delete is routed to the delete half`() {
        val plan = ApplyBatchPlanner.plan(listOf(RequestedChange(photo, Kind.DELETE)))
        assertEquals(listOf(photo), plan.deletePaths)
        assertTrue(plan.moveTargets.isEmpty())
        assertTrue(plan.deletesOnlySucceededConversions)
    }

    @Test
    fun `a mixed batch plans every action independently`() {
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(photo, Kind.KEEP),
                RequestedChange("/a/move.jpg", Kind.MOVE, targetFolderPath = moveTarget),
                RequestedChange("/a/del.jpg", Kind.DELETE),
                RequestedChange(
                    videoA,
                    Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = "/a/A.jpg"
                ),
                RequestedChange(videoB, Kind.SCREENSHOT_AND_DELETE, convertedImagePath = null)
            )
        )
        assertEquals(mapOf("/a/move.jpg" to moveTarget), plan.moveTargets)
        assertEquals(listOf("/a/del.jpg", videoA), plan.deletePaths)
        assertEquals(setOf(videoB), plan.failedConversionPaths)
    }

    @Test
    fun `the delete safety invariant holds for every conversion combination`() {
        val conversions = listOf(videoA, videoB)
        val combinations = (0..3).map { mask ->
            conversions.mapIndexed { index, path ->
                RequestedChange(
                    itemPath = path,
                    kind = Kind.SCREENSHOT_AND_DELETE,
                    convertedImagePath = if (mask and (1 shl index) != 0) "$path.jpg" else null
                )
            }
        }
        combinations.forEach { batch ->
            val plan = ApplyBatchPlanner.plan(batch)
            assertTrue(plan.deletesOnlySucceededConversions)
            batch.forEach { change ->
                val succeeded = change.convertedImagePath != null
                assertEquals(
                    "delete verdict for ${change.itemPath}",
                    succeeded,
                    change.itemPath in plan.deletePaths
                )
                assertEquals(
                    "failure verdict for ${change.itemPath}",
                    !succeeded,
                    change.itemPath in plan.failedConversionPaths
                )
            }
        }
    }

    // ----------------------------------- planner -> settlement integration

    @Test
    fun `a failed screenshot-and-delete stays queued and a successful one settles`() {
        val changes = listOf(
            RequestedChange(videoA, Kind.SCREENSHOT_AND_DELETE, convertedImagePath = "/a/A.jpg"),
            RequestedChange(videoB, Kind.SCREENSHOT_AND_DELETE, convertedImagePath = null)
        )
        val plan = ApplyBatchPlanner.plan(changes)

        // What the ViewModel feeds to the settlement policy: failed conversions come from the
        // planner, deletes only from the planned delete half.
        val split = BatchSettlementPolicy.split(
            changes = changes.map {
                Change(
                    itemPath = it.itemPath,
                    kind = BatchSettlementPolicy.Kind.CONVERT_AND_DELETE
                )
            },
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertEquals(setOf(videoA), split.settledPaths)
        assertEquals(setOf(videoB), split.failedPaths)
    }

    @Test
    fun `a pure screenshot batch settles whether or not a frame was produced`() {
        val okPath = "/a/ok.mp4"
        val failedPath = "/a/failed.mp4"
        val plan = ApplyBatchPlanner.plan(
            listOf(
                RequestedChange(okPath, Kind.SCREENSHOT, convertedImagePath = "/a/ok.jpg"),
                RequestedChange(failedPath, Kind.SCREENSHOT, convertedImagePath = null)
            )
        )
        val split = BatchSettlementPolicy.split(
            changes = listOf(Change(okPath, BatchSettlementPolicy.Kind.CONVERT), Change(failedPath, BatchSettlementPolicy.Kind.CONVERT)),
            outcome = Outcome(
                movedPaths = emptySet(),
                failedMovePaths = emptySet(),
                failedDeletePaths = emptySet(),
                failedConversionPaths = plan.failedConversionPaths
            )
        )
        assertEquals(setOf(okPath), split.settledPaths)
        assertEquals(setOf(failedPath), split.failedPaths)
    }
}
