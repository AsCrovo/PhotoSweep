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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleansweep.R
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.sortOrderLabelRes
import java.util.concurrent.TimeUnit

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
    viewModel: TaskListViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val trashCount by viewModel.trashCount.collectAsStateWithLifecycle()
    var cardMenuForId by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.task_list_title)) },
                actions = {
                    IconButton(onClick = onNavigateToTrash) {
                        BadgedBox(
                            badge = {
                                if (trashCount > 0) {
                                    Badge { Text(trashCount.toString()) }
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.trash_title)
                            )
                        }
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreateTask,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.task_new_task))
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = if (uiState.selectedTab == TaskListTab.ACTIVE) 0 else 1) {
                Tab(
                    selected = uiState.selectedTab == TaskListTab.ACTIVE,
                    onClick = { viewModel.selectTab(TaskListTab.ACTIVE) },
                    text = {
                        Text(
                            text = stringResource(R.string.task_tab_active) +
                                if (uiState.activeTasks.isNotEmpty()) " (${uiState.activeTasks.size})" else ""
                        )
                    }
                )
                Tab(
                    selected = uiState.selectedTab == TaskListTab.FINISHED,
                    onClick = { viewModel.selectTab(TaskListTab.FINISHED) },
                    text = {
                        Text(
                            text = stringResource(R.string.task_tab_finished) +
                                if (uiState.finishedTasks.isNotEmpty()) " (${uiState.finishedTasks.size})" else ""
                        )
                    }
                )
            }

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
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp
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

@Composable
private fun EmptyTaskList(isActiveTab: Boolean, onCreateTask: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Sort,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (isActiveTab) stringResource(R.string.task_list_empty_title) else stringResource(R.string.task_no_finished),
                style = MaterialTheme.typography.titleMedium
            )
            if (isActiveTab) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.task_list_empty_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = onCreateTask) {
                    Text(stringResource(R.string.task_list_create_first))
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    card: TaskCardUi,
    menuExpanded: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onClick: () -> Unit,
    onContinue: () -> Unit,
    onRename: () -> Unit,
    onChangeSort: () -> Unit,
    onReset: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(stringResource(R.string.task_album_count, card.albumCount))
                            append(" · ")
                            append(stringResource(sortOrderLabelRes(card.sortOrder)))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (card.isArchived) {
                    StatusPill(text = stringResource(R.string.task_status_archived))
                } else if (card.isCompleted) {
                    StatusPill(text = stringResource(R.string.task_status_completed))
                }
                Box {
                    IconButton(onClick = onOpenMenu) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.task_more_actions)
                        )
                    }
                    AppDropdownMenu(expanded = menuExpanded, onDismissRequest = onDismissMenu) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_continue)) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            onClick = onContinue
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_action_rename)) },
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
                            text = { Text(stringResource(R.string.task_action_delete)) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = onDelete
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val albumTags = card.albumNames.take(3)
            if (albumTags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    albumTags.forEach { name ->
                        AlbumTag(text = name)
                    }
                    if (card.albumNames.size > albumTags.size) {
                        AlbumTag(text = "+${card.albumNames.size - albumTags.size}")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            LinearProgressIndicator(
                progress = { card.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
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
                    style = MaterialTheme.typography.labelSmall,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AlbumTag(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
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
