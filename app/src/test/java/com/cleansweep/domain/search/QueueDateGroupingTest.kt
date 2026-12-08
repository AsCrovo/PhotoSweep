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

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the two-level date filter that replaced the "one chip per day" strip.
 *
 * The order of the input buckets is the order of the queue, so every assertion here also pins down
 * that the picker shows years and months in the same newest-first order as the photos -
 * re-sorting the tree would silently send the user to the wrong end of the album.
 */
class QueueDateGroupingTest {

    private fun bucket(date: String, firstIndex: Int, count: Int) =
        QueueDateBucket(dateLabel = date, firstIndex = firstIndex, count = count)

    @Test
    fun `empty bucket list produces no groups`() {
        assertTrue(QueueDateGrouping.group(emptyList()).isEmpty())
    }

    @Test
    fun `bucket without count is ignored`() {
        val groups = QueueDateGrouping.group(listOf(bucket("2026-12-07", 0, 0)))
        assertTrue(groups.isEmpty())
    }

    @Test
    fun `days of one month are grouped and counted`() {
        val groups = QueueDateGrouping.group(
            listOf(
                bucket("2026-12-07", 0, 24),
                bucket("2026-12-06", 24, 10),
                bucket("2026-12-05", 34, 3)
            )
        )

        assertEquals(1, groups.size)
        val year = groups.single()
        assertEquals(2026, year.year)
        assertEquals(37, year.count)
        assertEquals(1, year.months.size)
        val month = year.months.single()
        assertEquals(12, month.month)
        assertEquals(37, month.count)
        assertEquals(
            listOf("2026-12-07", "2026-12-06", "2026-12-05"),
            month.days.map { it.dateLabel }
        )
    }

    @Test
    fun `months and years keep queue order`() {
        val groups = QueueDateGrouping.group(
            listOf(
                bucket("2026-12-07", 0, 2),
                bucket("2026-11-30", 2, 5),
                bucket("2025-12-01", 7, 1)
            )
        )

        assertEquals(listOf(2026, 2025), groups.map { it.year })
        assertEquals(listOf(12, 11), groups.first().months.map { it.month })
        // 2 + 5 buckets in 2026, and the single 1-photo day in 2025.
        assertEquals(listOf(7, 1), groups.map { it.count })
    }

    @Test
    fun `interleaved months are folded into one section`() {
        // A queue sorted by name rather than date hits the same day twice, non-adjacently. The
        // picker must not grow a second "December" header for it.
        val groups = QueueDateGrouping.group(
            listOf(
                bucket("2026-12-07", 0, 1),
                bucket("2026-11-30", 1, 1),
                bucket("2026-12-06", 2, 1)
            )
        )

        val months = groups.single().months
        assertEquals(listOf(12, 11), months.map { it.month })
        assertEquals(2, months.first().days.size)
        assertEquals(2, months.first().count)
    }

    @Test
    fun `unparseable labels never create a group`() {
        val groups = QueueDateGrouping.group(
            listOf(
                bucket("", 0, 5),
                bucket("not-a-date", 5, 2),
                bucket("2026-13-01", 7, 1),
                bucket("2026-12-07", 8, 1)
            )
        )

        assertEquals(1, groups.size)
        assertEquals(2026, groups.single().year)
        assertEquals(1, groups.single().count)
    }

    @Test
    fun `parseDay rejects wrong shapes`() {
        assertNull(QueueDateGrouping.parseDay(""))
        assertNull(QueueDateGrouping.parseDay("2026-12-7"))
        assertNull(QueueDateGrouping.parseDay("2026/12/07"))
        assertEquals(
            java.time.LocalDate.of(2026, 12, 7),
            QueueDateGrouping.parseDay(" 2026-12-07 ")
        )
    }

    @Test
    fun `pill label falls back to the unselected text`() {
        assertEquals(
            "Filter by date",
            QueueDateGrouping.pillLabel(selectedDate = null, selectedCount = 0, unselectedText = "Filter by date")
        )
        assertEquals(
            "Filter by date",
            QueueDateGrouping.pillLabel(selectedDate = "   ", selectedCount = 0, unselectedText = "Filter by date")
        )
    }

    @Test
    fun `pill label shows the day and its count once selected`() {
        assertEquals(
            "2026-12-07 (24)",
            QueueDateGrouping.pillLabel(
                selectedDate = "2026-12-07",
                selectedCount = 24,
                unselectedText = "Filter by date"
            )
        )
    }

    @Test
    fun `day row label drops the year already shown in the tab`() {
        assertEquals("12-07", QueueDateGrouping.dayRowLabel(bucket("2026-12-07", 0, 3)))
    }

    @Test
    fun `day row label survives a malformed bucket`() {
        assertEquals("abc", QueueDateGrouping.dayRowLabel(bucket("abc", 0, 1)))
    }

    @Test
    fun `selection opens on the year and month of the selected day`() {
        val groups = QueueDateGrouping.group(
            listOf(
                bucket("2026-12-07", 0, 2),
                bucket("2025-06-01", 2, 4),
                bucket("2025-05-20", 6, 1)
            )
        )

        assertEquals(0, QueueDateGrouping.yearIndexOfSelection(groups, "2026-12-07"))
        assertEquals(1, QueueDateGrouping.yearIndexOfSelection(groups, "2025-05-20"))
        assertEquals(1, QueueDateGrouping.monthIndexOfSelection(groups[1], "2025-05-20"))
        assertEquals(0, QueueDateGrouping.monthIndexOfSelection(groups[1], "2024-01-01"))
    }

    @Test
    fun `selection helpers fall back to the first entry`() {
        val groups = QueueDateGrouping.group(listOf(bucket("2026-12-07", 0, 2)))

        assertEquals(0, QueueDateGrouping.yearIndexOfSelection(groups, null))
        assertEquals(0, QueueDateGrouping.yearIndexOfSelection(groups, "1999-01-01"))
        assertEquals(0, QueueDateGrouping.monthIndexOfSelection(null, "2026-12-07"))
    }

    @Test
    fun `month key and names follow the requested locale`() {
        val month = QueueDateGrouping.group(listOf(bucket("2026-12-07", 0, 1)))
            .single()
            .months
            .single()

        assertEquals("2026-12", month.key)
        assertEquals("December", month.monthName(Locale.US))
        assertEquals("Dec", month.shortMonthName(Locale.US))
        assertTrue(month.monthName(Locale.SIMPLIFIED_CHINESE).isNotEmpty())
    }

    @Test
    fun `year has days until every month is empty`() {
        val year = QueueYearGroup(
            year = 2026,
            months = listOf(
                QueueMonthGroup(year = 2026, month = 12, days = emptyList(), count = 0)
            ),
            count = 0
        )

        assertFalse(QueueDateGrouping.hasDays(year))
        // A year with no months at all has nothing to show either, so the picker can hide it.
        assertFalse(QueueDateGrouping.hasDays(year.copy(months = emptyList())))
        assertTrue(
            QueueDateGrouping.hasDays(
                year.copy(
                    months = listOf(
                        QueueMonthGroup(year = 2026, month = 12, days = emptyList(), count = 0),
                        QueueMonthGroup(
                            year = 2026,
                            month = 11,
                            days = listOf(bucket("2026-11-30", 0, 1)),
                            count = 1
                        )
                    )
                )
            )
        )
    }
}
