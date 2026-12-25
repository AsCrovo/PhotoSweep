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

package com.cleansweep.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * JVM unit tests for [QueueFilteredViewPolicy]: subset matching with combined status + date range
 * filters, advancing/skipping/undoing inside a filtered view, preventing false task completion,
 * stepping inside completed-task read-only review, and reconciling after queue changes.
 */
class QueueFilteredViewPolicyTest {

    private data class FakeEntry(
        override val queuePath: String,
        override val queueFileName: String,
        override val queueAlbumName: String,
        override val queueDateTaken: Long,
        override val queueDateModified: Long = 0L
    ) : QueueSearchable

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDateTime.of(year, month, day, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun item(name: String, year: Int = 2026, month: Int = 12, day: Int = 10, album: String = "Camera") =
        FakeEntry(
            queuePath = "/storage/emulated/0/Pictures/$album/$name",
            queueFileName = name,
            queueAlbumName = album,
            queueDateTaken = at(year, month, day)
        )

    private fun path(name: String, album: String = "Camera") =
        "/storage/emulated/0/Pictures/$album/$name"

    // ----- Spec normalization -----

    @Test
    fun `specFromFilters returns null when no filter criterion is active`() {
        assertNull(QueueFilteredViewPolicy.specFromFilters())
        assertNull(QueueFilteredViewPolicy.specFromFilters(query = "   "))
        assertNull(QueueFilteredViewPolicy.specFromFilters(dateRange = QueueDateRange()))
    }

    @Test
    fun `specFromFilters upgrades legacy single date and trims query`() {
        val spec = QueueFilteredViewPolicy.specFromFilters(
            query = "  IMG_001  ",
            selectedDate = "2026-12-10",
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED)
        )
        assertEquals("IMG_001", spec?.query)
        assertEquals(QueueDateRange.singleDay("2026-12-10"), spec?.dateRange)
        assertEquals(setOf(QueueStatusFilter.UNPROCESSED), spec?.statusFilters)
        assertTrue(spec?.isActive == true)
    }

    // ----- Combined status multi-select + date range subset generation -----

    @Test
    fun `matchingIndices combines status multi-select OR with date range AND`() {
        val queue = listOf(
            item("01.jpg", day = 1), // KEPT, in range
            item("02.jpg", day = 2), // UNPROCESSED, in range
            item("03.jpg", day = 3), // SKIPPED, in range
            item("04.jpg", day = 4), // DELETE, in range
            item("05.jpg", day = 20), // UNPROCESSED, out of range
            item("06.jpg", day = 5)  // MOVE, in range
        )
        val statuses = mapOf(
            path("01.jpg") to QueueItemStatus.AppliedKeep,
            path("03.jpg") to QueueItemStatus.Skipped,
            path("04.jpg") to QueueItemStatus.PendingDelete,
            path("06.jpg") to QueueItemStatus.AppliedMove("Favorites")
        )
        val spec = QueueFilteredViewSpec(
            dateRange = QueueDateRange("2026-12-01", "2026-12-10"),
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED, QueueStatusFilter.SKIPPED)
        )

        val indices = QueueFilteredViewPolicy.matchingIndices(queue, spec, statuses)

