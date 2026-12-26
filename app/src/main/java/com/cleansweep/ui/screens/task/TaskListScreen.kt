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

package com.cleansweep.ui.screens.task

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleansweep.R
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.BrandAppIcon
import com.cleansweep.ui.components.ColoredIconBadge
import com.cleansweep.ui.components.GradientProgressBar
import com.cleansweep.ui.components.SemanticTagPill
import com.cleansweep.ui.components.SourceAlbumManagerHost
import com.cleansweep.ui.components.TargetAlbumManagerHost
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.components.sortOrderLabelRes
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Main entry surface after onboarding and permissions: the list of every organize task.
 *
 * A card is the whole mental model of a task - which albums it covers, how they are ordered,
 * how far the user got and when they last worked on it - and tapping it drops straight back
 * into the swiper at the exact photo they left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    onOpenTask: (Long) -> Unit,
    onCreateTask: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTrash: () -> Unit = {},
    onNavigateToMoveHistory: () -> Unit = {},
    viewModel: TaskListViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val trashCount by viewModel.trashCount.collectAsStateWithLifecycle()
    var cardMenuForId by remember { mutableStateOf<Long?>(null) }

    // Coming back from the swiper (or from another app) re-checks the counters against the
    // decision table; Room normally pushed the new numbers already, so this is a no-op then.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTaskProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    AmbientBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            BrandAppIcon(size = 30.dp)
                            Text(
                                text = stringResource(R.string.task_list_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    actions = {
                        Surface(
                            shape = CircleShape,
                            color = if (isAmoled) MaterialTheme.semanticColors.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            border = cardHairlineBorder(),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            IconButton(
                                onClick = onNavigateToMoveHistory,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = stringResource(R.string.move_history_title),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isAmoled) MaterialTheme.semanticColors.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            border = cardHairlineBorder(),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            IconButton(
                                onClick = onNavigateToTrash,
                                modifier = Modifier.size(40.dp)
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (trashCount > 0) {
                                            Badge {
                                                Text(
                                                    text = trashCount.toString(),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = stringResource(R.string.trash_title),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isAmoled) MaterialTheme.semanticColors.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            border = cardHairlineBorder(),
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            IconButton(
                                onClick = onNavigateToSettings,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.settings),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = onCreateTask,
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = if (isAmoled) 0.dp else 4.dp,
                        pressedElevation = if (isAmoled) 0.dp else 6.dp
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.task_new_task),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (!uiState.isLoading && (uiState.activeTasks.isNotEmpty() || uiState.finishedTasks.isNotEmpty())) {
                    TaskOverviewHeroCard(
                        activeTasks = uiState.activeTasks,
                        finishedTasks = uiState.finishedTasks,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                SegmentedPillTabs(
                    selectedTab = uiState.selectedTab,
                    activeCount = uiState.activeTasks.size,
                    finishedCount = uiState.finishedTasks.size,
                    onSelectTab = viewModel::selectTab,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                val tasks = uiState.visibleTasks
                when {
                    uiState.isLoading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    tasks.isEmpty() -> EmptyTaskList(
                        isActiveTab = uiState.selectedTab == TaskListTab.ACTIVE,
                        onCreateTask = onCreateTask
                    )

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(tasks, key = { it.taskId }) { card ->
                            TaskCard(
                                card = card,
                                menuExpanded = cardMenuForId == card.taskId,
                                onOpenMenu = { cardMenuForId = card.taskId },
                                onDismissMenu = { cardMenuForId = null },
                                onClick = { onOpenTask(card.taskId) },
                                onContinue = {
                                    cardMenuForId = null
                                    onOpenTask(card.taskId)
                                },
                                onManageTargetAlbums = {
                                    cardMenuForId = null
                                    viewModel.openTargetAlbumManager(card.taskId)
                                },
                                onManageSourceAlbums = {
                                    cardMenuForId = null
                                    viewModel.openSourceAlbumManager(card.taskId)
                                },
                                onRename = {
                                    cardMenuForId = null
                                    viewModel.showRenameDialog(card)
                                },
                                onChangeSort = {
                                    cardMenuForId = null
                                    viewModel.showSortDialog(card)
                                },
                                onReset = {
                                    cardMenuForId = null
                                    viewModel.showResetDialog(card)
                                },
                                onToggleArchive = {
                                    cardMenuForId = null
                                    viewModel.toggleArchive(card)
                                },
                                onDelete = {
                                    cardMenuForId = null
                                    viewModel.showDeleteDialog(card)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.renameTarget?.let { target ->
        RenameTaskDialog(
            currentTitle = target.title,
            onDismiss = viewModel::dismissRenameDialog,
            onConfirm = { viewModel.renameTask(target.taskId, it) }
        )
    }

    uiState.sortTarget?.let { target ->
        ChangeSortDialog(
            currentOrder = target.sortOrder,
            onDismiss = viewModel::dismissSortDialog,
            onConfirm = { viewModel.changeSortOrder(target.taskId, it) }
        )
    }

    uiState.resetTarget?.let { target ->
        AppDialog(
            onDismissRequest = viewModel::dismissResetDialog,
            title = { Text(stringResource(R.string.task_reset_title), style = MaterialTheme.typography.headlineSmall) },
            text = { Text(stringResource(R.string.task_reset_message, target.title)) },
            buttons = {
                TextButton(onClick = viewModel::dismissResetDialog) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = { viewModel.resetTask(target.taskId, target.totalCount) }) {
                    Text(stringResource(R.string.task_reset_confirm))
                }
            }
        )
    }
    TargetAlbumManagerHost(manager = viewModel.targetAlbumManager)
    SourceAlbumManagerHost(manager = viewModel.sourceAlbumManager)

    uiState.deleteTarget?.let { target ->
        AppDialog(
            onDismissRequest = viewModel::dismissDeleteDialog,
            title = { Text(stringResource(R.string.task_delete_title), style = MaterialTheme.typography.headlineSmall) },
            text = { Text(stringResource(R.string.task_delete_message, target.title)) },
            buttons = {
                TextButton(onClick = viewModel::dismissDeleteDialog) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = { viewModel.deleteTask(target.taskId) }) {
                    Text(stringResource(R.string.task_delete_confirm))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskOverviewHeroCard(
    activeTasks: List<TaskCardUi>,
    finishedTasks: List<TaskCardUi>,
    modifier: Modifier = Modifier
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val allTasks = activeTasks + finishedTasks
    val totalProcessed = allTasks.sumOf { it.processedCount }
    val totalPhotos = allTasks.sumOf { it.totalCount }
    val remainingPhotos = (totalPhotos - totalProcessed).coerceAtLeast(0)
    val pendingConfirmTotal = activeTasks.sumOf { it.pendingCount }
    val overallFraction = if (totalPhotos <= 0) 0f else (totalProcessed.toFloat() / totalPhotos).coerceIn(0f, 1f)
    val animatedOverall by animateFloatAsState(
        targetValue = overallFraction,
        animationSpec = tween(durationMillis = 500),
        label = "heroOverallProgress"
    )
    val percentInt = (overallFraction * 100f).roundToInt()

    val heroShape = RoundedCornerShape(24.dp)
    val heroBrush = if (isAmoled) {
        Brush.linearGradient(
            colors = listOf(semantics.amoledHeroStart, Color.Black)
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.68f),
                MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.52f)
            )
        )
    }

    val ringStart = MaterialTheme.colorScheme.primary
    val ringEnd = semantics.accentCyan
    val trackColor = if (isAmoled) {
        semantics.amoledTrack
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
    }

    Surface(
        modifier = modifier,
        shape = heroShape,
        color = Color.Transparent,
        border = cardHairlineBorder(emphasized = isAmoled, accentColor = MaterialTheme.colorScheme.primary)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(60.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 5.5.dp.toPx()
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    if (animatedOverall > 0f) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(ringStart, ringEnd, ringStart)
                            ),
                            startAngle = -90f,
                            sweepAngle = animatedOverall * 360f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.task_progress_percent, percentInt),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (activeTasks.isEmpty() && finishedTasks.isNotEmpty()) {
                        stringResource(R.string.task_hero_all_done_title)
                    } else {
                        stringResource(R.string.task_hero_active_title)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.task_hero_subtitle,
                        activeTasks.size,
                        totalProcessed,
                        totalPhotos
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (remainingPhotos > 0) {
                        SemanticTagPill(
                            text = stringResource(R.string.task_hero_remaining_count, remainingPhotos),
                            containerColor = semantics.moveContainer,
                            contentColor = semantics.onMoveContainer
                        )
                    }
                    if (pendingConfirmTotal > 0) {
                        SemanticTagPill(
                            text = stringResource(R.string.task_hero_pending_pill, pendingConfirmTotal),
                            icon = Icons.Default.PendingActions,
                            containerColor = semantics.warningContainer,
                            contentColor = semantics.onWarningContainer
                        )
                    }
                    if (finishedTasks.isNotEmpty()) {
                        SemanticTagPill(
                            text = stringResource(R.string.task_hero_completed_pill, finishedTasks.size),
                            icon = Icons.Default.CheckCircle,
                            containerColor = semantics.keepContainer,
                            contentColor = semantics.onKeepContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedPillTabs(
    selectedTab: TaskListTab,
    activeCount: Int,
    finishedCount: Int,
    onSelectTab: (TaskListTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
        border = cardHairlineBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedPillTabItem(
                label = stringResource(R.string.task_tab_active),
                count = activeCount,
                selected = selectedTab == TaskListTab.ACTIVE,
                onClick = { onSelectTab(TaskListTab.ACTIVE) },
                modifier = Modifier.weight(1f)
            )
            SegmentedPillTabItem(
                label = stringResource(R.string.task_tab_finished),
                count = finishedCount,
                selected = selectedTab == TaskListTab.FINISHED,
                onClick = { onSelectTab(TaskListTab.FINISHED) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SegmentedPillTabItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(220),
        label = "tabContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(220),
        label = "tabContent"
    )
    val countContainerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)
        },
        animationSpec = tween(220),
        label = "tabCountContainer"
    )

    Surface(
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = containerColor,
        border = if (selected) {
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        } else {
            null
        },
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (count > 0) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(countContainerColor)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyTaskList(isActiveTab: Boolean, onCreateTask: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.08f),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isActiveTab) {
                    BrandAppIcon(
                        size = 76.dp,
                        cornerRadius = 20.dp,
                        contentDescription = stringResource(R.string.app_name)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .border(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = if (isActiveTab) stringResource(R.string.task_list_empty_title) else stringResource(R.string.task_no_finished),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            if (isActiveTab) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.task_list_empty_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onCreateTask,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.task_list_create_first))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(
    card: TaskCardUi,
    menuExpanded: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onClick: () -> Unit,
    onContinue: () -> Unit,
    onManageTargetAlbums: () -> Unit,
    onManageSourceAlbums: () -> Unit,
    onRename: () -> Unit,
    onChangeSort: () -> Unit,
    onReset: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val cardShape = RoundedCornerShape(22.dp)
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val animatedProgress by animateFloatAsState(
        targetValue = card.progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450),
        label = "taskCardProgress"
    )
    val percentInt = (card.progressFraction.coerceIn(0f, 1f) * 100).roundToInt()

    val badgeIcon = when {
        card.isArchived -> Icons.Default.Archive
        card.isCompleted -> Icons.Default.CheckCircle
        card.hasPendingWork -> Icons.Default.PendingActions
        else -> Icons.Default.PhotoLibrary
    }
    val badgeTint = when {
        card.isArchived -> MaterialTheme.colorScheme.secondary
        card.isCompleted -> semantics.keep
        card.hasPendingWork -> semantics.warning
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        onClick = onClick,
        shape = cardShape,
        border = cardHairlineBorder(
            emphasized = card.hasPendingWork && !card.isArchived,
            accentColor = semantics.warning
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isAmoled) semantics.amoledCardMuted else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColoredIconBadge(
                    icon = badgeIcon,
                    tint = badgeTint,
                    size = 40.dp,
                    iconSize = 20.dp,
                    cornerRadius = 13.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(stringResource(R.string.task_album_count, card.albumCount))
                            append(" · ")
                            append(stringResource(sortOrderLabelRes(card.sortOrder)))
                            if (card.targetAlbumCount > 0) {
                                append(" · ")
                                append(
                                    stringResource(
                                        R.string.task_target_album_count,
                                        card.targetAlbumCount
                                    )
                                )
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (card.isArchived) {
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPill(
                        text = stringResource(R.string.task_status_archived),
                        icon = Icons.Default.Archive,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                } else if (card.isCompleted) {
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPill(
                        text = stringResource(R.string.task_status_completed),
                        icon = Icons.Default.CheckCircle,
                        containerColor = semantics.keepContainer,
                        contentColor = semantics.onKeepContainer
                    )
                }
                // Plan A-1: a task whose photos are queued but not applied is neither active-looking
                // nor finished. The badge is what stops the card from claiming work is done that the
                // user still has to confirm - and it is suppressed for an archived task, whose pill
                // already occupies this slot.
                if (card.hasPendingWork && !card.isArchived) {
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPill(
                        text = pluralStringResource(
                            R.plurals.task_pending_count_badge,
                            card.pendingCount,
                            card.pendingCount
                        ),
                        icon = Icons.Default.PendingActions,
                        containerColor = semantics.warningContainer,
                        contentColor = semantics.onWarningContainer
                    )
                }
                Box {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.task_more_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AppDropdownMenu(expanded = menuExpanded, onDismissRequest = onDismissMenu) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (card.isCompleted && !card.isArchived) {
                                            R.string.task_action_browse_completed
                                        } else {
                                            R.string.task_action_continue
                                        }
                                    )
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            onClick = onContinue
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.manage_source_albums_title)) },
                            leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null) },
                            onClick = onManageSourceAlbums
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.manage_target_albums_title)) },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                            onClick = onManageTargetAlbums
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_rename)) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = onRename
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_change_sort)) },
                            leadingIcon = { Icon(Icons.Default.Sort, contentDescription = null) },
                            onClick = onChangeSort
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_reset)) },
                            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                            onClick = onReset
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (card.isArchived) R.string.task_action_unarchive else R.string.task_action_archive
                                    )
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (card.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                    contentDescription = null
                                )
                            },
                            onClick = onToggleArchive
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = onDelete
                        )
                    }
                }
            }

            val albumTags = card.albumNames.take(3)
            if (albumTags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    albumTags.forEach { name ->
                        AlbumTag(text = name, showIcon = true)
                    }
                    if (card.albumNames.size > albumTags.size) {
                        AlbumTag(text = "+${card.albumNames.size - albumTags.size}", showIcon = false)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GradientProgressBar(
                    progress = animatedProgress,
                    height = 8.dp,
                    startColor = if (card.isCompleted) semantics.keep else MaterialTheme.colorScheme.primary,
                    endColor = if (card.isCompleted) MaterialTheme.colorScheme.tertiary else semantics.accentCyan,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = if (card.isCompleted) {
                        semantics.keepContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    },
                    contentColor = if (card.isCompleted) {
                        semantics.onKeepContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    border = BorderStroke(
                        0.75.dp,
                        (if (card.isCompleted) semantics.keep else MaterialTheme.colorScheme.primary).copy(alpha = 0.25f)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.task_progress_percent, percentInt),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.task_progress_numbers,
                        card.processedCount,
                        card.totalCount
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (card.updatedAt > 0L) {
                        stringResource(
                            R.string.task_last_opened,
                            relativeTime(card.updatedAt)
                        )
                    } else {
                        stringResource(R.string.task_never_opened)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(0.75.dp, contentColor.copy(alpha = 0.24f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AlbumTag(text: String, showIcon: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            if (showIcon) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RenameTaskDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember(currentTitle) { mutableStateOf(currentTitle) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_rename_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                label = { Text(stringResource(R.string.task_rename_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = { if (title.isNotBlank()) onConfirm(title) },
                enabled = title.isNotBlank()
            ) {
                Text(stringResource(R.string.rename))
            }
        }
    )
}

@Composable
private fun ChangeSortDialog(
    currentOrder: MediaSortOrder,
    onDismiss: () -> Unit,
    onConfirm: (MediaSortOrder) -> Unit
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_action_change_sort), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                MediaSortOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text(stringResource(sortOrderLabelRes(order))) },
                        leadingIcon = {
                            if (order == currentOrder) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        },
                        onClick = { onConfirm(order) }
                    )
                }
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** "just now" / "3 hours ago" / "2 days ago", localized by Android itself. */
@Composable
private fun relativeTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val text = DateUtils.getRelativeTimeSpanString(
        timestamp,
        now,
        TimeUnit.MINUTES.toMillis(1),
        DateUtils.FORMAT_ABBREV_RELATIVE
    )
    return text.toString()
}

/** Keeps the unused-parameter warning away while documenting why LaunchedEffect exists. */
@Composable
private fun KeepAlive(block: () -> Unit) {
    LaunchedEffect(Unit) { block() }
}
