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

package com.cleansweep.ui.screens.swiper

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cleansweep.R
import com.cleansweep.domain.search.QueueDateBucket
import com.cleansweep.domain.search.QueueDateGrouping
import com.cleansweep.domain.search.QueueDatePreset
import com.cleansweep.domain.search.QueueDateRange
import com.cleansweep.domain.search.QueueMonthGroup
import com.cleansweep.domain.search.QueueSearchHelper
import com.cleansweep.domain.search.QueueYearGroup
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import java.time.LocalDate
import java.util.Locale

/** The two ways the picker can be driven: the album's own day list, or a calendar month grid. */
private enum class DatePickerMode { ALBUM, CALENDAR }

/**
 * Range date picker behind the jump sheet's "Date range" chip.
 *
 * Two tabs share one draft selection:
 *  - **Album dates**: presets, a summary strip, year tabs, month headers with a "Whole month"
 *    pill, and the queue's own day rows carrying their photo counts. First tap on a day selects
 *    that single day; tapping a second day while the draft is still a single day turns it into
 *    the closed range between the two (swapping if needed); tapping again starts a new range.
 *  - **Calendar range**: the Material 3 `DateRangePicker`, initialised and read back strictly in
 *    UTC via [QueueDateRange.startUtcMillis]/[endUtcMillis]/[fromUtcMillis] so a picked day never
 *    drifts by one across time zones.
 *
 * Cancelling discards the draft; only "Apply (N)" calls [onApply]. The N is computed live with
 * [QueueSearchHelper.countMatchesInDateRange] over the buckets the caller already holds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateBucketPickerDialog(
    groups: List<QueueYearGroup>,
    buckets: List<QueueDateBucket>,
    selectedRange: QueueDateRange?,
    totalCount: Int,
    dateCount: Int,
    onApply: (QueueDateRange?) -> Unit,
    onDismiss: () -> Unit
) {
    var draftRange by remember { mutableStateOf(selectedRange) }
    var mode by remember { mutableStateOf(DatePickerMode.ALBUM) }

    val draftStart = remember(draftRange) { draftRange?.startDate?.let { QueueDateGrouping.parseDay(it) } }
    val draftEnd = remember(draftRange) { draftRange?.endDate?.let { QueueDateGrouping.parseDay(it) } }
    var selectedYearIndex by remember(groups) {
        mutableIntStateOf(
            QueueDateGrouping.yearIndexOfSelection(groups, draftStart?.toString())
                .coerceIn(0, maxOf(0, groups.size - 1))
        )
    }
    // Keep the year tab on whichever year the draft currently starts in (or ends in for a
    // half-open "until" range) rather than losing the user in another year after a preset.
    LaunchedEffect(draftStart, draftEnd, groups.size) {
        val anchor = draftStart ?: draftEnd
        if (anchor != null && groups.isNotEmpty()) {
            val index = groups.indexOfFirst { it.year == anchor.year }
            if (index >= 0) selectedYearIndex = index
        }
    }

    val locale = Locale.getDefault()
    val activeYear = groups.getOrNull(selectedYearIndex)
    val matchCount = remember(buckets, draftRange) {
        QueueSearchHelper.countMatchesInDateRange(buckets, draftRange)
    }
    val today = remember { LocalDate.now() }
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = if (isAmoled) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .animateContentSize()
            ) {
                // ----- Header -----
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.date_picker_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.date_picker_subtitle, totalCount, dateCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.date_picker_cancel)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // ----- Mode switch -----
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val modes = DatePickerMode.entries
                    modes.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = mode == entry,
                            onClick = { mode = entry },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = modes.size,
                                baseShape = RoundedCornerShape(12.dp)
                            ),
                            icon = {},
                            label = {
                                Text(
                                    text = stringResource(
                                        if (entry == DatePickerMode.ALBUM) {
                                            R.string.date_picker_tab_album
                                        } else {
                                            R.string.date_picker_tab_calendar
                                        }
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // ----- Draft summary strip -----
                val fromPrefix = stringResource(R.string.queue_date_range_from)
                val toPrefix = stringResource(R.string.queue_date_range_to)
                val activeDraft = draftRange
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (activeDraft != null) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isAmoled) 0.35f else 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        0.85.dp,
                        if (activeDraft != null) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val summary = if (activeDraft != null) {
                        stringResource(
                            R.string.date_picker_range_summary,
                            activeDraft.formatCompact(fromPrefix, toPrefix),
                            matchCount
                        )
                    } else {
                        stringResource(R.string.date_picker_pick_start)
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (activeDraft != null) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (activeDraft != null) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (mode) {
                    DatePickerMode.ALBUM -> {
                        // Presets
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(QueueDatePreset.entries.toList(), key = { it.name }) { preset ->
                                val presetRange = remember(preset, today) {
                                    QueueDateRange.preset(preset, today)
                                }
                                val selected = draftRange == presetRange
                                FilterChip(
                                    selected = selected,
                                    onClick = { draftRange = presetRange },
                                    shape = CircleShape,
                                    label = {
                                        Text(
                                            text = stringResource(presetLabelRes(preset)),
                                            maxLines = 1
                                        )
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        if (groups.isEmpty()) {
                            Text(
                                text = stringResource(R.string.date_picker_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        } else {
                            if (groups.size > 1) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = 4.dp)
                                ) {
                                    groups.forEachIndexed { index, year ->
                                        FilterChip(
                                            selected = index == selectedYearIndex,
                                            onClick = { selectedYearIndex = index },
                                            shape = CircleShape,
                                            label = {
                                                Text(
                                                    text = year.label,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                modifier = Modifier.padding(vertical = 4.dp)
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                activeYear?.months?.forEach { month ->
                                    key("month-${month.key}") {
                                        MonthHeader(
                                            month = month,
                                            locale = locale,
                                            onSelectWholeMonth = {
                                                draftRange = QueueDateRange.wholeMonth(month.year, month.month)
                                            }
                                        )
                                    }
                                    month.days.forEach { bucket ->
                                        key(bucket.dateLabel) {
                                            val day = remember(bucket.dateLabel) {
                                                QueueDateGrouping.parseDay(bucket.dateLabel)
                                            }
                                            DayRow(
                                                bucket = bucket,
                                                day = day,
                                                draftStart = draftStart,
                                                draftEnd = draftEnd,
                                                onClick = {
                                                    val picked = day ?: return@DayRow
                                                    draftRange = nextRangeForTap(
                                                        current = draftRange,
                                                        currentStart = draftStart,
                                                        currentEnd = draftEnd,
                                                        tapped = picked
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DatePickerMode.CALENDAR -> {
                        CalendarRangeTab(
                            draftRange = draftRange,
                            onDraftChange = { draftRange = it }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(10.dp))

                // ----- Bottom actions -----
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(
                        onClick = { draftRange = null },
                        enabled = draftRange != null
                    ) {
                        Text(stringResource(R.string.date_picker_clear))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.date_picker_cancel))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = { onApply(draftRange) },
                        shape = CircleShape
                    ) {
                        Text(stringResource(R.string.date_picker_apply, matchCount))
                    }
                }
            }
        }
    }
}

/**
 * Pure tap rule for the album date rows:
 *  - first tap selects a single day `[day, day]`,
 *  - a second tap on a *different* day while the draft is still a single day forms the closed
 *    range between both days (swapped if the new day is earlier),
 *  - any tap while a multi-day / open range is active starts a fresh single-day range.
 */
