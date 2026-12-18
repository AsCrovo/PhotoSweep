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

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

/** Quick date spans offered at the top of the range picker's "album dates" tab. */
enum class QueueDatePreset {
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS,
    THIS_MONTH,
    THIS_YEAR
}

/**
 * A closed (or half-open) calendar day range used by the jump sheet's date filter.
 *
 * Both bounds are `yyyy-MM-dd` strings, the exact spelling [QueueSearchHelper.dateLabel] produces,
 * or `null` for an open end. Keeping the type as plain data (no Android, no Compose) means every
 * rule - parsing, swapping, month boundaries and the UTC round trip the Material 3 range picker
 * needs - is covered by `QueueDateRangeTest`.
 *
 * The UTC helpers exist because the Material 3 `DateRangePicker` reports selections as UTC
 * midnight milliseconds. Converting them through the device time zone (as tempting as it is)
 * shifts every picked day by one for users east or west of UTC; [fromUtcMillis], [startUtcMillis]
 * and [endUtcMillis] stick to [ZoneOffset.UTC] on both sides so the round trip is lossless.
 */
data class QueueDateRange(
    val startDate: String? = null,
    val endDate: String? = null
) {
    /** True when both bounds are present and point at the same day. */
    val isSingleDay: Boolean
        get() = startDate != null && startDate == endDate

    /** UTC midnight of [startDate], or `null` when the start is open or unparseable. */
    fun startUtcMillis(): Long? = parseBound(startDate)?.utcStartMillis()

    /** UTC midnight of [endDate], or `null` when the end is open or unparseable. */
    fun endUtcMillis(): Long? = parseBound(endDate)?.utcStartMillis()

    /**
     * True when [dateLabel] falls inside the closed interval `[startDate, endDate]`.
     *
     * A blank or malformed label (photos with no usable timestamp) never matches an active range,
     * and an open end only constrains the side that is set. A range with both ends missing is not
     * an active filter and matches nothing.
     */
    fun matches(dateLabel: String): Boolean {
        val date = QueueDateGrouping.parseDay(dateLabel) ?: return false
        val start = parseBound(startDate)
        val end = parseBound(endDate)
        if (start == null && end == null) return false
        if (start != null && date < start) return false
        if (end != null && date > end) return false
        return true
    }

    /**
     * Compact human readable summary of the range, e.g. `2026-12-07`, `2026-10-01 ~ 10-15`,
     * `2025-12-20 ~ 2026-01-05`, `From 2026-10-01` or `To 2026-12-18`.
     *
     * [fromPrefix] / [toPrefix] are injected by the caller so the UI can pass localized strings
     * for a half-open range instead of hard-coding English here.
     */
    fun formatCompact(fromPrefix: String, toPrefix: String): String {
        val start = parseBound(startDate)
        val end = parseBound(endDate)
        return when {
            start != null && end != null && start == end -> start.toString()
            start != null && end != null && start.year == end.year -> String.format(
                Locale.US,
                "%04d-%02d-%02d ~ %02d-%02d",
                start.year,
                start.monthValue,
                start.dayOfMonth,
                end.monthValue,
                end.dayOfMonth
            )
            start != null && end != null -> "$start ~ $end"
            start != null -> "$fromPrefix $start"
            end != null -> "$toPrefix $end"
            else -> ""
        }
    }

    private fun parseBound(label: String?): LocalDate? =
        label?.let { QueueDateGrouping.parseDay(it) }

    private fun LocalDate.utcStartMillis(): Long =
        atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    companion object {
        /**
         * Builds a validated range from two raw `yyyy-MM-dd` strings.
         *
         * Invalid or blank bounds are dropped instead of rejecting the whole range: one valid
         * side stays as an open-ended range. When both sides are valid but reversed
         * (`start > end`) they are swapped so `start <= end` always holds. Returns `null` when
         * neither side is a real date.
         */
        fun of(startDate: String?, endDate: String?): QueueDateRange? {
            val start = startDate?.let { QueueDateGrouping.parseDay(it) }
            val end = endDate?.let { QueueDateGrouping.parseDay(it) }
            if (start == null && end == null) return null
            val resolvedStart: LocalDate?
            val resolvedEnd: LocalDate?
            when {
                start == null -> {
                    resolvedStart = null
                    resolvedEnd = end
                }
                end == null -> {
                    resolvedStart = start
                    resolvedEnd = null
                }
                start <= end -> {
                    resolvedStart = start
                    resolvedEnd = end
                }
                else -> {
                    resolvedStart = end
                    resolvedEnd = start
                }
            }
            return QueueDateRange(
                startDate = resolvedStart?.toString(),
                endDate = resolvedEnd?.toString()
            )
        }

        /** Range covering exactly one day, or `null` when [dateLabel] is not a valid `yyyy-MM-dd`. */
        fun singleDay(dateLabel: String?): QueueDateRange? {
            val day = dateLabel?.let { QueueDateGrouping.parseDay(it) } ?: return null
            val label = day.toString()
            return QueueDateRange(startDate = label, endDate = label)
        }

        /**
         * Closed range covering the whole month `year-month`.
         *
         * [YearMonth] knows the real month length, so February ends on the 29th in leap years
         * (2024) and on the 28th otherwise (2026), and 30/31-day months stay accurate.
         */
        fun wholeMonth(year: Int, month: Int): QueueDateRange {
            val yearMonth = YearMonth.of(year, month)
            return QueueDateRange(
                startDate = yearMonth.atDay(1).toString(),
                endDate = yearMonth.atEndOfMonth().toString()
            )
        }

        /** One of the quick presets, anchored on [today] so tests never depend on the clock. */
        fun preset(preset: QueueDatePreset, today: LocalDate = LocalDate.now()): QueueDateRange =
            when (preset) {
                QueueDatePreset.TODAY -> QueueDateRange(
                    startDate = today.toString(),
                    endDate = today.toString()
                )
                QueueDatePreset.LAST_7_DAYS -> QueueDateRange(
                    startDate = today.minusDays(6).toString(),
                    endDate = today.toString()
                )
                QueueDatePreset.LAST_30_DAYS -> QueueDateRange(
                    startDate = today.minusDays(29).toString(),
                    endDate = today.toString()
                )
                QueueDatePreset.THIS_MONTH -> QueueDateRange(
                    startDate = today.withDayOfMonth(1).toString(),
                    endDate = today.toString()
                )
                QueueDatePreset.THIS_YEAR -> QueueDateRange(
                    startDate = today.withDayOfYear(1).toString(),
                    endDate = today.toString()
                )
            }

        /**
         * Converts the UTC-midnight millisecond bounds reported by Material 3's `DateRangePicker`
         * back into a [QueueDateRange].
         *
         * Both millis are interpreted strictly in [ZoneOffset.UTC] - the same zone the picker uses
         * - so a day picked in the calendar always comes back as the same `yyyy-MM-dd` label.
         */
        fun fromUtcMillis(startMillis: Long?, endMillis: Long?): QueueDateRange? {
            fun toDayLabel(millis: Long?): String? = millis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
            }
            return of(toDayLabel(startMillis), toDayLabel(endMillis))
        }
    }
}
