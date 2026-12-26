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

package com.cleansweep.ui.screens.trash

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.domain.trash.TrashPathHelper
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.ColoredIconBadge
import com.cleansweep.ui.components.SemanticTagPill
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import java.io.File

/**
 * The in-app recycle bin.
 *
 * Everything here is restorable for 30 days: the header states how many photos are waiting, how
 * much room they take and when they vanish; the grid lets the user pick one, several or all of
 * them; and the bottom bar offers the only two outcomes - put them back, or really delete them.
 *
 * Taps follow gallery convention: a tap opens the photo full screen, a long press starts a
 * selection (and buzzes once, so the mode change is felt without looking). Back always undoes the
 * most recent layer - preview, then selection, then the page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    onNavigateUp: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    val restoredMessage = stringResource(R.string.trash_restored_toast)
    val restoreFailedMessage = stringResource(R.string.trash_restore_failed_toast)
    val deletedMessage = stringResource(R.string.trash_deleted_toast)
    val emptiedMessage = stringResource(R.string.trash_emptied_toast)
    val partialMessage = stringResource(R.string.trash_partial_toast)

    // Feedback is a typed event, so the sentence can be phrased for the exact outcome.
    LaunchedEffect(uiState.feedback) {
        val feedback = uiState.feedback ?: return@LaunchedEffect
        val message = when (feedback) {
            is TrashFeedback.Restored -> if (feedback.failed == 0) {
                restoredMessage
            } else {
                partialMessage.format(feedback.succeeded, feedback.failed)
            }
            is TrashFeedback.Deleted -> if (feedback.failed == 0) deletedMessage else partialMessage.format(
                feedback.succeeded,
                feedback.failed
            )
            is TrashFeedback.Emptied -> if (feedback.failed == 0) emptiedMessage else partialMessage.format(
                feedback.succeeded,
                feedback.failed
            )
            TrashFeedback.RestoreFailed -> restoreFailedMessage
        }
        snackbarHostState.showSnackbar(message)
        viewModel.feedbackShown()
    }

    // Back peels one layer at a time: preview first, then multi-select, and only then the page.
    // Without this a back press would leave the bin entirely, losing the selection the user built.
    BackHandler(enabled = uiState.isPreviewing || uiState.isSelectionMode) {
        when {
            uiState.isPreviewing -> viewModel.closePreview()
            else -> viewModel.clearSelection()
        }
    }

    AmbientBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (uiState.isSelectionMode) {
                    SelectionTopBar(
                        selectedCount = uiState.selectedIds.size,
                        allSelected = uiState.allSelected,
                        onClose = viewModel::clearSelection,
                        onToggleAll = viewModel::selectAll
                    )
                } else {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent
                        ),
                        title = {
                            Text(
                                text = stringResource(R.string.trash_title),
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
                            if (uiState.items.isNotEmpty()) {
                                IconButton(onClick = viewModel::requestEmptyTrash) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = stringResource(R.string.trash_empty_action)
                                    )
                                }
                            }
                        }
                    )
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                TrashHeader(
                    count = uiState.count,
                    totalBytes = uiState.totalBytes,
                    allSelected = uiState.allSelected,
                    // In selection mode the top bar already owns "select all / deselect all"; two of
                    // them on screen would let the user undo their own tap twice over.
                    showSelectAll = !uiState.isSelectionMode,
                    onSelectAll = viewModel::selectAll
                )

                if (uiState.isEmpty) {
                    EmptyTrashState(modifier = Modifier.fillMaxSize(), deleteMode = uiState.deleteMode)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 108.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = if (uiState.isSelectionMode) 16.dp else 20.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        // weight, not fillMaxSize: the selection bar below must keep its room.
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        items(uiState.items, key = { it.id }) { row ->
                            TrashGridItem(
                                row = row,
                                isSelected = uiState.selectedIds.contains(row.id),
                                onClick = { viewModel.onItemTapped(row.id) },
                                onLongClick = {
                                    // The mode change is invisible while the eye is on the photo, so
                                    // the long press has to be felt as well as seen.
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.enterSelection(row.id)
                                }
                            )
                        }
                    }
                }

                if (uiState.isSelectionMode) {
                    SelectionActionBar(
                        selectedCount = uiState.selectedIds.size,
                        onRestore = viewModel::restoreSelected,
                        onDelete = viewModel::requestDeleteSelected,
                        onClear = viewModel::clearSelection
                    )
                }
            }
        }
    }

    uiState.previewItem?.let { row ->
        TrashPreviewDialog(
            row = row,
            onDismiss = viewModel::closePreview,
            onRestore = { viewModel.restoreSingle(row.id) },
            onDelete = { viewModel.requestDeleteSingle(row) }
        )
    }

    if (uiState.showEmptyTrashConfirm) {
        AppDialog(
            onDismissRequest = viewModel::dismissEmptyTrashConfirm,
            title = { Text(stringResource(R.string.trash_empty_confirm_title), style = MaterialTheme.typography.headlineSmall) },
            text = { Text(stringResource(R.string.trash_empty_confirm_body)) },
            buttons = {
                TextButton(onClick = viewModel::dismissEmptyTrashConfirm) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(onClick = viewModel::confirmEmptyTrash) {
                    Text(stringResource(R.string.trash_delete_forever), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (uiState.showDeleteConfirm) {
        AppDialog(
            onDismissRequest = viewModel::dismissDeleteConfirm,
            title = { Text(stringResource(R.string.trash_delete_confirm_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                // One photo reads as a sentence, several read as a count: the preview deletes a
                // single row, the selection bar deletes a set, and both share this dialog.
                Text(
                    if (uiState.pendingDeleteCount <= 1 && uiState.pendingDeleteFromPreview) {
                        stringResource(R.string.trash_delete_confirm_single_body)
                    } else {
                        pluralStringResource(
                            R.plurals.trash_delete_confirm_body,
                            uiState.pendingDeleteCount,
                            uiState.pendingDeleteCount
                        )
                    }
                )
            },
            buttons = {
                TextButton(onClick = viewModel::dismissDeleteConfirm) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(onClick = viewModel::confirmDeleteSelected) {
                    Text(stringResource(R.string.trash_delete_forever), color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

/** The multi-select top bar: close, count, select-all toggle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = pluralStringResource(R.plurals.trash_selected_count, selectedCount, selectedCount),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.trash_clear_selection)
                )
            }
        },
        actions = {
            TextButton(onClick = onToggleAll) {
                Text(
                    text = if (allSelected) {
                        stringResource(R.string.trash_deselect_all)
                    } else {
                        stringResource(R.string.select_all)
                    },
                    maxLines = 1
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
    )
}

/**
 * Full-screen-ish preview of one trashed photo.
 *
 * Uses its own [Dialog] instead of [AppDialog] because the image needs the full width; the photo is
 * shown with [ContentScale.Fit] so nothing is cropped, and underneath it sits everything the user
 * needs to decide: where it came from, how big it is, how long it still has, and the two actions.
 */
