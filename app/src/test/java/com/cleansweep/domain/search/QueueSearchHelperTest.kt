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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Covers the pure rules behind the phase 4 jump/search sheet.
 *
 * Every case mirrors something the user can really do in the sheet: type a file name or an album,
 * narrow to one day, filter to externally added photos, or type a page number that does not exist.
 */
class QueueSearchHelperTest {

    /** Minimal stand-in for MediaItem: the helper only needs the five searchable fields. */
    private data class FakeEntry(
        override val queuePath: String,
        override val queueFileName: String,
        override val queueAlbumName: String,
        override val queueDateTaken: Long,
        override val queueDateModified: Long = 0L
    ) : QueueSearchable

    /** Millisecond timestamp for a local wall-clock time, so date labels do not depend on the CI zone. */
    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDateTime.of(year, month, day, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun entry(
        name: String,
        album: String = "Camera",
        taken: Long = at(2026, 12, 7)
    ): FakeEntry = FakeEntry(
        queuePath = "/storage/emulated/0/Pictures/$album/$name",
        queueFileName = name,
        queueAlbumName = album,
        queueDateTaken = taken
    )

    private fun labels(matches: List<QueueItemMatch<FakeEntry>>): List<String> =
        matches.map { it.item.queueFileName }

    private fun indices(matches: List<QueueItemMatch<FakeEntry>>): List<Int> =
        matches.map { it.index }

    // ----- Date labels and buckets -----

    @Test
    fun `date label renders the day as yyyy-MM-dd`() {
        assertEquals("2026-12-07", QueueSearchHelper.dateLabel(at(2026, 12, 7), 0L))
        assertEquals("2025-01-02", QueueSearchHelper.dateLabel(at(2025, 1, 2), 0L))
    }

    @Test
    fun `date label falls back to the modification time when no capture time exists`() {
        assertEquals("2024-03-09", QueueSearchHelper.dateLabel(0L, at(2024, 3, 9)))
        assertEquals("", QueueSearchHelper.dateLabel(0L, 0L))
    }

    @Test
    fun `compact date label drops the separators`() {
        assertEquals("20261207", QueueSearchHelper.compactDateLabel(at(2026, 12, 7), 0L))
        assertEquals("", QueueSearchHelper.compactDateLabel(0L, 0L))
    }

    @Test
    fun `effective timestamp prefers capture time over modification time`() {
        val taken = at(2026, 12, 7)
        val modified = at(2026, 12, 6)
        assertEquals(taken, QueueSearchHelper.effectiveTimestamp(taken, modified))
        assertEquals(modified, QueueSearchHelper.effectiveTimestamp(0L, modified))
        assertEquals(0L, QueueSearchHelper.effectiveTimestamp(0L, 0L))
    }

    @Test
    fun `effective timestamp repairs a capture time that arrives in seconds`() {
        // Some providers hand out DATE_TAKEN in seconds; the jump sheet must not render year 56529.
        assertEquals(1_717_243_200_000L, QueueSearchHelper.effectiveTimestamp(1_717_243_200L, 0L))
        assertEquals(
            1_717_243_200_000L,
            QueueSearchHelper.effectiveTimestamp(1_717_243_200_000_000L, 0L)
        )
    }

    @Test
    fun `date buckets keep queue order and count the photos of each day`() {
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 12, 7)),
            entry("b.jpg", taken = at(2026, 12, 6)),
            entry("c.jpg", taken = at(2026, 12, 7)),
            entry("d.jpg", taken = at(2026, 12, 5)),
            entry("e.jpg", taken = at(2026, 12, 6, hour = 8))
        )

        val buckets = QueueSearchHelper.extractDateBuckets(queue)

        assertEquals(listOf("2026-12-07", "2026-12-06", "2026-12-05"), buckets.map { it.dateLabel })
        assertEquals(listOf(0, 1, 3), buckets.map { it.firstIndex })
        assertEquals(listOf(2, 2, 1), buckets.map { it.count })
    }

    @Test
    fun `date buckets remember the first index even when the day repeats later`() {
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 1, 9)),
            entry("b.jpg", taken = at(2026, 1, 8)),
            entry("c.jpg", taken = at(2026, 1, 9)),
            entry("d.jpg", taken = at(2026, 1, 9))
        )

        val buckets = QueueSearchHelper.extractDateBuckets(queue)

        assertEquals(2, buckets.size)
        assertEquals("2026-01-09", buckets[0].dateLabel)
        assertEquals(0, buckets[0].firstIndex)
        assertEquals(3, buckets[0].count)
        assertEquals(1, buckets[1].firstIndex)
    }

    @Test
    fun `date buckets use the modification time when the capture time is missing`() {
        val queue = listOf(
            FakeEntry("/p/TestAlbum/x.jpg", "x.jpg", "TestAlbum", 0L, at(2026, 5, 4)),
            FakeEntry("/p/TestAlbum/y.jpg", "y.jpg", "TestAlbum", 0L, at(2026, 5, 4))
        )

        val buckets = QueueSearchHelper.extractDateBuckets(queue)

        assertEquals(1, buckets.size)
        assertEquals("2026-05-04", buckets[0].dateLabel)
        assertEquals(2, buckets[0].count)
    }

    @Test
    fun `date buckets ignore entries without any timestamp`() {
        val queue = listOf(
            FakeEntry("/p/TestAlbum/x.jpg", "x.jpg", "TestAlbum", 0L, 0L),
            entry("y.jpg", taken = at(2026, 2, 2))
        )

        val buckets = QueueSearchHelper.extractDateBuckets(queue)

        assertEquals(1, buckets.size)
        assertEquals("2026-02-02", buckets[0].dateLabel)
        assertEquals(1, buckets[0].firstIndex)
    }

    @Test
    fun `empty queue produces no date buckets and no matches`() {
        assertTrue(QueueSearchHelper.extractDateBuckets(emptyList<FakeEntry>()).isEmpty())
        assertTrue(QueueSearchHelper.filterQueue(emptyList<FakeEntry>(), query = "a").isEmpty())
    }

    // ----- File name search -----

    @Test
    fun `file name search is case insensitive`() {
        val queue = listOf(
            entry("IMG_001.JPG"),
            entry("img_002.jpg"),
            entry("holiday.png")
        )

        assertEquals(listOf("IMG_001.JPG", "img_002.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "img_00")))
        assertEquals(listOf("IMG_001.JPG", "img_002.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "IMG_00")))
        assertEquals(listOf("holiday.png"), labels(QueueSearchHelper.filterQueue(queue, query = "HOLIDAY")))
    }

    @Test
    fun `file name search keeps the original queue index`() {
        val queue = listOf(
            entry("a.jpg"),
            entry("b.jpg"),
            entry("target.jpg"),
            entry("c.jpg")
        )

        val matches = QueueSearchHelper.filterQueue(queue, query = "target")

        assertEquals(listOf(2), indices(matches))
        assertEquals("target.jpg", matches.single().item.queueFileName)
    }

    @Test
    fun `blank query keeps the whole queue in order`() {
        val queue = (1..3).map { entry("p$it.jpg") }

        assertEquals(listOf(0, 1, 2), indices(QueueSearchHelper.filterQueue(queue, query = "")))
        assertEquals(listOf(0, 1, 2), indices(QueueSearchHelper.filterQueue(queue, query = "   ")))
        assertEquals(listOf(0, 1, 2), indices(QueueSearchHelper.filterQueue(queue)))
    }

    // ----- Album search -----

    @Test
    fun `album search matches the parent directory name`() {
        val queue = listOf(
            entry("a.jpg", album = "TestAlbumA"),
            entry("b.jpg", album = "TestAlbumB"),
            entry("c.jpg", album = "Camera")
        )

        assertEquals(listOf("a.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "albumA")))
        assertEquals(listOf("a.jpg", "b.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "TESTALBUM")))
    }

    // ----- Date search -----

    @Test
    fun `date search matches the dashed and the compact spelling`() {
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 12, 7)),
            entry("b.jpg", taken = at(2026, 11, 7)),
            entry("c.jpg", taken = at(2025, 12, 7))
        )

        assertEquals(listOf("a.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "2026-12-07")))
        assertEquals(listOf("a.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "20261207")))
        assertEquals(listOf("a.jpg", "c.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "12-07")))
    }

    @Test
    fun `month prefix search narrows a queue down to one month`() {
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 12, 7)),
            entry("b.jpg", taken = at(2026, 12, 1)),
            entry("c.jpg", taken = at(2026, 11, 30))
        )

        assertEquals(listOf("a.jpg", "b.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "2026-12")))
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), labels(QueueSearchHelper.filterQueue(queue, query = "2026")))
    }

    @Test
    fun `selected date keeps only that day`() {
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 12, 7)),
            entry("b.jpg", taken = at(2026, 12, 6)),
            entry("c.jpg", taken = at(2026, 12, 7))
        )

        val matches = QueueSearchHelper.filterQueue(queue, query = "", selectedDate = "2026-12-07")

        assertEquals(listOf("a.jpg", "c.jpg"), labels(matches))
        assertEquals(listOf(0, 2), indices(matches))
    }

    @Test
    fun `selected date combines with the text query`() {
        val queue = listOf(
            entry("sunset_a.jpg", taken = at(2026, 12, 7)),
            entry("sunset_b.jpg", taken = at(2026, 12, 6)),
            entry("beach.jpg", taken = at(2026, 12, 7))
        )

        val matches = QueueSearchHelper.filterQueue(queue, query = "sunset", selectedDate = "2026-12-07")

        assertEquals(listOf("sunset_a.jpg"), labels(matches))
    }

    @Test
    fun `blank selected date behaves like no date filter`() {
        val queue = listOf(entry("a.jpg"), entry("b.jpg", taken = at(2026, 12, 6)))

        assertEquals(2, QueueSearchHelper.filterQueue(queue, selectedDate = "").size)
        assertEquals(2, QueueSearchHelper.filterQueue(queue, selectedDate = "  ").size)
        assertEquals(2, QueueSearchHelper.filterQueue(queue, selectedDate = null).size)
    }

    // ----- External-new filter -----

    @Test
    fun `only external new keeps the flagged photos and their original indices`() {
        val queue = (1..4).map { entry("p$it.jpg") }
        val flagged = setOf(queue[0].queuePath, queue[3].queuePath)

        val matches = QueueSearchHelper.filterQueue(queue, onlyExternalNew = true, newExternalPaths = flagged)

        assertEquals(listOf(0, 3), indices(matches))
        assertEquals(listOf("p1.jpg", "p4.jpg"), labels(matches))
    }

    @Test
    fun `only external new with nothing flagged returns an empty list`() {
        val queue = (1..2).map { entry("p$it.jpg") }

        assertTrue(QueueSearchHelper.filterQueue(queue, onlyExternalNew = true).isEmpty())
    }

    @Test
    fun `external new filter combines with the query`() {
        val queue = listOf(entry("a.jpg"), entry("b.jpg"), entry("a.jpg", album = "Other"))
        val flagged = setOf(queue[0].queuePath, queue[1].queuePath)

        val matches = QueueSearchHelper.filterQueue(
            queue,
            query = "a.jpg",
            onlyExternalNew = true,
            newExternalPaths = flagged
        )

        assertEquals(listOf(0), indices(matches))
    }

    // ----- Page input clamping -----

    @Test
    fun `clamping converts a 1-based page into a 0-based index`() {
        assertEquals(0, QueueSearchHelper.clampTargetIndex(1, 10))
        assertEquals(4, QueueSearchHelper.clampTargetIndex(5, 10))
        assertEquals(9, QueueSearchHelper.clampTargetIndex(10, 10))
    }

    @Test
    fun `clamping pulls out of range input back inside the queue`() {
        assertEquals(0, QueueSearchHelper.clampTargetIndex(0, 10))
        assertEquals(0, QueueSearchHelper.clampTargetIndex(-7, 10))
        assertEquals(9, QueueSearchHelper.clampTargetIndex(11, 10))
        assertEquals(9, QueueSearchHelper.clampTargetIndex(9999, 10))
    }

    @Test
    fun `clamping an empty queue stays at zero`() {
        assertEquals(0, QueueSearchHelper.clampTargetIndex(5, 0))
        assertEquals(0, QueueSearchHelper.clampTargetIndex(1, -3))
    }

    @Test
    fun `clamping a single photo queue always lands on zero`() {
        assertEquals(0, QueueSearchHelper.clampTargetIndex(1, 1))
        assertEquals(0, QueueSearchHelper.clampTargetIndex(42, 1))
    }

    // ----- Path lookup and progress -----

    @Test
    fun `index of path finds the queue position`() {
        val queue = listOf(entry("a.jpg"), entry("b.jpg", album = "Other"))

        assertEquals(1, QueueSearchHelper.indexOfPath(queue, queue[1].queuePath))
        assertEquals(-1, QueueSearchHelper.indexOfPath(queue, "/nope/missing.jpg"))
        assertEquals(-1, QueueSearchHelper.indexOfPath(queue, ""))
        assertEquals(-1, QueueSearchHelper.indexOfPath(emptyList<FakeEntry>(), "x"))
    }

    @Test
    fun `progress fraction is safe for the first and the last photo`() {
        assertEquals(0.1f, QueueSearchHelper.progressFraction(1, 10), 0.0001f)
        assertEquals(1f, QueueSearchHelper.progressFraction(10, 10), 0.0001f)
        assertEquals(0f, QueueSearchHelper.progressFraction(1, 0), 0.0001f)
        assertEquals(1f, QueueSearchHelper.progressFraction(99, 10), 0.0001f)
    }

    @Test
    fun `date labels of consecutive days stay distinct`() {
        val today = LocalDate.of(2026, 12, 7)
        val queue = listOf(
            entry("a.jpg", taken = at(2026, 12, 7)),
            entry("b.jpg", taken = at(2026, 12, 6)),
            entry("c.jpg", taken = at(2026, 12, 5))
        )

        val labels = QueueSearchHelper.extractDateBuckets(queue).map { it.dateLabel }

        assertEquals(listOf(today.toString(), today.minusDays(1).toString(), today.minusDays(2).toString()), labels)
    }

    // ----- Date range filter -----

    private fun dateQueue(): List<FakeEntry> = listOf(
        entry("sep30.jpg", taken = at(2026, 9, 30)),
        entry("oct01.jpg", taken = at(2026, 10, 1)),
        entry("oct07.jpg", taken = at(2026, 10, 7)),
        entry("oct15.jpg", taken = at(2026, 10, 15)),
        entry("oct16.jpg", taken = at(2026, 10, 16)),
        entry("dec18.jpg", taken = at(2026, 12, 18)),
        FakeEntry("/p/Camera/no_date.jpg", "no_date.jpg", "Camera", 0L, 0L)
    )

    @Test
    fun `closed date range keeps both boundaries and everything between`() {
        val queue = dateQueue()
        val range = QueueDateRange("2026-10-01", "2026-10-15")

        val matches = QueueSearchHelper.filterQueue(queue, dateRange = range)

        assertEquals(listOf("oct01.jpg", "oct07.jpg", "oct15.jpg"), labels(matches))
        assertEquals(listOf(1, 2, 3), indices(matches))
    }

    @Test
    fun `single day range keeps only that day`() {
        val queue = dateQueue()

        val matches = QueueSearchHelper.filterQueue(queue, dateRange = QueueDateRange.singleDay("2026-10-07"))

        assertEquals(listOf("oct07.jpg"), labels(matches))
        assertEquals(listOf(2), indices(matches))
    }

    @Test
    fun `open ended ranges constrain only the side that is set`() {
        val queue = dateQueue()

        val fromOct15 = QueueSearchHelper.filterQueue(queue, dateRange = QueueDateRange("2026-10-15", null))
        assertEquals(listOf("oct15.jpg", "oct16.jpg", "dec18.jpg"), labels(fromOct15))

        val untilOct01 = QueueSearchHelper.filterQueue(queue, dateRange = QueueDateRange(null, "2026-10-01"))
        assertEquals(listOf("sep30.jpg", "oct01.jpg"), labels(untilOct01))
    }

    @Test
    fun `photos without a usable timestamp never match an active date range`() {
        val queue = dateQueue()
        val fullYear = QueueDateRange("2026-01-01", "2026-12-31")

        val matches = QueueSearchHelper.filterQueue(queue, dateRange = fullYear)

        assertTrue(matches.none { it.item.queueFileName == "no_date.jpg" })
        assertEquals(6, matches.size)
    }

    @Test
    fun `date range combines with the text query`() {
        val queue = listOf(
            entry("sunset_oct.jpg", taken = at(2026, 10, 7)),
            entry("sunset_dec.jpg", taken = at(2026, 12, 7)),
            entry("beach_oct.jpg", taken = at(2026, 10, 8))
        )

        val matches = QueueSearchHelper.filterQueue(
            queue,
            query = "sunset",
            dateRange = QueueDateRange("2026-10-01", "2026-10-31")
        )

        assertEquals(listOf("sunset_oct.jpg"), labels(matches))
        assertEquals(listOf(0), indices(matches))
    }

    @Test
    fun `explicit date range wins over the legacy selected date`() {
        val queue = dateQueue()

        val matches = QueueSearchHelper.filterQueue(
            queue,
            selectedDate = "2026-10-07",
            dateRange = QueueDateRange("2026-10-01", "2026-10-15")
        )

        assertEquals(listOf("oct01.jpg", "oct07.jpg", "oct15.jpg"), labels(matches))
    }

    @Test
    fun `legacy selected date keeps working on its own`() {
        val queue = dateQueue()

        val matches = QueueSearchHelper.filterQueue(queue, selectedDate = "2026-10-07")

        assertEquals(listOf("oct07.jpg"), labels(matches))
    }

    @Test
    fun `malformed legacy selected date degrades to no date filter`() {
        // QueueDateRange.singleDay() refuses anything that is not a real yyyy-MM-dd day, so the
        // legacy field is simply ignored instead of hiding the whole queue behind a broken filter.
        val queue = dateQueue()

        val matches = QueueSearchHelper.filterQueue(queue, selectedDate = "not-a-date")

        assertEquals(queue.size, matches.size)
    }

    // ----- Status filter -----

    private fun statusQueue(): List<FakeEntry> = (1..7).map { entry("p$it.jpg", taken = at(2026, 12, 7)) }

    private fun statusMap(queue: List<FakeEntry>): Map<String, QueueItemStatus> = mapOf(
        queue[0].queuePath to QueueItemStatus.Unprocessed,
        queue[1].queuePath to QueueItemStatus.PendingKeep,
        queue[2].queuePath to QueueItemStatus.AppliedKeep,
        queue[3].queuePath to QueueItemStatus.PendingDelete,
        queue[4].queuePath to QueueItemStatus.AppliedMove("Camera"),
        queue[5].queuePath to QueueItemStatus.Skipped
        // queue[6] deliberately missing -> unprocessed
    )

    @Test
    fun `single status filter keeps only that bucket`() {
        val queue = statusQueue()
        val status = statusMap(queue)

        val kept = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.KEPT),
            statusByPath = status
        )
        assertEquals(listOf(1, 2), indices(kept))

        val delete = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.DELETE),
            statusByPath = status
        )
        assertEquals(listOf(3), indices(delete))

        val move = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.MOVE),
            statusByPath = status
        )
        assertEquals(listOf(4), indices(move))

        val skipped = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.SKIPPED),
            statusByPath = status
        )
        assertEquals(listOf(5), indices(skipped))

        val unprocessed = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED),
            statusByPath = status
        )
        assertEquals(listOf(0, 6), indices(unprocessed))
    }

    @Test
    fun `multiple status filters combine with OR inside the set`() {
        val queue = statusQueue()
        val status = statusMap(queue)

        val matches = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.KEPT, QueueStatusFilter.DELETE),
            statusByPath = status
        )

        assertEquals(listOf(1, 2, 3), indices(matches))
    }

    @Test
    fun `status filter keeps the original queue index`() {
        val queue = statusQueue()
        val status = statusMap(queue)

        val matches = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.MOVE),
            statusByPath = status
        )

        assertEquals(4, matches.single().index)
        assertEquals("p5.jpg", matches.single().item.queueFileName)
    }

    @Test
    fun `missing status map treats every photo as unprocessed`() {
        val queue = statusQueue()

        val matches = QueueSearchHelper.filterQueue(
            queue,
            statusFilters = setOf(QueueStatusFilter.UNPROCESSED)
        )

        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), indices(matches))
    }

    // ----- filterQueueWithCounts -----

    @Test
    fun `with counts reports every status bucket even when zero`() {
        val queue = listOf(entry("a.jpg"), entry("b.jpg"))
        val result = QueueSearchHelper.filterQueueWithCounts(
            queue,
            statusByPath = mapOf(queue[0].queuePath to QueueItemStatus.PendingKeep)
        )

        assertEquals(QueueStatusFilter.entries.toSet(), result.statusCounts.keys)
        assertEquals(1, result.statusCounts[QueueStatusFilter.KEPT])
        assertEquals(1, result.statusCounts[QueueStatusFilter.UNPROCESSED])
        assertEquals(0, result.statusCounts[QueueStatusFilter.DELETE])
        assertEquals(0, result.statusCounts[QueueStatusFilter.MOVE])
        assertEquals(0, result.statusCounts[QueueStatusFilter.SKIPPED])
        assertEquals(2, result.totalBeforeStatusFilter)
    }

    @Test
    fun `facet counts are computed before the status filter narrows the list`() {
        val queue = statusQueue()
        val status = statusMap(queue)

        val result = QueueSearchHelper.filterQueueWithCounts(
            queue,
            statusFilters = setOf(QueueStatusFilter.KEPT),
            statusByPath = status
        )

        // Matches narrowed to the two kept photos...
        assertEquals(listOf(1, 2), result.matches.map { it.index })
        // ...but every facet still reports the full candidate set.
        assertEquals(2, result.statusCounts[QueueStatusFilter.UNPROCESSED])
        assertEquals(2, result.statusCounts[QueueStatusFilter.KEPT])
        assertEquals(1, result.statusCounts[QueueStatusFilter.DELETE])
        assertEquals(1, result.statusCounts[QueueStatusFilter.MOVE])
        assertEquals(1, result.statusCounts[QueueStatusFilter.SKIPPED])
        assertEquals(7, result.totalBeforeStatusFilter)
    }

    @Test
    fun `facet counts follow the query and date range candidate set`() {
        val queue = listOf(
            entry("oct_a.jpg", taken = at(2026, 10, 1)),
            entry("oct_b.jpg", taken = at(2026, 10, 2)),
            entry("dec_a.jpg", taken = at(2026, 12, 1)),
            entry("dec_b.jpg", taken = at(2026, 12, 2))
        )
        val status = mapOf(
            queue[0].queuePath to QueueItemStatus.PendingDelete,
            queue[1].queuePath to QueueItemStatus.PendingDelete,
            queue[2].queuePath to QueueItemStatus.PendingKeep,
            queue[3].queuePath to QueueItemStatus.Skipped
        )

        val result = QueueSearchHelper.filterQueueWithCounts(
            queue,
            query = "a.jpg",
            dateRange = QueueDateRange("2026-10-01", "2026-10-31"),
            statusByPath = status
        )

        // Only oct_a.jpg survives query + date; its delete facet is 1 and the rest are 0.
        assertEquals(listOf(0), result.matches.map { it.index })
        assertEquals(1, result.totalBeforeStatusFilter)
        assertEquals(1, result.statusCounts[QueueStatusFilter.DELETE])
        assertEquals(0, result.statusCounts[QueueStatusFilter.KEPT])
        assertEquals(0, result.statusCounts[QueueStatusFilter.UNPROCESSED])
        assertEquals(0, result.statusCounts[QueueStatusFilter.SKIPPED])
    }

    @Test
    fun `query date range status multi-select and only-new combine with AND`() {
        val queue = listOf(
            entry("beach_oct1.jpg", album = "Trip", taken = at(2026, 10, 1)),
            entry("beach_oct2.jpg", album = "Trip", taken = at(2026, 10, 2)),
            entry("beach_dec.jpg", album = "Trip", taken = at(2026, 12, 1)),
            entry("beach_oct3_notnew.jpg", album = "Trip", taken = at(2026, 10, 3)),
            entry("mountain_oct.jpg", album = "Trip", taken = at(2026, 10, 2))
        )
        val flagged = setOf(
            queue[0].queuePath,
            queue[1].queuePath,
            queue[2].queuePath,
            queue[4].queuePath
        )
        val status = mapOf(
            queue[0].queuePath to QueueItemStatus.PendingDelete,
            queue[1].queuePath to QueueItemStatus.PendingKeep,
            queue[2].queuePath to QueueItemStatus.PendingDelete,
            queue[3].queuePath to QueueItemStatus.PendingDelete,
            queue[4].queuePath to QueueItemStatus.AppliedMove("Other")
        )

        val result = QueueSearchHelper.filterQueueWithCounts(
            queue = queue,
            query = "beach",
            dateRange = QueueDateRange("2026-10-01", "2026-10-31"),
            onlyExternalNew = true,
            newExternalPaths = flagged,
            statusFilters = setOf(QueueStatusFilter.DELETE),
            statusByPath = status
        )

        // beach + Oct + NEW leaves indices 0 and 1; the DELETE status narrows to index 0 only.
        assertEquals(listOf(0), result.matches.map { it.index })
        assertEquals(2, result.totalBeforeStatusFilter)
        assertEquals(1, result.statusCounts[QueueStatusFilter.DELETE])
        assertEquals(1, result.statusCounts[QueueStatusFilter.KEPT])
        assertEquals(0, result.statusCounts[QueueStatusFilter.MOVE])
    }

    @Test
    fun `empty queue with counts still returns all five buckets at zero`() {
        val result = QueueSearchHelper.filterQueueWithCounts(emptyList<FakeEntry>())

        assertTrue(result.matches.isEmpty())
        assertEquals(QueueStatusFilter.entries.size, result.statusCounts.size)
        assertTrue(result.statusCounts.values.all { it == 0 })
        assertEquals(0, result.totalBeforeStatusFilter)
    }

    @Test
    fun `filterQueue delegates to filterQueueWithCounts for identical matches`() {
        val queue = statusQueue()
        val status = statusMap(queue)
        val range = QueueDateRange("2026-12-01", "2026-12-31")
        val filters = setOf(QueueStatusFilter.KEPT, QueueStatusFilter.SKIPPED)

        val legacy = QueueSearchHelper.filterQueue(
            queue = queue,
            query = "p",
            selectedDate = "2026-12-07",
            dateRange = range,
            statusFilters = filters,
            statusByPath = status
        )
        val counted = QueueSearchHelper.filterQueueWithCounts(
            queue = queue,
            query = "p",
            selectedDate = "2026-12-07",
            dateRange = range,
            statusFilters = filters,
            statusByPath = status
        ).matches

        assertEquals(counted, legacy)
    }

    // ----- countMatchesInDateRange -----

    @Test
    fun `count in date range sums buckets inside the range`() {
        val buckets = listOf(
            QueueDateBucket("2026-10-01", 0, 4),
            QueueDateBucket("2026-10-07", 4, 11),
            QueueDateBucket("2026-10-15", 15, 2),
            QueueDateBucket("2026-10-16", 17, 5)
        )

        assertEquals(17, QueueSearchHelper.countMatchesInDateRange(buckets, QueueDateRange("2026-10-01", "2026-10-15")))
        assertEquals(4, QueueSearchHelper.countMatchesInDateRange(buckets, QueueDateRange.singleDay("2026-10-01")))
        assertEquals(7, QueueSearchHelper.countMatchesInDateRange(buckets, QueueDateRange("2026-10-15", null)))
        assertEquals(0, QueueSearchHelper.countMatchesInDateRange(buckets, QueueDateRange("2026-11-01", "2026-11-30")))
    }

    @Test
    fun `count in date range counts everything for a null range`() {
        val buckets = listOf(
            QueueDateBucket("2026-10-01", 0, 4),
            QueueDateBucket("2026-10-07", 4, 11)
        )

        assertEquals(15, QueueSearchHelper.countMatchesInDateRange(buckets, null))
        assertEquals(0, QueueSearchHelper.countMatchesInDateRange(emptyList(), null))
    }

    @Test
    fun `count in date range ignores buckets with malformed labels`() {
        val buckets = listOf(
            QueueDateBucket("2026-10-01", 0, 4),
            QueueDateBucket("", 4, 99),
            QueueDateBucket("garbage", 103, 7)
        )

        assertEquals(4, QueueSearchHelper.countMatchesInDateRange(buckets, QueueDateRange("2026-10-01", "2026-10-01")))
        assertEquals(110, QueueSearchHelper.countMatchesInDateRange(buckets, null))
    }
}
