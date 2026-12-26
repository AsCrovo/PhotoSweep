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

package com.cleansweep.ui.screens.history

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.domain.history.MoveHistoryPolicy
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.ColoredIconBadge
import com.cleansweep.ui.components.SemanticTagPill
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveHistoryScreen(
    onNavigateUp: () -> Unit,
    viewModel: MoveHistoryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    // Refresh disk existence checks whenever returning from another app or gallery.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshFilePresence()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Platform MediaStore write authorization launcher (API 30+ atomic revert).
    val writeRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onWriteRequestConfirmed()
        } else {
            viewModel.onWriteRequestCancelled()
        }
    }

    LaunchedEffect(uiState.pendingWriteRequest) {
        val sender = uiState.pendingWriteRequest ?: return@LaunchedEffect
        viewModel.onWriteRequestLaunched()
        runCatching {
            writeRequestLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }.onFailure {
            viewModel.onWriteRequestCancelled()
        }
    }

    LaunchedEffect(uiState.feedback) {
        val feedback = uiState.feedback ?: return@LaunchedEffect
        val message = when (feedback) {
            is MoveHistoryFeedback.Reverted ->
                context.getString(R.string.move_history_revert_success_toast, feedback.succeeded)
            is MoveHistoryFeedback.Partial ->
                context.getString(
                    R.string.move_history_revert_partial_toast,
                    feedback.succeeded,
                    feedback.failed,
                    feedback.reason
                )
            is MoveHistoryFeedback.Failed ->
                context.getString(R.string.move_history_revert_failed_toast, feedback.reason)
            MoveHistoryFeedback.Cancelled ->
                context.getString(R.string.move_history_revert_cancelled_toast)
            MoveHistoryFeedback.WriteRequestFailed ->
                context.getString(R.string.move_history_write_request_failed_toast)
            MoveHistoryFeedback.MissingFile ->
                context.getString(R.string.move_history_missing_file_toast)
            MoveHistoryFeedback.InvalidSource ->
                context.getString(R.string.move_history_invalid_source_toast)
            MoveHistoryFeedback.Cleared ->
                context.getString(R.string.move_history_cleared_toast)
        }
        snackbarHostState.showSnackbar(message)
        viewModel.feedbackShown()
    }

    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    AmbientBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    title = {
                        Text(
                            text = stringResource(R.string.move_history_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateUp) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    },
                    actions = {
                        if (uiState.totalCount > 0) {
                            IconButton(
                                onClick = viewModel::requestClearAll,
                                enabled = !uiState.isReverting
                            ) {
                                Icon(
                                    Icons.Default.DeleteSweep,
                                    contentDescription = stringResource(R.string.move_history_clear_action)
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                MoveHistoryHeroCard(
                    totalCount = uiState.totalCount,
                    activeCount = uiState.activeCount,
                    revertedCount = uiState.revertedCount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                // Search bar
                if (uiState.totalCount > 0 || uiState.hasSearchQuery) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.move_history_search_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = viewModel::clearSearchQuery) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.close)
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = if (isAmoled) {
                                MaterialTheme.semanticColors.amoledCardSurface
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            unfocusedContainerColor = if (isAmoled) {
                                MaterialTheme.semanticColors.amoledCardMuted
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f)
                            },
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                // Active reverting progress banner
                if (uiState.isReverting) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.semanticColors.moveContainer,
                        contentColor = MaterialTheme.semanticColors.onMoveContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                text = stringResource(R.string.move_history_reverting_banner),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape),
                                color = MaterialTheme.semanticColors.move
                            )
                        }
                    }
                }

                when {
                    uiState.isLoading -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }

                    uiState.isEmpty -> MoveHistoryEmptyState(
                        isSearchResult = uiState.hasSearchQuery,
                        modifier = Modifier.fillMaxSize()
                    )

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = 28.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        uiState.sections.forEach { section ->
                            item(key = "date_${section.date}") {
                                DateSectionHeader(
                                    date = section.date,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                items = section.batches,
                                key = { batch -> "${section.date}_${batch.batchId}" }
                            ) { batch ->
                                MoveHistoryBatchCard(
                                    batch = batch,
                                    isReverting = uiState.isReverting,
                                    onRevertBatch = { viewModel.requestRevertBatch(batch) },
                                    onRevertItem = { viewModel.revertSingle(it) },
                                    onOpenDetail = { viewModel.openDetail(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Detail dialog
    uiState.detailItem?.let { row ->
        MoveHistoryDetailDialog(
            row = row,
            isReverting = uiState.isReverting,
            onDismiss = viewModel::closeDetail,
            onRevert = {
                viewModel.closeDetail()
                viewModel.revertSingle(row)
            }
        )
    }

    // Clear all records confirmation
    if (uiState.showClearConfirm) {
        AppDialog(
            onDismissRequest = viewModel::dismissClearAll,
            title = {
                Text(
                    text = stringResource(R.string.move_history_clear_confirm_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = { Text(stringResource(R.string.move_history_clear_confirm_body)) },
            buttons = {
                TextButton(onClick = viewModel::dismissClearAll) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(onClick = viewModel::confirmClearAll) {
                    Text(
                        text = stringResource(R.string.move_history_clear_confirm_button),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }

    // Batch revert confirmation
    uiState.batchRevertConfirm?.let { pending ->
        AppDialog(
            onDismissRequest = viewModel::dismissBatchRevertConfirm,
            title = {
                Text(
                    text = stringResource(R.string.move_history_batch_revert_confirm_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.move_history_batch_revert_confirm_body,
                        pending.revertibleCount
                    )
                )
            },
            buttons = {
                TextButton(onClick = viewModel::dismissBatchRevertConfirm) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = viewModel::confirmBatchRevert) {
                    Text(stringResource(R.string.move_history_batch_revert_action))
                }
            }
        )
    }
}

@Composable
private fun MoveHistoryHeroCard(
    totalCount: Int,
    activeCount: Int,
    revertedCount: Int,
    modifier: Modifier = Modifier
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val heroBrush = if (isAmoled) {
        Brush.linearGradient(colors = listOf(semantics.amoledHeroStart, Color.Black))
    } else {
        Brush.linearGradient(
            colors = listOf(
                semantics.moveContainer.copy(alpha = 0.72f),
                MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = cardHairlineBorder(emphasized = activeCount > 0, accentColor = semantics.move),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColoredIconBadge(
                icon = Icons.Default.History,
                tint = semantics.move,
                size = 44.dp,
                iconSize = 22.dp,
                cornerRadius = 14.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.move_history_hero_subtitle, totalCount, activeCount),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SemanticTagPill(
                        text = stringResource(R.string.move_history_hero_active_pill, activeCount),
                        containerColor = semantics.moveContainer,
                        contentColor = semantics.onMoveContainer
                    )
                    SemanticTagPill(
                        text = stringResource(R.string.move_history_hero_reverted_pill, revertedCount),
                        containerColor = semantics.keepContainer,
                        contentColor = semantics.onKeepContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun DateSectionHeader(
    date: LocalDate,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    val label = when (date) {
        today -> stringResource(R.string.move_history_date_today)
        today.minusDays(1) -> stringResource(R.string.move_history_date_yesterday)
        else -> remember(date) {
            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
        }
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveHistoryBatchCard(
    batch: MoveHistoryPolicy.BatchGroup<MoveHistoryRowUi>,
    isReverting: Boolean,
    onRevertBatch: () -> Unit,
    onRevertItem: (MoveHistoryRowUi) -> Unit,
    onOpenDetail: (MoveHistoryRowUi) -> Unit
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val timeText = remember(batch.movedAt) { formatTimeOnly(batch.movedAt) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isAmoled) {
            semantics.amoledCardSurface
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = cardHairlineBorder(
            emphasized = batch.canRevertBatch,
            accentColor = semantics.move
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Batch header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isAmoled) {
                            semantics.amoledElevatedPill.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f)
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (batch.items.size > 1) {
                                stringResource(R.string.move_history_batch_title, batch.items.size)
                            } else {
                                timeText
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        if (batch.items.size > 1) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!batch.taskName.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.TaskAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = batch.taskName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                when {
                    batch.allReverted -> SemanticTagPill(
                        text = stringResource(R.string.move_history_batch_all_reverted),
                        containerColor = semantics.keepContainer,
                        contentColor = semantics.onKeepContainer,
                        icon = Icons.Default.CheckCircle
                    )
                    batch.items.size > 1 && batch.canRevertBatch -> FilledTonalButton(
                        onClick = onRevertBatch,
                        enabled = !isReverting,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.move_history_batch_revert_action),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            }

            // Items inside batch
            batch.items.forEachIndexed { index, row ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                }
                MoveHistoryItemRow(
                    row = row,
                    isReverting = isReverting,
                    onClick = { onOpenDetail(row) },
                    onRevert = { onRevertItem(row) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveHistoryItemRow(
    row: MoveHistoryRowUi,
    isReverting: Boolean,
    onClick: () -> Unit,
    onRevert: () -> Unit
) {
    val context = LocalContext.current
    val semantics = MaterialTheme.semanticColors
    val unknownAlbum = stringResource(R.string.move_history_unknown_album)
    val sourceLabel = row.sourceFolderName.ifBlank { unknownAlbum }
    val targetLabel = row.targetFolderName.ifBlank { unknownAlbum }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(14.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            val thumbPath = row.thumbnailPath
            if (thumbPath != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(thumbPath))
                        .crossfade(true)
                        .build(),
                    contentDescription = row.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(24.dp)
                )
            }

            if (row.isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(20.dp)
                        .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                        .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.move_history_video_badge),
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Main metadata column
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.fileName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(5.dp))

            // Source -> Target album badge
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (row.isReverted) {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
                } else {
                    semantics.moveContainer.copy(alpha = 0.85f)
                },
                border = BorderStroke(
                    0.75.dp,
                    if (row.isReverted) {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    } else {
                        semantics.move.copy(alpha = 0.25f)
                    }
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Icon(
                        Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = if (row.isReverted) MaterialTheme.colorScheme.onSurfaceVariant else semantics.onMoveContainer,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (row.isReverted) MaterialTheme.colorScheme.onSurfaceVariant else semantics.onMoveContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = if (row.isReverted) MaterialTheme.colorScheme.onSurfaceVariant else semantics.move,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(12.dp)
                    )
                    Text(
                        text = targetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (row.isReverted) MaterialTheme.colorScheme.onSurfaceVariant else semantics.onMoveContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = row.formattedSize,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (row.isVideo) {
                    Text(
                        text = "· ${stringResource(R.string.move_history_video_badge)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (row.isMissingAtTarget) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = semantics.warning,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = stringResource(R.string.move_history_missing_file_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = semantics.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right-side status or single revert button
        when {
            row.isReverted -> SemanticTagPill(
                text = stringResource(R.string.move_history_reverted_badge),
                containerColor = semantics.keepContainer,
                contentColor = semantics.onKeepContainer
            )
            else -> IconButton(
                onClick = onRevert,
                enabled = row.canRevert && !isReverting,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (row.canRevert && !isReverting) {
                            semantics.moveContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
                        }
                    )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.move_history_revert_single_action),
                    tint = if (row.canRevert && !isReverting) {
                        semantics.move
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MoveHistoryDetailDialog(
    row: MoveHistoryRowUi,
    isReverting: Boolean,
    onDismiss: () -> Unit,
    onRevert: () -> Unit
) {
    val context = LocalContext.current
    val semantics = MaterialTheme.semanticColors

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val thumbPath = row.thumbnailPath
                    if (thumbPath != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(File(thumbPath))
                                .crossfade(true)
                                .build(),
                            contentDescription = row.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.BrokenImage,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.move_history_missing_file_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }

                    if (row.isVideo && thumbPath != null) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.move_history_video_badge),
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = row.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            DetailMetaLine(
                                label = stringResource(R.string.move_history_detail_source),
                                value = row.sourcePath
                            )
                            DetailMetaLine(
                                label = stringResource(R.string.move_history_detail_target),
                                value = row.targetPath
                            )
                            DetailMetaLine(
                                label = stringResource(R.string.move_history_detail_size),
                                value = row.formattedSize
                            )
                            if (!row.taskName.isNullOrBlank()) {
                                DetailMetaLine(
                                    label = stringResource(R.string.move_history_detail_task),
                                    value = row.taskName
                                )
                            }
                            DetailMetaLine(
                                label = stringResource(R.string.move_history_detail_moved_at),
                                value = formatDateTime(row.movedAt)
                            )
                            row.revertedAt?.let { revertedAt ->
                                DetailMetaLine(
                                    label = stringResource(R.string.move_history_detail_reverted_at),
                                    value = formatDateTime(revertedAt)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (row.isReverted) {
                        SemanticTagPill(
                            text = stringResource(R.string.move_history_reverted_badge),
                            containerColor = semantics.keepContainer,
                            contentColor = semantics.onKeepContainer,
                            icon = Icons.Default.CheckCircle,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    } else {
                        Button(
                            onClick = onRevert,
                            enabled = row.canRevert && !isReverting,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (row.isMissingAtTarget) {
                                    stringResource(R.string.move_history_missing_file_hint)
                                } else {
                                    stringResource(R.string.move_history_revert_single_action)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetaLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(82.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MoveHistoryEmptyState(
    isSearchResult: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ColoredIconBadge(
            icon = if (isSearchResult) Icons.Default.SearchOff else Icons.Outlined.History,
            tint = MaterialTheme.semanticColors.move,
            size = 72.dp,
            iconSize = 36.dp,
            cornerRadius = 22.dp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(
                if (isSearchResult) {
                    R.string.move_history_search_empty_title
                } else {
                    R.string.move_history_empty_title
                }
            ),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (isSearchResult) {
                    R.string.move_history_search_empty_body
                } else {
                    R.string.move_history_empty_body
                }
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatTimeOnly(epochMillis: Long): String {
    val time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalTime()
    return time.format(DateTimeFormatter.ofPattern("HH:mm"))
}

private fun formatDateTime(epochMillis: Long): String {
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
    return dateTime.format(
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(Locale.getDefault())
    )
}
