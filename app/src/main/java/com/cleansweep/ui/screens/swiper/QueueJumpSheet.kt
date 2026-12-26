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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.search.QueueDateBucket
import com.cleansweep.domain.search.QueueDateGrouping
import com.cleansweep.domain.search.QueueDateRange
import com.cleansweep.domain.search.QueueFilterResult
import com.cleansweep.domain.search.QueueItemMatch
import com.cleansweep.domain.search.QueueItemStatus
import com.cleansweep.domain.search.QueueSearchHelper
import com.cleansweep.domain.search.QueueStatusFilter
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.components.sortOrderLabelRes
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.SemanticColors
import com.cleansweep.ui.theme.semanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase 4 sheet that lets the user leave swiping for a moment and go straight to a photo.
 *
 * Four ways in, all of them landing on the same [onJumpToIndex] callback:
 *  - search by file name, album or date,
 *  - narrow the list by status (not reviewed / kept / to delete / to move / skipped),
 *  - narrow it by a full date range (album dates, presets, whole month or the calendar picker),
 *  - drag the slider (or type a photo number) to scrub the queue.
 *
 * Every filter combines with AND; the status buckets combine with OR among themselves. Everything
 * the sheet needs is derived from [uiState] and the pure [QueueSearchHelper], so the sheet never
 * keeps its own copy of the queue. Both derivations (date buckets and the filtered match list) run
 * on [Dispatchers.Default]: a 13'000 photo album used to be bucketed and filtered on the main
 * thread every time the query changed, which is exactly what made the sheet stutter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueJumpSheet(
    uiState: SwiperUiState,
    onDismiss: () -> Unit,
    onQueryChange: (String) -> Unit,
    onApplyDateRange: (QueueDateRange?) -> Unit,
    onToggleStatusFilter: (QueueStatusFilter) -> Unit,
    onClearStatusFilters: () -> Unit,
    onClearAllFilters: () -> Unit,
    onToggleOnlyExternalNew: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onChangeSortOrder: (MediaSortOrder) -> Unit = {},
    isFilteredViewActive: Boolean = false,
    onEnterFilteredView: () -> Unit = {},
    onExitFilteredView: () -> Unit = {}
) {
    val queue = uiState.allMediaItems
    val total = queue.size
    val newExternalPaths = uiState.newExternalPaths

    var buckets by remember(queue) { mutableStateOf(emptyList<QueueDateBucket>()) }
    var filterResult by remember {
        mutableStateOf(
            QueueFilterResult<MediaItem>(
                matches = emptyList(),
                statusCounts = QueueStatusFilter.entries.associateWith { 0 },
                totalBeforeStatusFilter = 0
            )
        )
    }
    var isComputing by remember { mutableStateOf(true) }

    LaunchedEffect(queue) {
        buckets = withContext(Dispatchers.Default) { QueueSearchHelper.extractDateBuckets(queue) }
    }

    val querySnapshot = uiState.queueJumpQuery
    LaunchedEffect(
        queue,
        querySnapshot,
        uiState.queueJumpDateRange,
        uiState.queueJumpSelectedDate,
        uiState.queueJumpStatusFilters,
        uiState.queueJumpOnlyExternalNew,
        newExternalPaths,
        uiState.itemStatusByPath
    ) {
        if (querySnapshot.isNotBlank()) {
            kotlinx.coroutines.delay(120L)
        }
        val statusByPath = uiState.itemStatusByPath
        val result = withContext(Dispatchers.Default) {
            QueueSearchHelper.filterQueueWithCounts(
                queue = queue,
                query = querySnapshot,
                selectedDate = uiState.queueJumpSelectedDate,
                onlyExternalNew = uiState.queueJumpOnlyExternalNew,
                newExternalPaths = newExternalPaths,
                dateRange = uiState.queueJumpDateRange,
                statusFilters = uiState.queueJumpStatusFilters,
                statusByPath = statusByPath
            )
        }
        filterResult = result
        isComputing = false
    }

    val matches = filterResult.matches
    val statusCounts = filterResult.statusCounts

    val newExternalCount = remember(queue, newExternalPaths) {
        queue.count { it.id in newExternalPaths }
    }
    val statusByPath = uiState.itemStatusByPath

    var showSortMenu by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    // Year/month/day tree for the picker, rebuilt only when the queue changes - not on every
    // keystroke or selection change, which is what kept the old chip strip re-laying out.
    val dateGroups = remember(buckets) {
        if (buckets.isEmpty()) emptyList() else QueueDateGrouping.group(buckets)
    }

    // The slider starts on the card the user is looking at and follows the queue if it moves.
    var sliderPosition by remember { mutableFloatStateOf(uiState.currentIndex.toFloat()) }
    LaunchedEffect(uiState.currentIndex, total) {
        sliderPosition = uiState.currentIndex.coerceIn(0, maxOf(0, total - 1)).toFloat()
    }
    val sliderIndex = sliderPosition.toInt().coerceIn(0, maxOf(0, total - 1))
    val sliderItem = queue.getOrNull(sliderIndex)

    var pageInput by remember { mutableStateOf((uiState.currentIndex + 1).toString()) }
    // A jump (slider, chip or result row) moves the card, so the number field follows it. Typing
    // does not change the index, which is why this never fights the keyboard.
    LaunchedEffect(uiState.currentIndex) {
        pageInput = (uiState.currentIndex + 1).toString()
    }

    // The active date filter, in either the new range field or the legacy single-day field.
    val activeDateRange = remember(uiState.queueJumpDateRange, uiState.queueJumpSelectedDate) {
        uiState.queueJumpDateRange ?: QueueDateRange.singleDay(uiState.queueJumpSelectedDate)
    }
    val hasActiveFilter = uiState.queueJumpQuery.isNotBlank() ||
        uiState.queueJumpDateRange != null ||
        uiState.queueJumpSelectedDate != null ||
        uiState.queueJumpStatusFilters.isNotEmpty() ||
        uiState.queueJumpOnlyExternalNew

    // With filters active (or the keyboard up) the slider and page input fold away so the result
    // list keeps most of the sheet; one tap on the summary strip brings them back.
    var controlsExpanded by remember { mutableStateOf(true) }
    LaunchedEffect(hasActiveFilter) {
        controlsExpanded = !hasActiveFilter
    }

    val fromPrefix = stringResource(R.string.queue_date_range_from)
    val toPrefix = stringResource(R.string.queue_date_range_to)
    val activeRangeSummary = activeDateRange?.formatCompact(fromPrefix, toPrefix).orEmpty()
    val activeRangeCount = remember(activeDateRange, buckets) {
        QueueSearchHelper.countMatchesInDateRange(buckets, activeDateRange)
    }

    // Anchor DismissRequest/outside taps are handled by the ModalBottomSheet around us; the sheet
    // itself only lays out its content column.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.queue_jump_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.queue_jump_summary,
                        uiState.currentPositionOneBased,
                        total,
                        matches.size
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalIconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
            }
        }

        OutlinedTextField(
            value = uiState.queueJumpQuery,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp),
            placeholder = { Text(stringResource(R.string.queue_search_label)) },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            ),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (uiState.queueJumpQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear_search))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
        )

        // ----- Row 1: sort + date range + new-only + clear-all -----
        // The sort chip lives here (not in the title row) because it belongs to the same control
        // strip as the filters, and re-sorting from inside the sheet is the whole point: the queue,
        // the slider preview and the result list all follow the new order immediately.
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
        ) {
            item(key = "sort") {
                Box {
                    AssistChip(
                        onClick = { showSortMenu = true },
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(sortOrderLabelRes(uiState.sortOrder)),
                                maxLines = 1
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        Text(
                            text = stringResource(R.string.sort_order_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        MediaSortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = { Text(stringResource(sortOrderLabelRes(order))) },
                                leadingIcon = {
                                    if (uiState.sortOrder == order) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                onClick = {
                                    showSortMenu = false
                                    onChangeSortOrder(order)
                                }
                            )
                        }
                    }
                }
            }

            item(key = "date-range") {
                val isRangeActive = activeDateRange != null
                val chipColors = if (isRangeActive) {
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else {
                    FilterChipDefaults.filterChipColors()
                }
                FilterChip(
                    selected = isRangeActive,
                    onClick = { showDatePicker = true },
                    shape = CircleShape,
                    colors = chipColors,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (isRangeActive) {
                        {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.queue_filter_date_clear),
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onApplyDateRange(null) }
                            )
                        }
                    } else {
                        null
                    },
                    label = {
                        val text = if (isRangeActive) {
                            stringResource(
                                R.string.queue_filter_date_chip,
                                activeRangeSummary,
                                activeRangeCount
                            )
                        } else {
                            stringResource(R.string.queue_filter_date_range)
                        }
                        Text(
                            text = text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            if (newExternalCount > 0) {
                item(key = "new-only") {
                    FilterChip(
                        selected = uiState.queueJumpOnlyExternalNew,
                        onClick = onToggleOnlyExternalNew,
                        shape = CircleShape,
                        label = {
                            Text(
                                stringResource(
                                    R.string.queue_filter_new_only,
                                    newExternalCount
                                )
                            )
                        }
                    )
                }
            }

            if (hasActiveFilter) {
                item(key = "clear-filters") {
                    AssistChip(
                        onClick = onClearAllFilters,
                        shape = CircleShape,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.queue_filter_clear_all),
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }

        // ----- Row 2: status facet filters -----
        StatusFilterRow(
            statusCounts = statusCounts,
            totalBeforeStatusFilter = filterResult.totalBeforeStatusFilter,
            selectedFilters = uiState.queueJumpStatusFilters,
            onToggleStatus = onToggleStatusFilter,
            onSelectAll = onClearStatusFilters,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        )

        // ----- View-only filtered mode CTA -----
        AnimatedVisibility(
            visible = hasActiveFilter || isFilteredViewActive,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp)
            ) {
                Button(
                    onClick = onEnterFilteredView,
                    enabled = hasActiveFilter && matches.isNotEmpty() && !isComputing,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isFilteredViewActive) {
                                R.string.queue_filter_view_only_update_cta
                            } else {
                                R.string.queue_filter_view_only_cta
                            },
                            matches.size
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (isFilteredViewActive) {
                    OutlinedButton(
                        onClick = onExitFilteredView,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.queue_filter_view_only_exit),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        // ----- Collapsible slider scrubber + page input -----
        val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
        if (total > 1) {
            // One header strip is always visible; tapping it folds or unfolds the slider and page
            // input under it, so a filtered list keeps most of the sheet (and the soft keyboard
            // has somewhere to go) while the progress controls stay one tap away.
            Surface(
                onClick = { controlsExpanded = !controlsExpanded },
                shape = RoundedCornerShape(18.dp),
                color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
                border = cardHairlineBorder(
                    emphasized = controlsExpanded,
                    accentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.queue_jump_slider_collapsed,
                            uiState.currentPositionOneBased,
                            total
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (controlsExpanded) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (controlsExpanded) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = if (controlsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(
                            if (controlsExpanded) {
                                R.string.queue_jump_controls_collapse
                            } else {
                                R.string.queue_jump_controls_expand
                            }
                        ),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = controlsExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = cardHairlineBorder(emphasized = true, accentColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Slider(
                            value = sliderPosition,
                            onValueChange = { sliderPosition = it },
                            valueRange = 0f..(total - 1).toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (sliderItem != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(sliderItem.uri)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 12.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.queue_jump_preview_position,
                                            sliderIndex + 1,
                                            total
                                        ),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = sliderItem.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.queue_jump_preview_meta,
                                            QueueSearchHelper.dateLabel(sliderItem.dateTaken, sliderItem.dateModified),
                                            sliderItem.bucketName
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    QueueStatusPill(
                                        status = statusByPath[sliderItem.id],
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onJumpToIndex(sliderIndex) },
                                    shape = CircleShape
                                ) {
                                    Text(stringResource(R.string.queue_jump_go))
                                }
                            }
                        }

                        // ----- 1-based page input -----
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                        ) {
                            OutlinedTextField(
                                value = pageInput,
                                onValueChange = { input ->
                                    // Keep the field honest: digits only, never longer than the queue needs.
                                    pageInput = input.filter { it.isDigit() }.take(6)
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text(stringResource(R.string.queue_jump_page_label)) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                )
                            )
                            FilledTonalButton(
                                onClick = {
                                    val typed = pageInput.toIntOrNull() ?: return@FilledTonalButton
                                    onJumpToIndex(QueueSearchHelper.clampTargetIndex(typed, total))
                                },
                                enabled = pageInput.isNotEmpty(),
                                shape = CircleShape,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(stringResource(R.string.queue_jump_page_action))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        // ----- Result list -----
        if (matches.isEmpty() && !isComputing) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.queue_results_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (QueueStatusFilter.DELETE in uiState.queueJumpStatusFilters) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.semanticColors.warningContainer.copy(alpha = if (isAmoled) 0.55f else 0.85f),
                        border = BorderStroke(
                            0.75.dp,
                            MaterialTheme.semanticColors.warning.copy(alpha = 0.4f)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.queue_results_delete_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.semanticColors.onWarningContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (hasActiveFilter) {
                    FilledTonalButton(
                        onClick = onClearAllFilters,
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.queue_results_clear_filters))
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(matches.size, key = { matches[it].index }) { position ->
                    val match: QueueItemMatch<MediaItem> = matches[position]
                    QueueJumpResultRow(
                        match = match,
                        total = total,
                        isCurrent = match.index == uiState.currentIndex,
                        isNewExternal = match.item.id in newExternalPaths,
                        status = statusByPath[match.item.id],
                        onClick = { onJumpToIndex(match.index) }
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        DateBucketPickerDialog(
            groups = dateGroups,
            buckets = buckets,
            selectedRange = activeDateRange,
            totalCount = total,
            dateCount = buckets.size,
            onApply = { range ->
                showDatePicker = false
                onApplyDateRange(range)
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

/**
 * The second chip row: one "All" chip that clears the status filter plus one facet chip per
 * [QueueStatusFilter] bucket, each tinted with its semantic color so kept/delete/move/skipped stay
 * recognisable at a glance across Light, Dark, Darker and AMOLED.
 */
@Composable
private fun StatusFilterRow(
    statusCounts: Map<QueueStatusFilter, Int>,
    totalBeforeStatusFilter: Int,
    selectedFilters: Set<QueueStatusFilter>,
    onToggleStatus: (QueueStatusFilter) -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantics = MaterialTheme.semanticColors
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier
    ) {
        item(key = "status-all") {
            val allSelected = selectedFilters.isEmpty()
            FilterChip(
                selected = allSelected,
                onClick = onSelectAll,
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                label = {
                    Text(
                        text = stringResource(
                            R.string.queue_status_filter_all,
                            totalBeforeStatusFilter
                        ),
                        maxLines = 1
                    )
                }
            )
        }
        items(QueueStatusFilter.entries.size, key = { "status-${QueueStatusFilter.entries[it].name}" }) { index ->
            val bucket = QueueStatusFilter.entries[index]
            val count = statusCounts[bucket] ?: 0
            val selected = bucket in selectedFilters
            val accent = statusAccent(bucket, semantics)
            val chipContainer = accent.copy(alpha = when {
                selected -> if (isAmoled) 0.24f else 0.18f
                else -> if (isAmoled) 0.07f else 0.06f
            })
            val chipLabel = if (selected || count > 0) {
                accent
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
            }
            val chipBorder = when {
                selected -> BorderStroke(1.dp, accent.copy(alpha = 0.75f))
                count > 0 -> BorderStroke(0.75.dp, accent.copy(alpha = 0.34f))
                else -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }
            FilterChip(
                selected = selected,
                onClick = { onToggleStatus(bucket) },
                shape = CircleShape,
                border = chipBorder,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = chipContainer,
                    labelColor = chipLabel,
                    selectedContainerColor = accent.copy(alpha = if (isAmoled) 0.28f else 0.20f),
                    selectedLabelColor = accent
                ),
                label = {
                    Text(
                        text = statusFilterLabel(bucket, count),
                        maxLines = 1
                    )
                }
            )
        }
    }
}

@Composable
private fun statusAccent(
    bucket: QueueStatusFilter,
    semantics: SemanticColors
): Color = when (bucket) {
    QueueStatusFilter.UNPROCESSED -> MaterialTheme.colorScheme.primary
    QueueStatusFilter.KEPT -> semantics.keep
    QueueStatusFilter.DELETE -> semantics.delete
    QueueStatusFilter.MOVE -> semantics.move
    QueueStatusFilter.SKIPPED -> semantics.warning
}

@Composable
private fun statusFilterLabel(bucket: QueueStatusFilter, count: Int): String = when (bucket) {
    QueueStatusFilter.UNPROCESSED -> stringResource(R.string.queue_status_filter_unprocessed, count)
    QueueStatusFilter.KEPT -> stringResource(R.string.queue_status_filter_kept, count)
    QueueStatusFilter.DELETE -> stringResource(R.string.queue_status_filter_delete, count)
    QueueStatusFilter.MOVE -> stringResource(R.string.queue_status_filter_move, count)
    QueueStatusFilter.SKIPPED -> stringResource(R.string.queue_status_filter_skipped, count)
}

/**
 * A restrained status pill: green keep, red delete, primary move, amber skipped, neutral applied.
 *
 * Photos with nothing known about them render nothing at all, which keeps a queue of mostly
 * untouched shots calm instead of covering every row in badges.
 */
@Composable
private fun QueueStatusPill(status: QueueItemStatus?, modifier: Modifier = Modifier) {
    if (status == null || status is QueueItemStatus.Unprocessed) return

    val semantics = MaterialTheme.semanticColors
    val (accent, label) = when (status) {
        is QueueItemStatus.PendingKeep, is QueueItemStatus.AppliedKeep ->
            semantics.keep to stringResource(
                if (status.isPending) R.string.queue_status_pending_keep else R.string.queue_status_applied_keep
            )
        is QueueItemStatus.PendingDelete ->
            // Plan A-1: a delete that is queued but not executed says "Delete" (pending), never
            // "Deleted" - the photo is still in the album, and claiming otherwise is the lie this
            // fix removes. `of()` maps the restored PENDING_DELETE rows here as well.
            semantics.delete to stringResource(
                R.string.queue_status_pending_delete
            )
        is QueueItemStatus.AppliedDelete ->
            semantics.delete to stringResource(
                R.string.queue_status_applied_delete
            )
        is QueueItemStatus.PendingMove ->
            semantics.move to stringResource(
                R.string.queue_status_pending_move,
                status.targetFolderName
            )
        is QueueItemStatus.AppliedMove ->
            semantics.move to stringResource(R.string.queue_status_applied_move)
        is QueueItemStatus.Skipped ->
            semantics.warning to stringResource(R.string.queue_status_skipped)
        else -> MaterialTheme.colorScheme.outline to ""
    }

    Surface(
        shape = CircleShape,
        color = accent.copy(alpha = if (status.isPending) 0.18f else 0.10f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = if (status.isPending) 0.42f else 0.30f)),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (status.isPending) FontWeight.SemiBold else FontWeight.Medium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun QueueJumpResultRow(
    match: QueueItemMatch<MediaItem>,
    total: Int,
    isCurrent: Boolean,
    isNewExternal: Boolean,
    status: QueueItemStatus?,
    onClick: () -> Unit
) {
    val item = match.item
    val rowShape = RoundedCornerShape(16.dp)
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val background = when {
        isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isAmoled) 0.28f else 0.55f)
        isAmoled -> MaterialTheme.semanticColors.amoledCardSurface
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(background)
            .border(
                width = if (isCurrent) 1.5.dp else 0.85.dp,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                },
                shape = rowShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Box {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(item.uri)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .then(
                        if (isCurrent) {
                            Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp))
                        } else {
                            Modifier
                        }
                    )
            )
            if (isNewExternal) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.external_new_media_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.queue_result_meta,
                        QueueSearchHelper.dateLabel(item.dateTaken, item.dateModified),
                        item.bucketName
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                QueueStatusPill(
                    status = status,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(R.string.queue_result_index, match.index + 1, total),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (isCurrent) {
                Spacer(modifier = Modifier.height(2.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Text(
                        text = stringResource(R.string.queue_results_current),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}
