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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Covers the date range model behind the jump sheet's date filter: validation, swapping,
 * half-open ranges, month boundaries (leap year included), presets, the UTC round trip Material 3
 * uses and the compact label the chip shows.
 */
class QueueDateRangeTest {

    private fun utcMillis(date: LocalDate): Long =
        date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    // ----- Factory validation and swapping -----

    @Test
    fun `of returns null when both bounds are missing or invalid`() {
        assertNull(QueueDateRange.of(null, null))
        assertNull(QueueDateRange.of("", ""))
        assertNull(QueueDateRange.of("  ", "  "))
        assertNull(QueueDateRange.of("2026-13-01", "not-a-date"))
        assertNull(QueueDateRange.of("2026-02-30", "2026-00-10"))
    }

    @Test
    fun `of rejects malformed strings and keeps only the valid side`() {
        assertEquals(
            QueueDateRange("2026-10-01", null),
            QueueDateRange.of("2026-10-01", "bogus")
        )
        assertEquals(
            QueueDateRange(null, "2026-10-15"),
            QueueDateRange.of("bogus", "2026-10-15")
        )
    }

    @Test
    fun `of swaps reversed bounds so start never exceeds end`() {
        assertEquals(
            QueueDateRange("2026-10-01", "2026-10-15"),
            QueueDateRange.of("2026-10-15", "2026-10-01")
        )
        assertEquals(
            QueueDateRange("2025-12-20", "2026-01-05"),
            QueueDateRange.of("2026-01-05", "2025-12-20")
        )
    }

    @Test
    fun `of keeps half-open ranges when only one side is valid`() {
        assertEquals(QueueDateRange("2026-10-01", null), QueueDateRange.of("2026-10-01", null))
        assertEquals(QueueDateRange(null, "2026-12-18"), QueueDateRange.of(null, "2026-12-18"))
        assertEquals(QueueDateRange("2026-10-01", null), QueueDateRange.of("2026-10-01", "nope"))
        assertEquals(QueueDateRange(null, "2026-12-18"), QueueDateRange.of("nope", "2026-12-18"))
    }

    @Test
    fun `of canonicalises the label formatting`() {
        assertEquals(
            QueueDateRange("2026-12-07", "2026-12-07"),
            QueueDateRange.of(" 2026-12-07 ", "2026-12-07")
        )
    }

    // ----- Single day and whole month -----

    @Test
    fun `single day builds a closed one-day range and rejects invalid labels`() {
        assertEquals(QueueDateRange("2026-12-07", "2026-12-07"), QueueDateRange.singleDay("2026-12-07"))
        assertTrue(QueueDateRange.singleDay("2026-12-07")!!.isSingleDay)
        assertNull(QueueDateRange.singleDay(null))
        assertNull(QueueDateRange.singleDay(""))
        assertNull(QueueDateRange.singleDay("2026-12"))
    }

    @Test
    fun `whole month handles leap years, common years and uneven month lengths`() {
        assertEquals(QueueDateRange("2024-02-01", "2024-02-29"), QueueDateRange.wholeMonth(2024, 2))
        assertEquals(QueueDateRange("2026-02-01", "2026-02-28"), QueueDateRange.wholeMonth(2026, 2))
        assertEquals(QueueDateRange("2026-04-01", "2026-04-30"), QueueDateRange.wholeMonth(2026, 4))
        assertEquals(QueueDateRange("2026-01-01", "2026-01-31"), QueueDateRange.wholeMonth(2026, 1))
        assertEquals(QueueDateRange("2026-12-01", "2026-12-31"), QueueDateRange.wholeMonth(2026, 12))
        // 1900 is not a leap year under the Gregorian rule, 2000 is.
        assertEquals(QueueDateRange("1900-02-01", "1900-02-28"), QueueDateRange.wholeMonth(1900, 2))
        assertEquals(QueueDateRange("2000-02-01", "2000-02-29"), QueueDateRange.wholeMonth(2000, 2))
    }

    // ----- Presets -----

    @Test
    fun `today preset covers only today`() {
        val today = LocalDate.of(2026, 12, 18)
        assertEquals(
            QueueDateRange("2026-12-18", "2026-12-18"),
            QueueDateRange.preset(QueueDatePreset.TODAY, today)
        )
    }

