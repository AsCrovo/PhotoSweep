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

import android.annotation.SuppressLint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cleansweep.R
import com.cleansweep.data.repository.SummaryViewMode
import com.cleansweep.ui.components.ColoredIconBadge
import com.cleansweep.ui.components.FastScrollbar
import com.cleansweep.ui.components.SheetItemCard
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import com.cleansweep.util.rememberIsUsingGestureNavigation
import kotlin.math.ceil

/**
 * Media paths that must keep their "NEW" marker inside the summary.
 *
 * Passed down through the composition instead of through five nested call sites: the summary sheet
 * has one flag to know and every card in it needs the same answer.
 */
val LocalNewExternalPaths = compositionLocalOf<Set<String>> { emptySet() }

/**
 * The review sheet of a sorting session.
 *
 * Every queued photo can be acted on directly from here instead of only being applied (or reverted)
 * as part of the whole batch: [onApplySingleChange] hands one row to the same pipeline the batch
 * uses, [onChangePendingAction] swaps the queued decision without touching any file, and
 * [onJumpToChange] brings the photo back in front of the user. That turns the sheet from a final
 * confirmation dialog into the review step it looks like.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummarySheet(
    pendingChanges: List<PendingChange>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    isApplyingChanges: Boolean,
    folderIdNameMap: Map<String, String>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onResetChanges: () -> Unit,
    onRevertChange: (PendingChange) -> Unit,
    viewMode: SummaryViewMode = SummaryViewMode.LIST,
    onToggleViewMode: () -> Unit = {},
    applyChangesButtonLabel: String = stringResource(R.string.apply_changes_button),
    cancelChangesButtonLabel: String = stringResource(R.string.cancel),
    sheetScrollState: LazyListState = rememberLazyListState(),
    isMaximized: Boolean = false,
    newExternalPaths: Set<String> = emptySet(),
    onDynamicHeightChange: (Boolean) -> Unit = {},
    onApplySingleChange: (PendingChange) -> Unit = {},
    onChangePendingAction: (PendingChange, SwiperAction?) -> Unit = { _, _ -> },
    onJumpToChange: (PendingChange) -> Unit = {},
    actionMenuPath: String? = null,
    onShowActionMenu: (String) -> Unit = {},
    onDismissActionMenu: () -> Unit = {}
) {
    var showConfirmDialog by remember { mutableStateOf(false) }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(stringResource(R.string.confirm_changes_title)) },
            text = { Text(stringResource(R.string.confirm_changes_body)) },
            confirmButton = {
                Button(onClick = {
                    showConfirmDialog = false
                    onConfirm()
                }) {
                    Text(applyChangesButtonLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text(cancelChangesButtonLabel)
                }
            }
        )
    }

    CompositionLocalProvider(LocalNewExternalPaths provides newExternalPaths) {
        SummarySheetContent(
            pendingChanges = pendingChanges,
            toDelete = toDelete,
            toKeep = toKeep,
            toConvert = toConvert,
            groupedMoves = groupedMoves,
            isApplyingChanges = isApplyingChanges,
            folderIdNameMap = folderIdNameMap,
            viewMode = viewMode,
            onToggleViewMode = onToggleViewMode,
            onDismiss = onDismiss,
            onConfirm = {
                if (pendingChanges.isNotEmpty()) {
                    showConfirmDialog = true
                }
            },
            onResetChanges = onResetChanges,
            onRevertChange = onRevertChange,
            applyChangesButtonLabel = applyChangesButtonLabel,
            cancelChangesButtonLabel = cancelChangesButtonLabel,
            sheetScrollState = sheetScrollState,
            isMaximized = isMaximized,
            onDynamicHeightChange = onDynamicHeightChange,
            onApplySingleChange = onApplySingleChange,
            onChangePendingAction = onChangePendingAction,
            onJumpToChange = onJumpToChange,
            actionMenuPath = actionMenuPath,
            onShowActionMenu = onShowActionMenu,
            onDismissActionMenu = onDismissActionMenu
        )
    }
}

@Composable
private fun RevertableSheetItemCard(
    change: PendingChange,
    viewMode: SummaryViewMode,
    actionsEnabled: Boolean = true,
    onRevert: () -> Unit,
    onOpenMenu: (() -> Unit)? = null
) {
    val newExternalPaths = LocalNewExternalPaths.current
    Box(
        modifier = if (onOpenMenu != null && actionsEnabled) {
            Modifier.clickable(onClick = onOpenMenu)
        } else {
            Modifier
        }
    ) {
        SheetItemCard(
            item = change.item,
            viewMode = viewMode,
            modifier = Modifier.fillMaxWidth(),
            isNewExternal = change.item.id in newExternalPaths
        )
        IconButton(
            onClick = onRevert,
            enabled = actionsEnabled,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                .size(24.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Restore,
                contentDescription = stringResource(R.string.undo_last_action),
                tint = Color.White,
                modifier = Modifier.padding(4.dp)
            )
        }
    }
}

private const val LIST_MODE_THRESHOLD = 8
private const val GRID_MODE_THRESHOLD = 8
private const val COMPACT_MODE_THRESHOLD = 9

@Composable
private fun calculateRowCount(
    viewMode: SummaryViewMode,
    pendingChanges: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>
): Int {
    var rowCount: Double = 0.0

    if (groupedMoves.isNotEmpty()) rowCount += groupedMoves.size * 0.5
    if (toDelete.isNotEmpty()) rowCount += 0.5
    if (toKeep.isNotEmpty()) rowCount += 0.5
    if (toConvert.isNotEmpty()) rowCount += 0.5

    when (viewMode) {
        SummaryViewMode.LIST -> {
            rowCount += pendingChanges.size
        }
        SummaryViewMode.GRID -> {
            val columns = 4.0
            groupedMoves.forEach { (_, changes) -> rowCount += ceil(changes.size / columns) }
            rowCount += ceil(toDelete.size / columns)
            rowCount += ceil(toKeep.size / columns)
            rowCount += ceil(toConvert.size / columns)
        }
        SummaryViewMode.COMPACT -> {
            val columns = 8.0
            groupedMoves.forEach { (_, changes) -> rowCount += ceil(changes.size / columns) }
            rowCount += ceil(toDelete.size / columns)
            rowCount += ceil(toKeep.size / columns)
            rowCount += ceil(toConvert.size / columns)
        }
    }
    return ceil(rowCount).toInt()
}


@SuppressLint("ConfigurationScreenWidthHeight")
@Composable
private fun SummarySheetContent(
    pendingChanges: List<PendingChange>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    isApplyingChanges: Boolean,
    folderIdNameMap: Map<String, String>,
    viewMode: SummaryViewMode,
    onToggleViewMode: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onResetChanges: () -> Unit,
    onRevertChange: (PendingChange) -> Unit,
    applyChangesButtonLabel: String,
    cancelChangesButtonLabel: String,
    sheetScrollState: LazyListState,
    isMaximized: Boolean,
    onDynamicHeightChange: (Boolean) -> Unit,
    onApplySingleChange: (PendingChange) -> Unit,
    onChangePendingAction: (PendingChange, SwiperAction?) -> Unit,
    onJumpToChange: (PendingChange) -> Unit,
    actionMenuPath: String?,
    onShowActionMenu: (String) -> Unit,
    onDismissActionMenu: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val screenHeight = configuration.screenHeightDp.dp
    val isGestureMode = rememberIsUsingGestureNavigation()

    val threshold = when (viewMode) {
        SummaryViewMode.LIST -> LIST_MODE_THRESHOLD
        SummaryViewMode.GRID -> GRID_MODE_THRESHOLD
        SummaryViewMode.COMPACT -> COMPACT_MODE_THRESHOLD
    }

    val totalRowCount = calculateRowCount(
        viewMode = viewMode,
        pendingChanges = pendingChanges,
        groupedMoves = groupedMoves,
        toDelete = toDelete,
        toKeep = toKeep,
        toConvert = toConvert
    )

    val shouldMaximize = isMaximized && totalRowCount > threshold

    LaunchedEffect(shouldMaximize) {
        onDynamicHeightChange(shouldMaximize)
    }

    val containerModifier = if (shouldMaximize) {
        Modifier.fillMaxSize().padding(top = 8.dp)
    } else {
        Modifier.fillMaxWidth().wrapContentHeight().padding(top = 8.dp)
    }

    val actionsEnabled = !isApplyingChanges
    val semantics = MaterialTheme.semanticColors
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val totalMoves = remember(groupedMoves) { groupedMoves.sumOf { it.second.size } }

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.summary_title_format, pendingChanges.size),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = onToggleViewMode,
                shape = CircleShape,
                color = if (isAmoled) semantics.amoledElevatedPill else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                border = cardHairlineBorder()
            ) {
                Box(
                    modifier = Modifier.size(38.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (viewMode) {
                            SummaryViewMode.LIST -> Icons.AutoMirrored.Filled.List
                            SummaryViewMode.GRID -> Icons.Default.GridView
                            SummaryViewMode.COMPACT -> Icons.Default.Apps
                        },
                        contentDescription = stringResource(R.string.toggle_view_mode),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Color-coded semantic summary cards with tabular numbers
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummarySemanticStatCard(
                label = stringResource(R.string.summary_stat_keep),
                count = toKeep.size,
                icon = Icons.Default.Check,
                accentColor = semantics.keep,
                containerColor = semantics.keepContainer,
                contentColor = semantics.onKeepContainer,
                modifier = Modifier.weight(1f)
            )
            SummarySemanticStatCard(
                label = stringResource(R.string.summary_stat_move),
                count = totalMoves,
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                accentColor = semantics.move,
                containerColor = semantics.moveContainer,
                contentColor = semantics.onMoveContainer,
                modifier = Modifier.weight(1f)
            )
            SummarySemanticStatCard(
                label = stringResource(R.string.summary_stat_delete),
                count = toDelete.size,
                icon = Icons.Default.Delete,
                accentColor = semantics.delete,
                containerColor = semantics.deleteContainer,
                contentColor = semantics.onDeleteContainer,
                modifier = Modifier.weight(1f)
            )
            if (toConvert.isNotEmpty()) {
                SummarySemanticStatCard(
                    label = stringResource(R.string.summary_stat_convert),
                    count = toConvert.size,
                    icon = Icons.Default.Image,
                    accentColor = semantics.warning,
                    containerColor = semantics.warningContainer,
                    contentColor = semantics.onWarningContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Box(
            modifier = if (shouldMaximize) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = screenHeight * 0.65f)
                    .wrapContentHeight(Alignment.Top)
            }
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = sheetScrollState,
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                groupedMoves.forEach { (folderId, changesInGroup) ->
                    val groupKey = "move_$folderId"
                    item(key = "header_$groupKey") {
                        val folderName = folderIdNameMap[folderId] ?: folderId.substringAfterLast('/')
                        CategoryHeader(title = stringResource(R.string.move_to_folder_header, folderName, changesInGroup.size), icon = Icons.AutoMirrored.Filled.DriveFileMove, iconTint = MaterialTheme.colorScheme.primary)
                    }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(changesInGroup, key = { "${groupKey}_${it.item.id}" }) { change ->
                            MediaItemRow(
                                change = change,
                                subtitle = null,
                                isMenuOpen = actionMenuPath == change.item.id,
                                actionsEnabled = actionsEnabled,
                                onRevert = { onRevertChange(change) },
                                onApplyNow = { onApplySingleChange(change) },
                                onJump = { onJumpToChange(change) },
                                onChangeAction = { newAction -> onChangePendingAction(change, newAction) },
                                onOpenMenu = { onShowActionMenu(change.item.id) },
                                onDismissMenu = onDismissActionMenu
                            )
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(changesInGroup.chunked(columns), key = { row -> "${groupKey}_rows_" + row.joinToString("|") { it.item.id } }) { row ->
                            SummaryGridRow(
                                row = row,
                                columns = columns,
                                viewMode = viewMode,
                                actionsEnabled = actionsEnabled,
                                onRevert = onRevertChange,
                                onChangeAction = onChangePendingAction,
                                actionMenuPath = actionMenuPath,
                                onDismissActionMenu = onDismissActionMenu,
                                onOpenMenu = { onShowActionMenu(it) }
                            )
                        }
                    }
                }

                if (toConvert.isNotEmpty()) {
                    item(key = "header_convert") { CategoryHeader(title = stringResource(R.string.convert_to_image_header, toConvert.size), icon = Icons.Default.Image, iconTint = MaterialTheme.colorScheme.tertiary) }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(toConvert, key = { "convert_${it.item.id}" }) { change ->
                            MediaItemRow(
                                change = change,
                                subtitle = null,
                                isMenuOpen = actionMenuPath == change.item.id,
                                actionsEnabled = actionsEnabled,
                                onRevert = { onRevertChange(change) },
                                onApplyNow = { onApplySingleChange(change) },
                                onJump = { onJumpToChange(change) },
                                onChangeAction = { newAction -> onChangePendingAction(change, newAction) },
                                onOpenMenu = { onShowActionMenu(change.item.id) },
                                onDismissMenu = onDismissActionMenu
                            )
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(toConvert.chunked(columns), key = { row -> "convert_rows_" + row.joinToString("|") { it.item.id } }) { row ->
                            SummaryGridRow(
                                row = row,
                                columns = columns,
                                viewMode = viewMode,
                                actionsEnabled = actionsEnabled,
                                onRevert = onRevertChange,
                                onChangeAction = onChangePendingAction,
                                actionMenuPath = actionMenuPath,
                                onDismissActionMenu = onDismissActionMenu,
                                onOpenMenu = { onShowActionMenu(it) }
                            )
                        }
                    }
                }

                if (toDelete.isNotEmpty()) {
                    item(key = "header_delete") { CategoryHeader(title = stringResource(R.string.delete_header, toDelete.size), icon = Icons.Default.Delete, iconTint = MaterialTheme.colorScheme.error) }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(toDelete, key = { "delete_${it.item.id}" }) { change ->
                            MediaItemRow(
                                change = change,
                                subtitle = null,
                                isMenuOpen = actionMenuPath == change.item.id,
                                actionsEnabled = actionsEnabled,
                                onRevert = { onRevertChange(change) },
                                onApplyNow = { onApplySingleChange(change) },
                                onJump = { onJumpToChange(change) },
                                onChangeAction = { newAction -> onChangePendingAction(change, newAction) },
                                onOpenMenu = { onShowActionMenu(change.item.id) },
                                onDismissMenu = onDismissActionMenu
                            )
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(toDelete.chunked(columns), key = { row -> "delete_rows_" + row.joinToString("|") { it.item.id } }) { row ->
                            SummaryGridRow(
                                row = row,
                                columns = columns,
                                viewMode = viewMode,
                                actionsEnabled = actionsEnabled,
                                onRevert = onRevertChange,
                                onChangeAction = onChangePendingAction,
                                actionMenuPath = actionMenuPath,
                                onDismissActionMenu = onDismissActionMenu,
                                onOpenMenu = { onShowActionMenu(it) }
                            )
                        }
                    }
                }

                if (toKeep.isNotEmpty()) {
                    item(key = "header_keep") { CategoryHeader(title = stringResource(R.string.keep_header, toKeep.size), icon = Icons.Default.Check, iconTint = MaterialTheme.colorScheme.secondary) }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(toKeep, key = { "keep_${it.item.id}" }) { change ->
                            MediaItemRow(
                                change = change,
                                subtitle = stringResource(R.string.current_path_prefix, change.item.bucketName),
                                isMenuOpen = actionMenuPath == change.item.id,
                                actionsEnabled = actionsEnabled,
                                onRevert = { onRevertChange(change) },
                                onApplyNow = { onApplySingleChange(change) },
                                onJump = { onJumpToChange(change) },
                                onChangeAction = { newAction -> onChangePendingAction(change, newAction) },
                                onOpenMenu = { onShowActionMenu(change.item.id) },
                                onDismissMenu = onDismissActionMenu
                            )
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(toKeep.chunked(columns), key = { row -> "keep_rows_" + row.joinToString("|") { it.item.id } }) { row ->
                            SummaryGridRow(
                                row = row,
                                columns = columns,
                                viewMode = viewMode,
                                actionsEnabled = actionsEnabled,
                                onRevert = onRevertChange,
                                onChangeAction = onChangePendingAction,
                                actionMenuPath = actionMenuPath,
                                onDismissActionMenu = onDismissActionMenu,
                                onOpenMenu = { onShowActionMenu(it) }
                            )
                        }
                    }
                }
            }
            FastScrollbar(
                state = sheetScrollState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = if (isGestureMode) 8.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onResetChanges(); onDismiss() },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(cancelChangesButtonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val confirmEnabled = !isApplyingChanges && pendingChanges.isNotEmpty()
            val ctaBrush = Brush.horizontalGradient(
                colors = if (confirmEnabled) {
                    listOf(MaterialTheme.colorScheme.primary, semantics.accentCyan)
                } else {
                    listOf(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            )
            Surface(
                onClick = onConfirm,
                enabled = confirmEnabled,
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = if (confirmEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                shadowElevation = if (confirmEnabled && !isAmoled) 4.dp else 0.dp,
                modifier = Modifier
                    .weight(1.2f)
                    .height(48.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ctaBrush)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isApplyingChanges) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = applyChangesButtonLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * One row of the grid / compact layouts.
 *
 * Tapping a tile opens the per-photo action menu: at four or eight columns there is no room for
 * inline buttons, and a long press would be undiscoverable on a device that mostly receives taps.
 */
