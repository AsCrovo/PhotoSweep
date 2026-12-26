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

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskStatus
import com.cleansweep.data.media.MediaStoreChangeObserver
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.TaskBucketPathsCodec
import com.cleansweep.data.repository.TrashRepository
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.TaskRepository
import com.cleansweep.domain.task.TaskCompletionPolicy
import com.cleansweep.domain.task.TaskProgressReconciler
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.components.SourceAlbumManager
import com.cleansweep.ui.components.TargetAlbumManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** One row of the to-do list: the persisted task plus everything the card renders. */
data class TaskCardUi(
    val taskId: Long,
    val title: String,
    val albumNames: List<String>,
    val albumCount: Int,
    /** Number of target albums (move destinations) configured for this project. */
    val targetAlbumCount: Int = 0,
    val sortOrder: MediaSortOrder,
    val processedCount: Int,
    val totalCount: Int,
    /**
     * Plan A-1: photos whose swipe is queued but was never applied.
     *
     * Counted separately from [processedCount] on purpose. Before this field existed, an unapplied
     * delete was stored as `DELETE` and counted as done, so a task the user had never confirmed
     * showed "40 / 40 processed" and looked finished.
     */
    val pendingCount: Int = 0,
    val isArchived: Boolean,
    val isCompleted: Boolean,
    val updatedAt: Long
) {
    val progressFraction: Float
        get() = if (totalCount <= 0) 0f else (processedCount.toFloat() / totalCount).coerceIn(0f, 1f)

    /**
     * A task is "done" for grouping purposes as soon as it is completed or archived.
     *
     * `isCompleted` is already reconciled against the pending count (see [hasPendingWork]), so a task
     * with unapplied swipes can never land in the "done" group. Archiving stays authoritative: it is
     * the user's own choice and must not be undone by a leftover row.
     */
    val isFinished: Boolean
        get() = isArchived || isCompleted

    /** True when the card has to show the "N pending" badge. */
    val hasPendingWork: Boolean
        get() = pendingCount > 0
}

enum class TaskListTab { ACTIVE, FINISHED }

data class TaskListUiState(
    val isLoading: Boolean = true,
    val selectedTab: TaskListTab = TaskListTab.ACTIVE,
    val activeTasks: List<TaskCardUi> = emptyList(),
    val finishedTasks: List<TaskCardUi> = emptyList(),
    val renameTarget: TaskCardUi? = null,
    val deleteTarget: TaskCardUi? = null,
    val resetTarget: TaskCardUi? = null,
    val sortTarget: TaskCardUi? = null,
    val toastMessage: String? = null
) {
    val visibleTasks: List<TaskCardUi>
        get() = when (selectedTab) {
            TaskListTab.ACTIVE -> activeTasks
            TaskListTab.FINISHED -> finishedTasks
        }
}

/**
 * Backs the to-do list entry page: observes the task table and exposes the handful of
 * record-only actions (rename, re-sort, reset, archive/restore, delete).
 *
 * Every destructive action here only touches PhotoSweep's own organizing records; the photos
 * themselves are never deleted from this screen.
 */