    @Test
    fun `last 7 days preset spans today and the six days before it`() {
        val today = LocalDate.of(2026, 12, 18)
        assertEquals(
            QueueDateRange("2026-12-12", "2026-12-18"),
            QueueDateRange.preset(QueueDatePreset.LAST_7_DAYS, today)
        )
    }

    @Test
    fun `last 30 days preset spans today and the 29 days before it`() {
        val today = LocalDate.of(2026, 12, 18)
        assertEquals(
            QueueDateRange("2026-11-19", "2026-12-18"),
            QueueDateRange.preset(QueueDatePreset.LAST_30_DAYS, today)
        )
    }

    @Test
    fun `this month preset runs from the first of the month to today`() {
        val today = LocalDate.of(2026, 12, 18)
        assertEquals(
            QueueDateRange("2026-12-01", "2026-12-18"),
            QueueDateRange.preset(QueueDatePreset.THIS_MONTH, today)
        )
    }

    @Test
    fun `this year preset runs from january first to today`() {
        val today = LocalDate.of(2026, 12, 18)
        assertEquals(
            QueueDateRange("2026-01-01", "2026-12-18"),
            QueueDateRange.preset(QueueDatePreset.THIS_YEAR, today)
        )
    }

    @Test
    fun `presets cross year boundaries cleanly`() {
        val today = LocalDate.of(2026, 1, 3)
        assertEquals(
            QueueDateRange("2025-12-28", "2026-01-03"),
            QueueDateRange.preset(QueueDatePreset.LAST_7_DAYS, today)
        )
        assertEquals(
            QueueDateRange("2025-12-05", "2026-01-03"),
            QueueDateRange.preset(QueueDatePreset.LAST_30_DAYS, today)
        )
        assertEquals(
            QueueDateRange("2026-01-01", "2026-01-03"),
            QueueDateRange.preset(QueueDatePreset.THIS_YEAR, today)
        )
    }

    // ----- UTC millis round trip -----

    @Test
    fun `utc millis conversion round-trips every day without drift`() {
        val range = QueueDateRange("2026-12-07", "2026-12-18")
        val startMillis = range.startUtcMillis()
        val endMillis = range.endUtcMillis()

        assertEquals(utcMillis(LocalDate.of(2026, 12, 7)), startMillis)
        assertEquals(utcMillis(LocalDate.of(2026, 12, 18)), endMillis)
        assertEquals(range, QueueDateRange.fromUtcMillis(startMillis, endMillis))
    }

    @Test
    fun `utc millis conversion is independent of the default time zone`() {
        val original = java.util.TimeZone.getDefault()
        try {
            for (zoneId in listOf("America/Los_Angeles", "Asia/Shanghai", "Pacific/Kiritimati", "UTC")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zoneId))
                val range = QueueDateRange("2026-10-01", "2026-10-15")
                val roundTripped = QueueDateRange.fromUtcMillis(range.startUtcMillis(), range.endUtcMillis())
                assertEquals("round trip drifted in $zoneId", range, roundTripped)
            }
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun `utc millis helpers return null for open ends and handle single day`() {
        assertNull(QueueDateRange(null, "2026-12-18").startUtcMillis())
        assertNull(QueueDateRange("2026-10-01", null).endUtcMillis())

        val single = QueueDateRange.singleDay("2026-12-07")!!
        assertEquals(single.startUtcMillis(), single.endUtcMillis())
        assertEquals(single, QueueDateRange.fromUtcMillis(single.startUtcMillis(), single.endUtcMillis()))
    }

    @Test
    fun `from utc millis handles open and empty inputs`() {
        val start = utcMillis(LocalDate.of(2026, 10, 1))
        val end = utcMillis(LocalDate.of(2026, 10, 15))

        assertNull(QueueDateRange.fromUtcMillis(null, null))
        assertEquals(QueueDateRange("2026-10-01", null), QueueDateRange.fromUtcMillis(start, null))
        assertEquals(QueueDateRange(null, "2026-10-15"), QueueDateRange.fromUtcMillis(null, end))
        // Reversed millis are normalised just like of().
        assertEquals(QueueDateRange("2026-10-01", "2026-10-15"), QueueDateRange.fromUtcMillis(end, start))
    }

    @Test
    fun `utc millis parse back to the same local date for a known timestamp`() {
        // 2026-12-07T00:00:00Z
        val millis = Instant.parse("2026-12-07T00:00:00Z").toEpochMilli()
        assertEquals(
            QueueDateRange("2026-12-07", "2026-12-07"),
            QueueDateRange.fromUtcMillis(millis, millis)
        )
    }