@Composable
private fun SummaryGridRow(
    row: List<PendingChange>,
    columns: Int,
    viewMode: SummaryViewMode,
    actionsEnabled: Boolean,
    onRevert: (PendingChange) -> Unit,
    onChangeAction: (PendingChange, SwiperAction?) -> Unit,
    actionMenuPath: String?,
    onDismissActionMenu: () -> Unit,
    onOpenMenu: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (i in 0 until columns) {
            val change = row.getOrNull(i)
            if (change != null) {
                Box(modifier = Modifier.weight(1f)) {
                    RevertableSheetItemCard(
                        change = change,
                        viewMode = viewMode,
                        actionsEnabled = actionsEnabled,
                        onRevert = { onRevert(change) },
                        onOpenMenu = { onOpenMenu(change.item.id) }
                    )
                    // The action menu the list layout mounts next to its overflow button. Without
                    // it a tap on a grid/compact tile set `summaryActionMenuPath` but nothing ever
                    // rendered the menu, so the tap looked like it did nothing at all.
                    Box(
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        PendingChangeActionMenu(
                            change = change,
                            expanded = actionMenuPath == change.item.id,
                            onDismiss = onDismissActionMenu,
                            onChangeAction = { newAction -> onChangeAction(change, newAction) }
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SummarySemanticStatCard(
    label: String,
    count: Int,
    icon: ImageVector,
    accentColor: Color,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = containerColor.copy(alpha = if (count > 0) 0.92f else 0.45f),
        contentColor = contentColor,
        border = BorderStroke(
            width = 0.85.dp,
            color = accentColor.copy(alpha = if (count > 0) 0.34f else 0.16f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryHeader(title: String, icon: ImageVector, iconTint: Color) {
    Column {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColoredIconBadge(
                icon = icon,
                tint = iconTint,
                size = 32.dp,
                iconSize = 17.dp,
                cornerRadius = 10.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * A single queued change, with the three things a reviewer wants at that row.
 *
 * "Show photo" jumps back into the swiper, "apply now" runs the shared apply pipeline for this one
 * item only, and the overflow menu swaps the queued decision (keep <-> delete, or convert + delete
 * for a queued video conversion) without any file operation. Reverting stays on the thumbnail badge
 * because that is where the user already knows it from.
 */
@Composable
private fun MediaItemRow(
    change: PendingChange,
    subtitle: String? = null,
    isMenuOpen: Boolean = false,
    actionsEnabled: Boolean = true,
    onRevert: () -> Unit,
    onApplyNow: () -> Unit,
    onJump: () -> Unit,
    onChangeAction: (SwiperAction?) -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit
) {
    val isNewExternal = change.item.id in LocalNewExternalPaths.current
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val rowAccent = when (change.category) {
        PendingChangeCategory.KEEP -> semantics.keep
        PendingChangeCategory.DELETE, PendingChangeCategory.CONVERT_AND_DELETE -> semantics.delete
        PendingChangeCategory.MOVE -> semantics.move
        PendingChangeCategory.CONVERT -> semantics.warning
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isAmoled) semantics.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.85.dp, rowAccent.copy(alpha = 0.22f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                SheetItemCard(
                    item = change.item,
                    viewMode = SummaryViewMode.LIST,
                    isNewExternal = isNewExternal
                )
                IconButton(
                    onClick = onRevert,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        .size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = stringResource(R.string.undo_last_action),
                        tint = Color.White,
                        modifier = Modifier.padding(3.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = change.item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onJump, enabled = actionsEnabled, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = stringResource(R.string.summary_action_jump),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onApplyNow, enabled = actionsEnabled, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = stringResource(R.string.summary_action_apply_now),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Box {
                IconButton(onClick = onOpenMenu, enabled = actionsEnabled, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.summary_item_actions),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                PendingChangeActionMenu(
                    change = change,
                    expanded = isMenuOpen,
                    onDismiss = onDismissMenu,
                    onChangeAction = onChangeAction
                )
            }
        }
    }
}

/**
 * The "change my mind about this row" menu: keep <-> delete, plus convert-then-delete for videos.
 *
 * Every entry only rewrites the queued decision (see [SwiperViewModel.updatePendingChangeAction]),
 * so nothing on disk moves until the user applies. The entry that matches the current action is
 * omitted instead of shown disabled.
 */
@Composable
private fun PendingChangeActionMenu(
    change: PendingChange,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onChangeAction: (SwiperAction?) -> Unit
) {
    val currentAction = change.action
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (currentAction !is SwiperAction.Keep) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.summary_action_keep)) },
                leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
                onClick = {
                    onChangeAction(SwiperAction.Keep(change.item))
                    onDismiss()
                }
            )
        }
        if (currentAction !is SwiperAction.Delete) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.summary_action_delete)) },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    onChangeAction(SwiperAction.Delete(change.item))
                    onDismiss()
                }
            )
        }
        if (currentAction is SwiperAction.Screenshot) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.summary_action_convert_and_delete)) },
                leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                onClick = {
                    onChangeAction(
                        SwiperAction.ScreenshotAndDelete(
                            change.item,
                            currentAction.timestampMicros
                        )
                    )
                    onDismiss()
                }
            )
        }
    }
}
