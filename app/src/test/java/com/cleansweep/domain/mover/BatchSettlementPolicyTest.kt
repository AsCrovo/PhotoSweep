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

import com.cleansweep.domain.mover.BatchSettlementPolicy.Change
import com.cleansweep.domain.mover.BatchSettlementPolicy.Kind
import com.cleansweep.domain.mover.BatchSettlementPolicy.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the per-item settlement rule of an applied batch.
 *
 * The bug: a single failed move used to keep the whole batch pending and skip every album-count
 * update, so the summary sheet listed photos that had already moved. The rule is now per item, and
 * these tests state it for each action kind.
 */
class BatchSettlementPolicyTest {

    private fun change(path: String, kind: Kind) = Change(itemPath = path, kind = kind)

    private fun outcome(
        moved: Set<String> = emptySet(),
        failedMove: Set<String> = emptySet(),
        failedDelete: Set<String> = emptySet(),
        failedConversion: Set<String> = emptySet()
    ) = Outcome(
        movedPaths = moved,
        failedMovePaths = failedMove,
        failedDeletePaths = failedDelete,
        failedConversionPaths = failedConversion
    )

    // ------------------------------------------------------------------- keeps

    @Test
    fun `a keep always settles because it never touches the disk`() {
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.jpg", Kind.KEEP)),
            Outcome.EMPTY
        )
        assertEquals(setOf("/a/1.jpg"), split.settledPaths)
        assertTrue(split.failedPaths.isEmpty())
    }

    @Test
    fun `a screenshot settles when the conversion worked`() {
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.mp4", Kind.CONVERT)),
            Outcome.EMPTY
        )
        assertEquals(setOf("/a/1.mp4"), split.settledPaths)
    }

    @Test
    fun `a screenshot whose conversion failed stays queued`() {
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.mp4", Kind.CONVERT)),
            outcome(failedConversion = setOf("/a/1.mp4"))
        )
        assertEquals(setOf("/a/1.mp4"), split.failedPaths)
    }

    // ------------------------------------------------------------------- moves

    @Test
    fun `a move settles only when it produced a new item`() {
        val split = BatchSettlementPolicy.split(
            listOf(
                change("/a/1.jpg", Kind.MOVE),
                change("/a/2.jpg", Kind.MOVE)
            ),
            outcome(moved = setOf("/a/1.jpg"), failedMove = setOf("/a/2.jpg"))
        )
        assertEquals(setOf("/a/1.jpg"), split.settledPaths)
        assertEquals(setOf("/a/2.jpg"), split.failedPaths)
    }

    @Test
    fun `a move nobody reported on is treated as failed, not as done`() {
        // Silently settling it would hide a lost photo from the user.
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.jpg", Kind.MOVE)),
            Outcome.EMPTY
        )
        assertEquals(setOf("/a/1.jpg"), split.failedPaths)
    }

    // ----------------------------------------------------------------- deletes

    @Test
    fun `a delete settles unless its half failed`() {
        val split = BatchSettlementPolicy.split(
            listOf(
                change("/a/1.jpg", Kind.DELETE),
                change("/a/2.jpg", Kind.DELETE)
            ),
            outcome(failedDelete = setOf("/a/2.jpg"))
        )
        assertEquals(setOf("/a/1.jpg"), split.settledPaths)
        assertEquals(setOf("/a/2.jpg"), split.failedPaths)
    }

    @Test
    fun `a screenshot and delete needs both halves to have worked`() {
        val split = BatchSettlementPolicy.split(
            listOf(
                change("/a/ok.mp4", Kind.CONVERT_AND_DELETE),
                change("/a/no-delete.mp4", Kind.CONVERT_AND_DELETE),
                change("/a/no-frame.mp4", Kind.CONVERT_AND_DELETE)
            ),
            outcome(
                failedDelete = setOf("/a/no-delete.mp4"),
                failedConversion = setOf("/a/no-frame.mp4")
            )
        )
        assertEquals(setOf("/a/ok.mp4"), split.settledPaths)
        assertEquals(setOf("/a/no-delete.mp4", "/a/no-frame.mp4"), split.failedPaths)
    }

    // ------------------------------------------------------- partial failures

    @Test
    fun `a partial batch settles its successes and keeps only the failures`() {
        val split = BatchSettlementPolicy.split(
            listOf(
                change("/a/moved.jpg", Kind.MOVE),
                change("/a/failed.jpg", Kind.MOVE),
                change("/a/kept.jpg", Kind.KEEP),
                change("/a/deleted.jpg", Kind.DELETE)
            ),
            outcome(moved = setOf("/a/moved.jpg"), failedMove = setOf("/a/failed.jpg"))
        )
        assertEquals(setOf("/a/moved.jpg", "/a/kept.jpg", "/a/deleted.jpg"), split.settledPaths)
        assertEquals(setOf("/a/failed.jpg"), split.failedPaths)
        assertFalse(split.allFailed)
        assertFalse(split.allSettled)
    }

    @Test
    fun `a total failure settles nothing`() {
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.jpg", Kind.MOVE), change("/a/2.jpg", Kind.MOVE)),
            outcome(failedMove = setOf("/a/1.jpg", "/a/2.jpg"))
        )
        assertTrue(split.allFailed)
        assertEquals(2, split.failedPaths.size)
        assertTrue(split.settledPaths.isEmpty())
    }

    @Test
    fun `a full success settles everything`() {
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.jpg", Kind.MOVE), change("/a/2.jpg", Kind.DELETE)),
            outcome(moved = setOf("/a/1.jpg"))
        )
        assertTrue(split.allSettled)
    }

    @Test
    fun `an empty batch settles nothing and fails nothing`() {
        val split = BatchSettlementPolicy.split(emptyList(), Outcome.EMPTY)
        assertTrue(split.settled.isEmpty())
        assertTrue(split.failed.isEmpty())
        assertFalse(split.allSettled)
        assertFalse(split.allFailed)
    }

    @Test
    fun `the same path twice is reported with its own verdict each time`() {
        // The queue never holds two changes for one photo, but a converted screenshot can legitimately
        // map two changes onto one path; both must agree rather than one winning arbitrarily.
        val split = BatchSettlementPolicy.split(
            listOf(change("/a/1.jpg", Kind.MOVE), change("/a/1.jpg", Kind.KEEP)),
            outcome(moved = setOf("/a/1.jpg"))
        )
        assertEquals(setOf("/a/1.jpg"), split.settledPaths)
        assertTrue(split.failedPaths.isEmpty())
        assertEquals(2, split.settled.size)
    }
}