    // ----- matches -----

    @Test
    fun `closed range matches both boundaries and everything in between`() {
        val range = QueueDateRange("2026-10-01", "2026-10-15")

        assertFalse(range.matches("2026-09-30"))
        assertTrue(range.matches("2026-10-01"))
        assertTrue(range.matches("2026-10-07"))
        assertTrue(range.matches("2026-10-15"))
        assertFalse(range.matches("2026-10-16"))
    }

    @Test
    fun `single day matches only that day`() {
        val day = QueueDateRange.singleDay("2026-12-07")!!

        assertTrue(day.matches("2026-12-07"))
        assertFalse(day.matches("2026-12-06"))
        assertFalse(day.matches("2026-12-08"))
    }

    @Test
    fun `open ranges constrain only the side that is set`() {
        val fromOnly = QueueDateRange("2026-10-01", null)
        assertFalse(fromOnly.matches("2026-09-30"))
        assertTrue(fromOnly.matches("2026-10-01"))
        assertTrue(fromOnly.matches("2030-01-01"))

        val untilOnly = QueueDateRange(null, "2026-12-18")
        assertTrue(untilOnly.matches("2020-01-01"))
        assertTrue(untilOnly.matches("2026-12-18"))
        assertFalse(untilOnly.matches("2026-12-19"))
    }

    @Test
    fun `matches excludes blank and malformed date labels`() {
        val range = QueueDateRange("2026-01-01", "2026-12-31")

        assertFalse(range.matches(""))
        assertFalse(range.matches("   "))
        assertFalse(range.matches("not-a-date"))
        assertFalse(range.matches("2026-13-01"))
        assertFalse(range.matches("2026-1-1"))
    }

    @Test
    fun `a range with both ends missing matches nothing`() {
        val empty = QueueDateRange(null, null)
        assertFalse(empty.matches("2026-12-07"))
    }

    @Test
    fun `matches handles cross-year ranges and leap day`() {
        val crossYear = QueueDateRange("2025-12-20", "2026-01-05")
        assertFalse(crossYear.matches("2025-12-19"))
        assertTrue(crossYear.matches("2025-12-31"))
        assertTrue(crossYear.matches("2026-01-01"))
        assertFalse(crossYear.matches("2026-01-06"))

        val february = QueueDateRange.wholeMonth(2024, 2)
        assertTrue(february.matches("2024-02-29"))
        assertFalse(QueueDateRange.wholeMonth(2026, 2).matches("2026-02-29"))
    }

    // ----- formatCompact -----

    @Test
    fun `formatCompact prints a single day as the bare date`() {
        val range = QueueDateRange.singleDay("2026-12-07")!!
        assertEquals("2026-12-07", range.formatCompact("From", "Until"))
    }

    @Test
    fun `formatCompact drops the repeated year within one year`() {
        val range = QueueDateRange("2026-10-01", "2026-10-15")
        assertEquals("2026-10-01 ~ 10-15", range.formatCompact("From", "Until"))
    }

    @Test
    fun `formatCompact keeps both years when the range crosses a year boundary`() {
        val range = QueueDateRange("2025-12-20", "2026-01-05")
        assertEquals("2025-12-20 ~ 2026-01-05", range.formatCompact("From", "Until"))
    }

    @Test
    fun `formatCompact labels half-open ranges with the injected prefixes`() {
        assertEquals("From 2026-10-01", QueueDateRange("2026-10-01", null).formatCompact("From", "Until"))
        assertEquals("Until 2026-12-18", QueueDateRange(null, "2026-12-18").formatCompact("From", "Until"))
        assertEquals("起 2026-10-01", QueueDateRange("2026-10-01", null).formatCompact("起", "至"))
        assertEquals("至 2026-12-18", QueueDateRange(null, "2026-12-18").formatCompact("起", "至"))
    }

    @Test
    fun `formatCompact returns empty text for an empty range`() {
        assertEquals("", QueueDateRange(null, null).formatCompact("From", "Until"))
    }

    @Test
    fun `formatCompact zero-pads month and day`() {
        val range = QueueDateRange("2026-03-05", "2026-04-09")
        assertEquals("2026-03-05 ~ 04-09", range.formatCompact("From", "Until"))
    }
}
