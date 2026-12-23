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

package com.cleansweep.domain.task

import com.cleansweep.domain.search.QueueItemStatus
import com.cleansweep.domain.search.QueueStatusFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules behind revisiting a task that is already completed without resetting its progress:
 *
 *  - the completed panel must always offer at least one read-only entry back into the photos;
 *  - every entry maps onto the jump sheet's existing status buckets, so the browser reuses the
 *    sheet's filtering, search and jump logic;
 *  - a non-empty pending batch or a task-less session never shows the completed panel.
 */
class CompletedTaskReviewPolicyTest {

    private val statuses = mapOf(
        "/a/1.jpg" to QueueItemStatus.AppliedKeep,
        "/a/2.jpg" to QueueItemStatus.AppliedKeep,
        "/a/3.jpg" to QueueItemStatus.AppliedDelete,
        "/a/4.jpg" to QueueItemStatus.AppliedMove("Trips"),
        "/a/5.jpg" to QueueItemStatus.Skipped
    )
    private val queue = listOf("/a/1.jpg", "/a/2.jpg", "/a/3.jpg", "/a/4.jpg", "/a/5.jpg", "/a/6.jpg")

    // ------------------------------------------------------------ summary

    @Test
    fun `summary counts every bucket and treats missing paths as unprocessed`() {
        val summary = CompletedTaskReviewPolicy.summarize(queue, statuses)
        assertEquals(6, summary.total)
        assertEquals(2, summary.kept)
        assertEquals(1, summary.deleted)
        assertEquals(1, summary.moved)
        assertEquals(1, summary.skipped)
        assertEquals(1, summary.unprocessed)
        assertEquals(4, summary.processed)
        assertTrue(summary.hasPhotos)
    }

    @Test
    fun `pending statuses are counted into their final buckets`() {
        val pending = mapOf(
            "/a/1.jpg" to QueueItemStatus.PendingKeep,
            "/a/2.jpg" to QueueItemStatus.PendingDelete,
            "/a/3.jpg" to QueueItemStatus.PendingMove("Camera")
        )
        val summary = CompletedTaskReviewPolicy.summarize(listOf("/a/1.jpg", "/a/2.jpg", "/a/3.jpg"), pending)
        assertEquals(1, summary.kept)
        assertEquals(1, summary.deleted)
        assertEquals(1, summary.moved)
        assertEquals(3, summary.processed)
    }

    @Test
    fun `an empty queue summarizes to zero without crashing`() {
        val summary = CompletedTaskReviewPolicy.summarize(emptyList(), emptyMap())
        assertEquals(0, summary.total)
        assertEquals(0, summary.processed)
        assertFalse(summary.hasPhotos)
    }

    // ------------------------------------------------------------ filter presets

    @Test
    fun `kept mode maps to the kept status bucket`() {
        assertEquals(
            setOf(QueueStatusFilter.KEPT),
            CompletedTaskReviewPolicy.filterFor(CompletedTaskReviewPolicy.ReviewMode.KEPT)
        )
    }

    @Test
    fun `processed mode maps to kept, delete and move`() {
        assertEquals(
            setOf(QueueStatusFilter.KEPT, QueueStatusFilter.DELETE, QueueStatusFilter.MOVE),
            CompletedTaskReviewPolicy.filterFor(CompletedTaskReviewPolicy.ReviewMode.PROCESSED)
        )
    }

    @Test
    fun `all mode clears the status filter`() {
        assertTrue(CompletedTaskReviewPolicy.filterFor(CompletedTaskReviewPolicy.ReviewMode.ALL).isEmpty())
        assertTrue(CompletedTaskReviewPolicy.clearedFilters().isEmpty())
    }

    @Test
    fun `skipped mode maps to the skipped bucket`() {
        assertEquals(
            setOf(QueueStatusFilter.SKIPPED),
            CompletedTaskReviewPolicy.filterFor(CompletedTaskReviewPolicy.ReviewMode.SKIPPED)
        )
    }

    // ------------------------------------------------------------ panel entries

    @Test
    fun `a completed task with only kept photos still offers a working view-all entry`() {
        val summary = CompletedTaskReviewPolicy.summarize(
            queuePaths = listOf("/a/1.jpg", "/a/2.jpg"),
            statusByPath = mapOf(
                "/a/1.jpg" to QueueItemStatus.AppliedKeep,
                "/a/2.jpg" to QueueItemStatus.AppliedKeep
            )
        )
        val options = CompletedTaskReviewPolicy.optionsFor(summary).associateBy { it.mode }
        assertTrue(options.getValue(CompletedTaskReviewPolicy.ReviewMode.KEPT).enabled)
        assertEquals(2, options.getValue(CompletedTaskReviewPolicy.ReviewMode.KEPT).count)
        assertTrue(options.getValue(CompletedTaskReviewPolicy.ReviewMode.PROCESSED).enabled)
        assertTrue(options.getValue(CompletedTaskReviewPolicy.ReviewMode.ALL).enabled)
        assertEquals(2, options.getValue(CompletedTaskReviewPolicy.ReviewMode.ALL).count)
        assertFalse(options.getValue(CompletedTaskReviewPolicy.ReviewMode.SKIPPED).enabled)
    }

    @Test
    fun `entries with zero matching photos are disabled but view-all stays enabled`() {
        val summary = CompletedTaskReviewPolicy.summarize(
            queuePaths = listOf("/a/1.jpg"),
            statusByPath = mapOf("/a/1.jpg" to QueueItemStatus.AppliedDelete)
        )
        val options = CompletedTaskReviewPolicy.optionsFor(summary).associateBy { it.mode }
        assertFalse(options.getValue(CompletedTaskReviewPolicy.ReviewMode.KEPT).enabled)
        assertTrue(options.getValue(CompletedTaskReviewPolicy.ReviewMode.PROCESSED).enabled)
        assertTrue(options.getValue(CompletedTaskReviewPolicy.ReviewMode.ALL).enabled)
        assertFalse(options.getValue(CompletedTaskReviewPolicy.ReviewMode.SKIPPED).enabled)
    }

    @Test
    fun `options always cover every review mode in a stable order`() {
        val options = CompletedTaskReviewPolicy.optionsFor(
            CompletedTaskReviewPolicy.summarize(queue, statuses)
        )
        assertEquals(
            listOf(
                CompletedTaskReviewPolicy.ReviewMode.KEPT,
                CompletedTaskReviewPolicy.ReviewMode.PROCESSED,
                CompletedTaskReviewPolicy.ReviewMode.ALL,
                CompletedTaskReviewPolicy.ReviewMode.SKIPPED
            ),
            options.map { it.mode }
        )
    }

    // ------------------------------------------------------------ completed panel visibility

    @Test
    fun `the completed panel shows only for a task with an exhausted queue and nothing pending`() {
        assertTrue(
            CompletedTaskReviewPolicy.shouldShowCompletedPanel(
                taskId = 7L,
                isSortingComplete = true,
                pendingCount = 0
            )
        )
        assertFalse(
            CompletedTaskReviewPolicy.shouldShowCompletedPanel(
                taskId = 7L,
                isSortingComplete = false,
                pendingCount = 0
            )
        )
        assertFalse(
            CompletedTaskReviewPolicy.shouldShowCompletedPanel(
                taskId = 7L,
                isSortingComplete = true,
                pendingCount = 1
            )
        )
        assertFalse(
            CompletedTaskReviewPolicy.shouldShowCompletedPanel(
                taskId = 0L,
                isSortingComplete = true,
                pendingCount = 0
            )
        )
    }
}