@HiltViewModel
class TaskListViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val taskRepository: TaskRepository,
    private val mediaRepository: MediaRepository,
    private val mediaStoreChangeObserver: MediaStoreChangeObserver,
    private val preferencesRepository: PreferencesRepository,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager,
    trashRepository: TrashRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskListUiState())
    val uiState: StateFlow<TaskListUiState> = _uiState.asStateFlow()

    /** Badge on the trash entry: how many photos are waiting to be restored or purged. */
    val trashCount: StateFlow<Int> = trashRepository.trashCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Bumped whenever the target-album manager finishes a mutation, so card counts refresh. */
    private val targetAlbumsRevision = MutableStateFlow(0L)

    /**
     * Shared "manage target albums" state holder for a project opened from the task list menu.
     *
     * Writes go straight to Room; the card list observes `organization_tasks` through
     * [observeTasks] and re-renders the album count/names from the updated row automatically.
     */
    val targetAlbumManager: TargetAlbumManager by lazy {
        TargetAlbumManager(
            context = context,
            taskRepository = taskRepository,
            mediaRepository = mediaRepository,
            preferencesRepository = preferencesRepository,
            folderUpdateEventBus = folderUpdateEventBus,
            folderSearchManager = folderSearchManager,
            scope = viewModelScope,
            onAlbumsChanged = {
                viewModelScope.launch {
                    targetAlbumsRevision.update { it + 1L }
                }
            }
        )
    }

    /** Opens the target-album manager for [taskId] (the card's "manage target albums" action). */
    fun openTargetAlbumManager(taskId: Long) {
        targetAlbumManager.open(taskId)
    }

    /**
     * Shared "manage organize albums" state holder for a project opened from the card menu.
     *
     * Separate from [targetAlbumManager] on purpose: organize albums decide what the task scans,
     * target albums are only move destinations. Adding or removing an organize album rescans the
     * task's live scope, rewrites its counters/status in Room and the list re-renders from the
     * observed task row.
     */
    val sourceAlbumManager: SourceAlbumManager by lazy {
        SourceAlbumManager(
            context = context,
            taskRepository = taskRepository,
            mediaRepository = mediaRepository,
            folderUpdateEventBus = folderUpdateEventBus,
            folderSearchManager = folderSearchManager,
            scope = viewModelScope,
            onScopeChanged = {
                // The scope recompute writes the task row; bump the revision as well so the card
                // refreshes even when only the album list/counters moved.
                viewModelScope.launch {
                    targetAlbumsRevision.update { it + 1L }
                }
            }
        )
    }

    /** Opens the organize-album manager for [taskId] (the card's "manage organize albums" action). */
    fun openSourceAlbumManager(taskId: Long) {
        sourceAlbumManager.open(taskId)
    }

    /** Guards against overlapping recounts when MediaStore fires a burst of changes. */
    private var recountInFlight = false

    @Volatile
    private var lastRecountTimestampMs: Long = 0L

    init {
        observeTasks()
        observeMediaStoreChanges()
    }

    /**
     * Keeps the card counters honest when photos were added to or removed from a task's albums by
     * another app: the stored total is compared against what the album holds now and rewritten
     * when it moved, so returning to the list never shows a stale "3 / 40".
     */
    private fun observeMediaStoreChanges() {
        viewModelScope.launch {
            mediaStoreChangeObserver.observe().collect {
                recountTaskTotals()
            }
        }
    }

    private suspend fun recountTaskTotals() {
        val now = System.currentTimeMillis()
        if (now - lastRecountTimestampMs < RECOUNT_COOLDOWN_MS) return
        if (recountInFlight) return
        recountInFlight = true
        lastRecountTimestampMs = now
        try {
            val cards = _uiState.value.activeTasks + _uiState.value.finishedTasks
            cards.filter { !it.isArchived }.forEach { card ->
                val task = taskRepository.getTask(card.taskId) ?: return@forEach
                val buckets = TaskBucketPathsCodec.decode(task.bucketPathsJson)
                if (buckets.isEmpty()) return@forEach
                // getMediaFromBuckets streams the album in batches, so the total is the sum.
                var currentTotal = 0
                mediaRepository.getMediaFromBuckets(buckets, task.sortOrderValue)
                    .collect { batch -> currentTotal += batch.size }
                val decided = taskRepository.getStates(task.id)
                    .count { MediaDecision.isFinal(it.decision) }
                // Plan A-1: the counter is *only* the final decisions. The stored row is not used as a
                // lower bound here any more, because a 1.2.0 build wrote unapplied deletes into it and
                // that inflated number would otherwise be preserved forever.
                val counts = TaskProgressReconciler.reconcile(
                    storedProcessed = 0,
                    storedTotal = task.totalCount,
                    decidedCount = decided,
                    liveTotal = currentTotal
                )
                // Plan A-1: a task whose photos have disappeared from the album has no work left, so
                // an `ACTIVE` row with a full count is promoted - but a task holding unapplied swipes
                // is never promoted, and a wrongly `COMPLETED` row is demoted again. ARCHIVED is left
                // alone by the policy: it is a user choice, not a progress fact.
                val storedPending = taskRepository.countStatesWithDecisions(
                    task.id,
                    MediaDecision.PENDING_EXECUTION_DECISIONS
                )
                val status = TaskCompletionPolicy.reconcileStoredStatus(
                    storedStatus = task.status,
                    pendingCount = storedPending,
                    processed = counts.processed,
                    total = counts.total
                )
                if (!TaskProgressReconciler.needsWrite(counts, task.processedCount, task.totalCount) &&
                    status == task.status
                ) {
                    return@forEach
                }
                taskRepository.updateProgress(
                    taskId = task.id,
                    anchorMediaPath = task.anchorMediaPath,
                    processedCount = counts.processed,
                    totalCount = counts.total,
                    status = status
                )
                Log.d(logTag, "Recounted task ${task.id}: ${counts.processed}/${counts.total} after an external change.")
            }
        } catch (e: Exception) {
            Log.e(logTag, "Failed to recount tasks after a MediaStore change.", e)
        } finally {
            recountInFlight = false
        }
    }

    /**
     * Cheap refresh used when the list comes back to the foreground.
     *
     * Room already streams counter changes from the swipe screen, but a task edited while this
     * screen was stopped (restored photos, an interrupted write from a killed process) may leave
     * the row stale. This only reads `organization_task` + `task_media_state` - no album scan, so
     * it stays fast with tens of thousands of photos - and writes only when a number moved.
     */
    fun refreshTaskProgress() {
        viewModelScope.launch {
            _uiState.value.let { it.activeTasks + it.finishedTasks }
                .forEach { card ->
                    val task = taskRepository.getTask(card.taskId) ?: return@forEach
                    val states = taskRepository.getStates(task.id)
                    val decided = states.count { MediaDecision.isFinal(it.decision) }
                    val counts = TaskProgressReconciler.reconcile(
                        storedProcessed = 0,
                        storedTotal = task.totalCount,
                        decidedCount = decided
                    )
                    // Plan A-1: the status is recomputed too, so a task left `COMPLETED` by a build
                    // that counted unapplied swipes drops back to `ACTIVE` as soon as it is listed.
                    val pending = states.count { MediaDecision.isPendingExecution(it.decision) }
                    val status = TaskCompletionPolicy.reconcileStoredStatus(
                        storedStatus = task.status,
                        pendingCount = pending,
                        processed = counts.processed,
                        total = counts.total
                    )
                    if (TaskProgressReconciler.needsWrite(counts, task.processedCount, task.totalCount) ||
                        status != task.status
                    ) {
                        taskRepository.updateProgress(
                            taskId = task.id,
                            anchorMediaPath = task.anchorMediaPath,
                            processedCount = counts.processed,
                            totalCount = counts.total,
                            status = status
                        )
                        Log.d(logTag, "Resumed refresh of task ${task.id}: ${counts.processed}/${counts.total}, status=$status.")
                    }
                }
        }
    }

    private fun observeTasks() {
        viewModelScope.launch {
            combine(
                taskRepository.observeAllTasks(),
                targetAlbumsRevision
            ) { tasks, _ -> tasks }.collect { tasks ->
                // One state read per task: the card needs both numbers, and the "processed" one has
                // to come from a final decision only (plan A-1).
                val cards = tasks.map { task ->
                    val states = taskRepository.getStates(task.id)
                    val targetCount = if (task.targetAlbumsInitialized) {
                        taskRepository.getTargetAlbums(task.id).size
                    } else {
                        0
                    }
                    task.toCard(
                        targetAlbumCount = targetCount,
                        pendingCount = TaskCompletionPolicy.countPending(states.map { it.decision }),
                        decidedCount = TaskCompletionPolicy.countProcessed(states.map { it.decision })
                    )
                }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        activeTasks = cards
                            .filter { !it.isFinished }
                            .sortedByDescending { it.updatedAt },
                        finishedTasks = cards
                            .filter { it.isFinished }
                            .sortedByDescending { it.updatedAt }
                    )
                }
            }
        }
    }

    private fun OrganizationTaskEntity.toCard(
        targetAlbumCount: Int = 0,
        pendingCount: Int = 0,
        decidedCount: Int = 0
    ): TaskCardUi {
        val paths = TaskBucketPathsCodec.decode(bucketPathsJson)
        // `processedCount` is strictly the number of *final* decisions (plan A-1). The stored row is
        // deliberately not used as a lower bound here: a 1.2.0 build counted unapplied deletes as
        // processed, and carrying that number forward would keep the inflated value forever.
        // The total still goes through the reconciler so clamping stays in one place.
        val counts = TaskProgressReconciler.reconcile(
            storedProcessed = 0,
            storedTotal = totalCount.coerceAtLeast(0),
            decidedCount = decidedCount
        )
        return TaskCardUi(
            taskId = id,
            title = title,
            albumNames = paths.map { path -> File(path).name.ifBlank { path } },
            albumCount = paths.size,
            targetAlbumCount = targetAlbumCount,
            sortOrder = sortOrderValue,
            processedCount = counts.processed,
            totalCount = counts.total,
            pendingCount = pendingCount.coerceAtLeast(0),
            isArchived = status == TaskStatus.ARCHIVED,
            // A task with unapplied swipes is not completed, whatever the stored row says: that
            // claim is exactly the "false completed" state this fix removes.
            isCompleted = status == TaskStatus.COMPLETED && pendingCount == 0,
            updatedAt = updatedAt
        )
    }

    fun selectTab(tab: TaskListTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun showRenameDialog(card: TaskCardUi) = _uiState.update { it.copy(renameTarget = card) }

    fun dismissRenameDialog() = _uiState.update { it.copy(renameTarget = null) }

    fun showDeleteDialog(card: TaskCardUi) = _uiState.update { it.copy(deleteTarget = card) }

    fun dismissDeleteDialog() = _uiState.update { it.copy(deleteTarget = null) }

    fun showResetDialog(card: TaskCardUi) = _uiState.update { it.copy(resetTarget = card) }

    fun dismissResetDialog() = _uiState.update { it.copy(resetTarget = null) }

    fun showSortDialog(card: TaskCardUi) = _uiState.update { it.copy(sortTarget = card) }

    fun dismissSortDialog() = _uiState.update { it.copy(sortTarget = null) }

    fun renameTask(taskId: Long, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) {
            dismissRenameDialog()
            return
        }
        viewModelScope.launch {
            taskRepository.renameTask(taskId, cleaned)
            dismissRenameDialog()
        }
    }

    fun changeSortOrder(taskId: Long, order: MediaSortOrder) {
        viewModelScope.launch {
            taskRepository.changeSortOrder(taskId, order)
            dismissSortDialog()
        }
    }

    fun resetTask(taskId: Long, totalCount: Int) {
        viewModelScope.launch {
            // The task's own Room state is what the swiper reads, and resetTask clears it below.
            // The legacy global "remember organized media" list is not consulted in task mode any
            // more, but it can still hold stale paths from older versions; clearing the task's
            // albums here keeps that old data from ever resurfacing.
            val task = taskRepository.getTask(taskId)
            if (task != null) {
                TaskBucketPathsCodec.decode(task.bucketPathsJson).forEach { bucketPath ->
                    preferencesRepository.removeProcessedMediaPathsInFolder(bucketPath)
                }
            }
            taskRepository.resetTask(taskId, totalCount)
            dismissResetDialog()
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            taskRepository.deleteTask(taskId)
            dismissDeleteDialog()
        }
    }

    fun toggleArchive(card: TaskCardUi) {
        viewModelScope.launch {
            if (card.isArchived) taskRepository.restoreTask(card.taskId) else taskRepository.archiveTask(card.taskId)
        }
    }

    fun toastMessageShown() = _uiState.update { it.copy(toastMessage = null) }

    private companion object {
        private const val logTag = "TaskListViewModel_DEBUG"
        private const val RECOUNT_COOLDOWN_MS = 10_000L
    }
}
