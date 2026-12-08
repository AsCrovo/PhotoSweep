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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cleansweep.R
import com.cleansweep.domain.search.QueueDateBucket
import com.cleansweep.domain.search.QueueDateGrouping
import com.cleansweep.domain.search.QueueMonthGroup
import com.cleansweep.domain.search.QueueYearGroup
import java.util.Locale

/**
 * Two-level date picker behind the single "filter by date" pill of the jump sheet.
 *
 * The sheet used to lay out one chip per day in one long row, which on a large album turned the
 * chip strip into thousands of chips the user had to swipe through blindly. This dialog keeps the
 * same information but splits it: a year tab strip on top (only when the queue spans more than one
 * year), then the months of that year as headers with their days underneath, each carrying its own
 * photo count.
 *
 * Only the selection is stateful - [groups] is recomputed by the caller when the queue changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateBucketPickerDialog(
    groups: List<QueueYearGroup>,
    selectedDate: String?,
    totalCount: Int,
    dateCount: Int,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val listState = rememberLazyListState()
    var selectedYearIndex by remember(groups, selectedDate) {
        mutableStateOf(
            QueueDateGrouping.yearIndexOfSelection(groups, selectedDate)
                .coerceIn(0, maxOf(0, groups.size - 1))
        )
    }
    val locale = Locale.getDefault()
    val activeYear = groups.getOrNull(selectedYearIndex)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Column {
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
        },
        text = {
            if (groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.date_picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Year tabs: skipped entirely for a single-year task, since a tab strip with
                    // one entry is pure decoration.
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
                        modifier = Modifier.padding(vertical = 6.dp)
                    )

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        activeYear?.months?.forEach { month ->
                            item(key = "month-${month.key}") {
                                MonthHeader(month = month, locale = locale)
                            }
                            items(month.days, key = { it.dateLabel }) { bucket ->
                                DayRow(
                                    bucket = bucket,
                                    selected = bucket.dateLabel == selectedDate,
                                    onClick = { onSelect(bucket.dateLabel) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
        dismissButton = {
            if (!selectedDate.isNullOrBlank()) {
                TextButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.queue_filter_date_clear))
                }
            }
        }
    )
}

/** `December · 128 photos`, the divider between two months of the same year. */
@Composable
private fun MonthHeader(month: QueueMonthGroup, locale: Locale) {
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
    }
}

/** One day row: `12-07 · 24 photos`, highlighted and ticked when it is the active filter. */
@Composable
private fun DayRow(
    bucket: QueueDateBucket,
    selected: Boolean,
    onClick: () -> Unit
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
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
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
            if (selected) {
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
