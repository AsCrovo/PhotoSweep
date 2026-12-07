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
}
