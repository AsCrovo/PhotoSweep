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

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * One month of the queue, holding every day that has at least one photo.
 *
 * @param year the calendar year, e.g. `2026`.
 * @param month the month as `1..12`, not a `Month` instance, so the UI can format it with its own
 *        string resources instead of the JVM locale data.
 * @param days the days of the month that appear in the queue, in queue order.
 * @param count total number of photos in this month, i.e. the sum of [days].
 */
data class QueueMonthGroup(
    val year: Int,
    val month: Int,
    val days: List<QueueDateBucket>,
    val count: Int
) {
    /** `2026-12`, the key a picker uses to remember a collapsed/expanded month. */
    val key: String get() = String.format(Locale.US, "%04d-%02d", year, month)

    /** Month name in the requested locale, e.g. `December` / `12月`. */
    fun monthName(locale: Locale): String =
        YearMonth.of(year, month).month.getDisplayName(TextStyle.FULL, locale)

    /** Short month name, used inside compact pills. */
    fun shortMonthName(locale: Locale): String =
        YearMonth.of(year, month).month.getDisplayName(TextStyle.SHORT, locale)
}

/**
 * One year of the queue. The picker shows these as tabs, so there is exactly one level of
 * top-level navigation no matter how many photos the task holds.
 */
data class QueueYearGroup(
    val year: Int,
    val months: List<QueueMonthGroup>,
    val count: Int
) {
    val label: String get() = year.toString()
}

/**
 * Turns the flat [QueueDateBucket] list of the jump sheet into the two-level tree the date filter
 * uses: year → month → day.
 *
 * The jump sheet used to render one chip per day, which on a 20k-photo task became thousands of
 * chips inside a single scrollable row. Grouping first means the sheet only ever lays out at most
 * a handful of year tabs and twelve month headers, and the days of a month are the only rows the
 * user scrolls through.
 *
 * Everything here is Android free, so the ordering, the counts and the label formatting are covered
 * by `QueueDateGroupingTest` instead of by tapping through the dialog.
 */
object QueueDateGrouping {

    /** `yyyy-MM-dd`, exactly what [QueueSearchHelper.dateLabel] produces. */
    private const val DAY_LENGTH = 10

    /**
     * Groups [buckets] by year and month.
     *
     * Bucket order is preserved, so a queue sorted newest first yields years and months newest
     * first as well; the counts are summed, never recomputed from the original queue.
     *
     * Unparseable labels are dropped rather than merged into a fake "unknown" year:
     * [QueueSearchHelper.extractDateBuckets] never emits a bucket without a usable timestamp, so
     * this can only happen for a hand-built bucket, and inventing a tab for it would give the user
     * a date they cannot act on.
     */
    fun group(buckets: List<QueueDateBucket>): List<QueueYearGroup> {
        if (buckets.isEmpty()) return emptyList()

        // year -> month -> days, both levels keep insertion order (LinkedHashMap).
        val years = LinkedHashMap<Int, LinkedHashMap<Int, MutableList<QueueDateBucket>>>()
        buckets.forEach { bucket ->
            val date = parseDay(bucket.dateLabel) ?: return@forEach
            if (bucket.count <= 0) return@forEach
            years.getOrPut(date.year) { LinkedHashMap() }
                .getOrPut(date.monthValue) { mutableListOf() }
                .add(bucket)
        }

        return years.map { (year, months) ->
            val monthGroups = months.map { (month, days) ->
                QueueMonthGroup(
                    year = year,
                    month = month,
                    days = days.toList(),
                    count = days.sumOf { it.count }
                )
            }
            QueueYearGroup(
                year = year,
                months = monthGroups,
                count = monthGroups.sumOf { it.count }
            )
        }
    }

    /** The `yyyy-MM-dd` of a bucket, or `null` when the label is not a valid date. */
    fun parseDay(dateLabel: String): LocalDate? {
        val trimmed = dateLabel.trim()
        if (trimmed.length != DAY_LENGTH) return null
        return try {
            LocalDate.parse(trimmed)
        } catch (e: Exception) {
            null
        }
    }

    /** `12-07` - the day label without the year, since the year is already a tab. */
    fun shortDayLabel(bucket: QueueDateBucket): String =
        bucket.dateLabel.trim().takeLast(5).ifEmpty { bucket.dateLabel }

    /**
     * Row label inside a month section, e.g. `12-07 (24张)` in English it reads `12-07 (24)`.
     *
     * The count is appended by the caller with its own string resource, so this helper only
     * produces the stable `MM-dd` part plus the raw count for tests.
     */
    fun dayRowLabel(bucket: QueueDateBucket): String = shortDayLabel(bucket)

    /**
     * Text of the filter pill.
     *
     * @param selectedDate the currently active `yyyy-MM-dd`, or null/blank for "no date filter".
     * @param selectedCount how many photos that day holds.
     * @param unselectedText text to show when nothing is selected (e.g. `按日期筛选`).
     */
    fun pillLabel(selectedDate: String?, selectedCount: Int, unselectedText: String): String {
        val date = selectedDate?.trim().orEmpty()
        if (date.isEmpty()) return unselectedText
        return "$date ($selectedCount)"
    }

    /**
     * True when a year has nothing left to show, which lets the picker pick the tab that still has
     * a selection after the queue changed under it.
     */
    fun hasDays(year: QueueYearGroup): Boolean = year.months.any { it.days.isNotEmpty() }

    /**
     * Index of the year tab that contains [selectedDate], or `0` when nothing matches.
     *
     * Used to open the dialog on the right tab instead of always on the newest year.
     */
    fun yearIndexOfSelection(years: List<QueueYearGroup>, selectedDate: String?): Int {
        val date = selectedDate?.trim()?.takeIf { it.isNotEmpty() }?.let { parseDay(it) } ?: return 0
        val index = years.indexOfFirst { it.year == date.year }
        return if (index >= 0) index else 0
    }

    /**
     * Index of the month section inside [year] that contains [selectedDate], or `0`.
     *
     * The picker uses it to scroll the selected day into view when it reopens.
     */
    fun monthIndexOfSelection(year: QueueYearGroup?, selectedDate: String?): Int {
        if (year == null) return 0
        val date = selectedDate?.trim()?.takeIf { it.isNotEmpty() }?.let { parseDay(it) } ?: return 0
        val index = year.months.indexOfFirst { it.month == date.monthValue }
        return if (index >= 0) index else 0
    }
}