@Composable
private fun TrashPreviewDialog(
    row: TrashRowUi,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                // usePlatformDefaultWidth = false hands the dialog the whole window, so the card
                // has to keep clear of the status and navigation bars itself.
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // The whole card scrolls: on a short screen the meta block is what gives way, never
            // the image, and the two actions stay reachable either way.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // Image / video area: the close button floats over it, the media stays uncropped.
                val context = LocalContext.current
                var isPlayingVideo by remember(row.id) { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .background(Color.Black)
                ) {
                    if (row.isVideo && isPlayingVideo) {
                        val player = remember(row.trashPath) {
                            ExoPlayer.Builder(context).build().apply {
                                repeatMode = Player.REPEAT_MODE_ALL
                                setMediaItem(ExoMediaItem.fromUri(android.net.Uri.fromFile(File(row.trashPath))))
                                prepare()
                                playWhenReady = true
                            }
                        }
                        DisposableEffect(player) {
                            onDispose { player.release() }
                        }
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    this.player = player
                                    useController = true
                                }
                            },
                            update = { view -> view.player = player },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(File(row.trashPath))
                                .crossfade(true)
                                .build(),
                            contentDescription = row.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (row.isVideo) {
                            IconButton(
                                onClick = { isPlayingVideo = true },
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(56.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.trash_video_play_desc),
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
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
                        text = row.displayName,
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
                            PreviewMetaLine(
                                label = stringResource(R.string.trash_preview_album),
                                value = row.albumName.ifBlank { stringResource(R.string.trash_preview_album_unknown) }
                            )
                            PreviewMetaLine(
                                label = stringResource(R.string.trash_preview_original_path),
                                value = row.originalPath
                            )
                            PreviewMetaLine(
                                label = stringResource(R.string.trash_preview_size),
                                value = row.formattedSize
                            )
                            PreviewMetaLine(
                                label = stringResource(R.string.trash_preview_retention),
                                value = if (row.expiresToday) {
                                    stringResource(R.string.trash_expires_today)
                                } else {
                                    pluralStringResource(
                                        R.plurals.trash_expires_in_days,
                                        row.remainingDays,
                                        row.remainingDays
                                    )
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onRestore,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.trash_restore_action),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onDelete,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(
                                Icons.Default.DeleteForever,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.trash_delete_forever),
                                maxLines = 1,
                                softWrap = false,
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

/** One `label / value` row of the preview; the value wraps instead of being cut. */
@Composable
private fun PreviewMetaLine(label: String, value: String) {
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
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Hero summary card for the in-app recycle bin: item count, recoverable space & retention policy. */
@Composable
private fun TrashHeader(
    count: Int,
    totalBytes: Long,
    allSelected: Boolean,
    showSelectAll: Boolean = true,
    onSelectAll: () -> Unit
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val heroBrush = if (isAmoled) {
        Brush.linearGradient(colors = listOf(Color(0xFF140D08), Color.Black))
    } else {
        Brush.linearGradient(
            colors = listOf(
                semantics.warningContainer.copy(alpha = 0.62f),
                MaterialTheme.colorScheme.surfaceContainerLow,
                semantics.deleteContainer.copy(alpha = 0.35f)
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = cardHairlineBorder(emphasized = count > 0, accentColor = semantics.warning),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColoredIconBadge(
                icon = Icons.Default.AutoDelete,
                tint = semantics.warning,
                size = 44.dp,
                iconSize = 22.dp,
                cornerRadius = 14.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pluralStringResource(R.plurals.trash_summary_count, count, count),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SemanticTagPill(
                        text = TrashPathHelper.formatSize(totalBytes),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    SemanticTagPill(
                        text = stringResource(R.string.trash_policy_pill),
                        containerColor = semantics.warningContainer,
                        contentColor = semantics.onWarningContainer
                    )
                }
            }
            if (count > 0 && showSelectAll) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onSelectAll,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (allSelected) {
                            stringResource(R.string.trash_deselect_all)
                        } else {
                            stringResource(R.string.select_all)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TrashGridItem(
    row: TrashRowUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 0.95f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "trashItemScale"
    )
    val retentionText = if (row.expiresToday) {
        stringResource(R.string.trash_expires_today)
    } else {
        pluralStringResource(
            R.plurals.trash_expires_in_days,
            row.remainingDays,
            row.remainingDays
        )
    }
    val urgentExpiry = row.expiresToday || row.remainingDays <= 3

    Card(
        shape = shape,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 0.85.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isAmoled) 0.55f else 0.42f)
            }
        ),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isAmoled) 0.35f else 0.92f)
                isAmoled -> MaterialTheme.semanticColors.amoledCardMuted
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            // Tap opens the photo, long press selects it - the same vocabulary as the gallery the
            // user came from, so nobody ticks a photo by accident while trying to look at it.
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                // The file lives in the hidden bin, so Coil must load it straight from disk.
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(File(row.trashPath))
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (row.isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp)
                            .background(Color.Black.copy(alpha = 0.54f), CircleShape)
                            .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                // Frosted remaining-days overlay badge on bottom-left
                Surface(
                    shape = CircleShape,
                    color = if (urgentExpiry) {
                        semantics.delete.copy(alpha = 0.88f)
                    } else {
                        Color.Black.copy(alpha = 0.58f)
                    },
                    contentColor = Color.White,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.24f)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = retentionText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = row.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (row.albumName.isNotBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = row.albumName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Restore / permanent delete for the current selection. */
@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit
) {
    val barShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Surface(
        shape = barShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onClear,
                    shape = CircleShape
                ) {
                    Text(stringResource(R.string.trash_clear_selection))
                }
                Spacer(modifier = Modifier.weight(1f))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.trash_selected_count, selectedCount, selectedCount),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            // Two equal halves: the labels are long in Chinese, so neither may wrap.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRestore,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.trash_restore_action),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onDelete,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.trash_delete_forever),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyTrashState(modifier: Modifier = Modifier, deleteMode: DeleteMode = DeleteMode.APP_TRASH) {
    Box(
        modifier = modifier.padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.trash_empty_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.trash_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            // Fix 1(d): with the system bin or permanent deletion the app bin is *supposed* to be
            // empty, so say why instead of letting the page look broken.
            val modeHint = when (deleteMode) {
                DeleteMode.SYSTEM_TRASH -> R.string.trash_empty_mode_system
                DeleteMode.PERMANENT -> R.string.trash_empty_mode_permanent
                DeleteMode.APP_TRASH -> null
            }
            if (modeHint != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(modeHint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }
    }
}