        assertEquals(listOf(1, 2), indices)
    }

    @Test
    fun `matchingIndices handles query and external-new combined with status`() {
        val queue = listOf(
            item("CAT_01.jpg", album = "Pets"),
            item("DOG_01.jpg", album = "Pets"),
            item("CAT_02.jpg", album = "Travel"),
            item("CAT_03.jpg", album = "Pets")
        )
        val statuses = mapOf(
            path("CAT_01.jpg", "Pets") to QueueItemStatus.AppliedKeep
        )
        val spec = QueueFilteredViewSpec(
            query = "cat",
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED),
            onlyExternalNew = true
        )

        val indices = QueueFilteredViewPolicy.matchingIndices(
            queue = queue,
            spec = spec,
            statusByPath = statuses,
            newExternalPaths = setOf(path("CAT_01.jpg", "Pets"), path("CAT_03.jpg", "Pets"))
        )

        assertEquals(listOf(3), indices)
    }

    @Test
    fun `matchingIndices returns empty list when spec is inactive or queue is empty`() {
        val queue = listOf(item("01.jpg"))
        assertEquals(emptyList<Int>(), QueueFilteredViewPolicy.matchingIndices(queue, QueueFilteredViewSpec()))
        assertEquals(
            emptyList<Int>(),
            QueueFilteredViewPolicy.matchingIndices(
                emptyList<FakeEntry>(),
                QueueFilteredViewSpec(statusFilters = setOf(QueueStatusFilter.UNPROCESSED))
            )
        )
    }

    // ----- Snapshot & card stack preview -----

    @Test
    fun `snapshot exposes accurate filtered counter and next card preview`() {
        val matching = listOf(1, 4, 7, 9)

        val first = QueueFilteredViewPolicy.snapshot(matching, currentIndex = 1)
        assertEquals(4, first.total)
        assertEquals(1, first.positionOneBased)
        assertFalse(first.hasPrevious)
        assertTrue(first.hasNext)
        assertEquals(4, first.nextQueueIndex())
        assertTrue(first.hasThirdCard())

        val third = QueueFilteredViewPolicy.snapshot(matching, currentIndex = 7)
        assertEquals(3, third.positionOneBased)
        assertTrue(third.hasPrevious)
        assertTrue(third.hasNext)
        assertEquals(9, third.nextQueueIndex())
        assertFalse(third.hasThirdCard())

        val last = QueueFilteredViewPolicy.snapshot(matching, currentIndex = 9)
        assertEquals(4, last.positionOneBased)
        assertTrue(last.hasPrevious)
        assertFalse(last.hasNext)
        assertNull(last.nextQueueIndex())
        assertFalse(last.hasThirdCard())
    }

    @Test
    fun `entryIndex keeps current item when it matches or jumps to first match otherwise`() {
        assertEquals(4, QueueFilteredViewPolicy.entryIndex(listOf(1, 4, 7), currentIndex = 4))
        assertEquals(1, QueueFilteredViewPolicy.entryIndex(listOf(1, 4, 7), currentIndex = 2))
        assertEquals(-1, QueueFilteredViewPolicy.entryIndex(emptyList(), currentIndex = 0))
    }

    // ----- Advancing / skipping / undo in filtered view -----

    @Test
    fun `nextIndexAfterAction in unprocessed-only view skips decided items and wraps to remaining`() {
        val queue = listOf(
            item("01.jpg"), // index 0, unprocessed (jumped past earlier)
            item("02.jpg"), // index 1, kept
            item("03.jpg"), // index 2, just acted on -> now pending keep
            item("04.jpg")  // index 3, unprocessed
        )
        val spec = QueueFilteredViewSpec(statusFilters = setOf(QueueStatusFilter.UNPROCESSED))

        // After acting on index 2, live matchingIndices becomes [0, 3]
        val next = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0, 3),
            actedIndex = 2,
            spec = spec,
            handledIds = setOf(path("02.jpg"), path("03.jpg"))
        )
        assertEquals(3, next)

        // After acting on index 3, live matchingIndices becomes [0] -> wraps to index 0
        val wrapped = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0),
            actedIndex = 3,
            spec = spec,
            handledIds = setOf(path("02.jpg"), path("03.jpg"), path("04.jpg"))
        )
        assertEquals(0, wrapped)

        // After acting on index 0, live matchingIndices becomes [] -> exhausted (-1)
        val done = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = emptyList(),
            actedIndex = 0,
            spec = spec,
            handledIds = setOf(path("01.jpg"), path("02.jpg"), path("03.jpg"), path("04.jpg"))
        )
        assertEquals(-1, done)
    }

    @Test
    fun `nextIndexAfterAction in unprocessed-plus-skipped avoids looping on skipped items`() {
        val queue = listOf(
            item("01.jpg"), // skipped
            item("02.jpg"), // unprocessed -> just skipped
            item("03.jpg")  // skipped
        )
        val spec = QueueFilteredViewSpec(
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED, QueueStatusFilter.SKIPPED)
        )
        val allSkipped = setOf(path("01.jpg"), path("02.jpg"), path("03.jpg"))

        // Moving forward from index 0 to index 1 still works
        val step1 = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0, 1, 2),
            actedIndex = 0,
            spec = spec,
            handledIds = setOf(path("01.jpg"))
        )
        assertEquals(1, step1)

        // At last index 2, wrap-around checks handledIds -> none untouched -> -1 (no infinite loop)
        val stepEnd = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0, 1, 2),
            actedIndex = 2,
            spec = spec,
            handledIds = allSkipped
        )
        assertEquals(-1, stepEnd)
    }

    @Test
    fun `nextIndexAfterAction in date-range-only view advances strictly forward and stops at end`() {
        val queue = listOf(
            item("01.jpg", day = 2),
            item("02.jpg", day = 3),
            item("03.jpg", day = 4)
        )
        val spec = QueueFilteredViewSpec(dateRange = QueueDateRange("2026-12-01", "2026-12-05"))

        val next = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0, 1, 2),
            actedIndex = 1,
            spec = spec,
            handledIds = setOf(path("02.jpg"))
        )
        assertEquals(2, next)

        // Index 0 was skipped earlier, but date-range-only view must stop at end instead of looping
        val exhausted = QueueFilteredViewPolicy.nextIndexAfterAction(
            queue = queue,
            matchingIndices = listOf(0, 1, 2),
            actedIndex = 2,
            spec = spec,
            handledIds = setOf(path("02.jpg"), path("03.jpg"))
        )
        assertEquals(-1, exhausted)
    }

    @Test
    fun `nextIndexAfterAction in non-unprocessed status view walks forward without looping`() {
        val queue = listOf(
            item("01.jpg"),
            item("02.jpg"),
            item("03.jpg")
        )
        val spec = QueueFilteredViewSpec(statusFilters = setOf(QueueStatusFilter.KEPT))

        // Acting KEEP on index 0 keeps it in KEPT bucket; advance moves to index 1
        assertEquals(
            1,
            QueueFilteredViewPolicy.nextIndexAfterAction(
                queue = queue,
                matchingIndices = listOf(0, 1, 2),
                actedIndex = 0,
                spec = spec
            )
        )

        // At last item index 2, returns -1 instead of wrapping
        assertEquals(
            -1,
            QueueFilteredViewPolicy.nextIndexAfterAction(
                queue = queue,
                matchingIndices = listOf(0, 1, 2),
                actedIndex = 2,
                spec = spec
            )
        )
    }

    // ----- False completion protection -----

    @Test
    fun `isFullQueueCompleted stays false when filtered subset ends but full queue has untouched items`() {
        val fullPaths = listOf(path("01.jpg"), path("02.jpg"), path("03.jpg"))
        assertFalse(
            QueueFilteredViewPolicy.isFullQueueCompleted(
                fullQueuePaths = fullPaths,
                committedPaths = setOf(path("01.jpg"), path("02.jpg")),
                pendingCount = 0
            )
        )
    }

    @Test
    fun `isFullQueueCompleted stays false while pending changes exist`() {
        val fullPaths = listOf(path("01.jpg"), path("02.jpg"))
        assertFalse(
            QueueFilteredViewPolicy.isFullQueueCompleted(
                fullQueuePaths = fullPaths,
                committedPaths = fullPaths.toSet(),
                pendingCount = 1
            )
        )
    }

    @Test
    fun `isFullQueueCompleted is true only when every item in full queue is committed with zero pending`() {
        val fullPaths = listOf(path("01.jpg"), path("02.jpg"))
        assertTrue(
            QueueFilteredViewPolicy.isFullQueueCompleted(
                fullQueuePaths = fullPaths,
                committedPaths = fullPaths.toSet(),
                pendingCount = 0
            )
        )
        assertFalse(
            QueueFilteredViewPolicy.isFullQueueCompleted(
                fullQueuePaths = emptyList(),
                committedPaths = emptySet(),
                pendingCount = 0
            )
        )
    }

    // ----- Completed review stepping -----

    @Test
    fun `stepIndex navigates strictly through matching indices in both directions`() {
        val matching = listOf(2, 5, 8)
        assertEquals(5, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 2, delta = 1))
        assertEquals(8, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 5, delta = 1))
        assertEquals(-1, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 8, delta = 1))
        assertEquals(5, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 8, delta = -1))
        assertEquals(-1, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 2, delta = -1))
        // Recovery when currentIndex is outside matching indices
        assertEquals(5, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 3, delta = 1))
        assertEquals(2, QueueFilteredViewPolicy.stepIndex(matching, currentIndex = 3, delta = -1))
    }

    // ----- Reconciliation after queue reorder / sync -----

    @Test
    fun `reconcileCurrentIndex preserves item by path across reorder and falls back cleanly`() {
        val reordered = listOf(
            item("03.jpg"),
            item("01.jpg"),
            item("02.jpg")
        )
        // Path "02.jpg" moved to index 2
        assertEquals(
            2,
            QueueFilteredViewPolicy.reconcileCurrentIndex(
                queue = reordered,
                matchingIndices = listOf(0, 2),
                currentItemPath = path("02.jpg"),
                fallbackIndex = 0
            )
        )
        // Current item vanished: pick first matching index >= fallbackIndex
        assertEquals(
            2,
            QueueFilteredViewPolicy.reconcileCurrentIndex(
                queue = reordered,
                matchingIndices = listOf(0, 2),
                currentItemPath = path("deleted.jpg"),
                fallbackIndex = 1
            )
        )
        // Fallback past end: wrap to first matching index
        assertEquals(
            0,
            QueueFilteredViewPolicy.reconcileCurrentIndex(
                queue = reordered,
                matchingIndices = listOf(0, 2),
                currentItemPath = path("deleted.jpg"),
                fallbackIndex = 10
            )
        )
        // Empty matchingIndices: -1
        assertEquals(
            -1,
            QueueFilteredViewPolicy.reconcileCurrentIndex(
                queue = reordered,
                matchingIndices = emptyList(),
                currentItemPath = path("02.jpg"),
                fallbackIndex = 0
            )
        )
    }

    // ----- Banner summary formatting -----

    @Test
    fun `formatFilterSummary combines status date new-only and query in stable order`() {
        val labels = mapOf(
            QueueStatusFilter.UNPROCESSED to "未处理",
            QueueStatusFilter.SKIPPED to "已跳过"
        )
        val spec = QueueFilteredViewSpec(
            query = "cat",
            dateRange = QueueDateRange("2026-12-01", "2026-12-07"),
            statusFilters = setOf(QueueStatusFilter.SKIPPED, QueueStatusFilter.UNPROCESSED),
            onlyExternalNew = true
        )
        val summary = QueueFilteredViewPolicy.formatFilterSummary(
            spec = spec,
            statusLabels = labels,
            fromPrefix = "起",
            toPrefix = "至",
            newOnlyLabel = "新增"
        )
        assertEquals("未处理/已跳过 · 2026-12-01 ~ 12-07 · 新增 · “cat”", summary)
    }
}
