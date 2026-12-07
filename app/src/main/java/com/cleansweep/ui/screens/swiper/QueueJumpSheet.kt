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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.cleansweep.domain.search.QueueDateBucket
import com.cleansweep.domain.search.QueueItemMatch
import com.cleansweep.domain.search.QueueSearchHelper

/**
 * Phase 4 sheet that lets the user leave swiping for a moment and go straight to a photo.
 *
 * Three ways in, all of them landing on the same [onJumpToIndex] callback:
 *  - search by file name, album or date,
 *  - drag the slider (or type a photo number) to scrub the queue,
 *  - tap a date chip to both filter and jump to the first photo of that day.
 *
 * Everything it needs is derived from [uiState] and the pure [QueueSearchHelper], so the sheet
 * never keeps its own copy of the queue.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueJumpSheet(
    uiState: SwiperUiState,
    onDismiss: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleDate: (String?) -> Unit,
    onToggleOnlyExternalNew: () -> Unit,
    onJumpToIndex: (Int) -> Unit
) {
    val queue = uiState.allMediaItems
    val total = queue.size
    val buckets = remember(queue) { QueueSearchHelper.extractDateBuckets(queue) }
    val newExternalCount = remember(queue, uiState.newExternalPaths) {
        queue.count { it.id in uiState.newExternalPaths }
    }
    val matches = remember(queue, uiState.queueJumpQuery, uiState.queueJumpSelectedDate, uiState.queueJumpOnlyExternalNew, uiState.newExternalPaths) {
        QueueSearchHelper.filterQueue(
            queue = queue,
            query = uiState.queueJumpQuery,
            selectedDate = uiState.queueJumpSelectedDate,
            onlyExternalNew = uiState.queueJumpOnlyExternalNew,
            newExternalPaths = uiState.newExternalPaths
        )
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

        // ----- Slider scrubber -----
        if (total > 1) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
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
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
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
                                    style = MaterialTheme.typography.labelLarge,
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
                            }
                            FilledTonalButton(
                                onClick = { onJumpToIndex(sliderIndex) },
                                shape = CircleShape
                            ) {
                                Text(stringResource(R.string.queue_jump_go))
                            }
                        }
                    }
                }
            }
        }

        // ----- 1-based page input -----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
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

        // ----- Filter chips: new-only first, then the date buckets -----
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
        ) {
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
            items(buckets, key = { it.dateLabel }) { bucket: QueueDateBucket ->
                FilterChip(
                    selected = uiState.queueJumpSelectedDate == bucket.dateLabel,
                    onClick = { onToggleDate(bucket.dateLabel) },
                    shape = CircleShape,
                    label = {
                        Text(
                            stringResource(
                                R.string.queue_filter_date_chip,
                                bucket.dateLabel,
                                bucket.count
                            )
                        )
                    }
                )
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        // ----- Result list -----
        if (matches.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.queue_results_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                        isNewExternal = match.item.id in uiState.newExternalPaths,
                        onClick = { onJumpToIndex(match.index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueJumpResultRow(
    match: QueueItemMatch<MediaItem>,
    total: Int,
    isCurrent: Boolean,
    isNewExternal: Boolean,
    onClick: () -> Unit
) {
    val item = match.item
    val rowShape = RoundedCornerShape(14.dp)
    val background = if (isCurrent) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(background)
            .border(
                width = 1.dp,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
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
                    .clip(RoundedCornerShape(10.dp))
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
            Text(
                text = stringResource(
                    R.string.queue_result_meta,
                    QueueSearchHelper.dateLabel(item.dateTaken, item.dateModified),
                    item.bucketName
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