private fun nextRangeForTap(
    current: QueueDateRange?,
    currentStart: LocalDate?,
    currentEnd: LocalDate?,
    tapped: LocalDate
): QueueDateRange {
    val singleDayActive = current != null && currentStart != null && currentEnd != null &&
        currentStart == currentEnd
    return when {
        current == null || currentStart == null || currentEnd == null -> {
            val label = tapped.toString()
            QueueDateRange(startDate = label, endDate = label)
        }
        singleDayActive && currentStart != tapped -> {
            val first = minOf(currentStart, tapped)
            val second = maxOf(currentStart, tapped)
            QueueDateRange(startDate = first.toString(), endDate = second.toString())
        }
        else -> {
            val label = tapped.toString()
            QueueDateRange(startDate = label, endDate = label)
        }
    }
}

private fun presetLabelRes(preset: QueueDatePreset): Int = when (preset) {
    QueueDatePreset.TODAY -> R.string.date_preset_today
    QueueDatePreset.LAST_7_DAYS -> R.string.date_preset_last_7_days
    QueueDatePreset.LAST_30_DAYS -> R.string.date_preset_last_30_days
    QueueDatePreset.THIS_MONTH -> R.string.date_preset_this_month
    QueueDatePreset.THIS_YEAR -> R.string.date_preset_this_year
}

/**
 * The Material 3 range calendar, wired to the shared draft through UTC millis only.
 *
 * `rememberDateRangePickerState` is keyed on the draft bounds so switching tabs or tapping a
 * preset re-seeds the calendar; the `LaunchedEffect` below catches the user's own picks and
 * converts them back with [QueueDateRange.fromUtcMillis]. The picker is height constrained to fit
 * a portrait phone dialog, and `showModeToggle` is off because the tab switch above already is the
 * mode toggle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarRangeTab(
    draftRange: QueueDateRange?,
    onDraftChange: (QueueDateRange?) -> Unit
) {
    val startMillis = draftRange?.startUtcMillis()
    val endMillis = draftRange?.endUtcMillis()
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = startMillis,
        initialSelectedEndDateMillis = endMillis
    )
    val displayedStart = state.selectedStartDateMillis
    val displayedEnd = state.selectedEndDateMillis
    LaunchedEffect(displayedStart, displayedEnd) {
        val converted = QueueDateRange.fromUtcMillis(displayedStart, displayedEnd)
        if (converted != draftRange) {
            onDraftChange(converted)
        }
    }
    DateRangePicker(
        state = state,
        title = null,
        showModeToggle = false,
        colors = DatePickerDefaults.colors(
            containerColor = Color.Transparent
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
    )
}

/** Month header with the photo count and a "Whole month" pill that selects the full month. */
@Composable
private fun MonthHeader(
    month: QueueMonthGroup,
    locale: Locale,
    onSelectWholeMonth: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp)
    ) {
        Text(
            text = month.monthName(locale),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.date_picker_month_count, month.count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            onClick = onSelectWholeMonth,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
            Text(
                text = stringResource(R.string.date_picker_whole_month),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
    }
}

/** One day row: `12-07 · 24 photos`, highlighted as an endpoint or as part of the active range. */
@Composable
private fun DayRow(
    bucket: QueueDateBucket,
    day: LocalDate?,
    draftStart: LocalDate?,
    draftEnd: LocalDate?,
    onClick: () -> Unit
) {
    val isEndpoint = day != null && (day == draftStart || day == draftEnd)
    val inRange = day != null && draftStart != null && draftEnd != null &&
        day >= draftStart && day <= draftEnd
    val insideOnly = inRange && !isEndpoint

    val container = when {
        isEndpoint -> MaterialTheme.colorScheme.primaryContainer
        insideOnly -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = when {
            isEndpoint -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            insideOnly -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f))
            else -> null
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.date_picker_day_count,
                    QueueDateGrouping.dayRowLabel(bucket),
                    bucket.count
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isEndpoint) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    isEndpoint -> MaterialTheme.colorScheme.onPrimaryContainer
                    insideOnly -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
            if (isEndpoint) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
