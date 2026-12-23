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

package com.cleansweep.ui.components

import android.content.Context
import com.cleansweep.R
import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.TaskStatus
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.TaskRepository
import com.cleansweep.domain.task.TaskSourceAlbumPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** One organize (source) album row shown in [ManageSourceAlbumsDialog]. */
data class ManagedSourceAlbum(
    val path: String,
    val name: String,
    /** Photos under this album with an unapplied `PENDING_DELETE` / `PENDING_MOVE` swipe. */
    val pendingCount: Int = 0,
    /** Photos under this album that this task has already decided (for the row subtitle). */
    val decidedCount: Int = 0,
    /** Photos under this album currently in the album on disk. */
    val photoCount: Int = 0
)

/**
 * State of the "manage organize albums" flow for one project.
 *
 * @param isVisible whether the album list dialog is open.
 * @param pendingRemoval a removal that is waiting for the user's confirmation because unapplied
 *   `PENDING_*` swipes live in that album. Independent from [isVisible] so the swiper's overflow
 *   flow can raise the same confirmation.
 * @param showAddDialog whether the reused folder-search / create-folder dialog is open on top.
 * @param message one-shot toast text, cleared by [messageShown].
 */
data class SourceAlbumManagerState(
    val isVisible: Boolean = false,
    val taskId: Long = 0L,
    val albums: List<ManagedSourceAlbum> = emptyList(),
    val pendingRemoval: ManagedSourceAlbum? = null,
    val showAddDialog: Boolean = false,
    val isBusy: Boolean = false,
    val message: String? = null
)

/**
 * State holder behind "manage organize albums" (source albums / 整理相册) for a project.
 *
 * This is the counterpart of [TargetAlbumManager], but it edits a completely different thing:
 *  - **organize albums** = `organization_tasks.bucketPathsJson`, the folders a task scans;
 *  - **target albums** = `task_target_albums`, the quick-move destinations.
 *
 * The two dialogs, menus and copy are kept separate so a user can never mistake a move destination
 * for a scanned source album.
 *
 * Responsibilities:
 *  - add a folder (picked or created through the same folder-search dialog the app already uses),
 *    automatically excluding the albums already in the task and preventing duplicates;
 *  - persist the new scope, rescan the task with its own sort order, recompute the total/processed
 *    counters and promote a completed task back to `ACTIVE` when the new album brings photos with
 *    no decision yet;
 *  - refuse removing the last organize album (at least 1 must stay);
 *  - when removing an album that still holds queued swipes, ask for confirmation with the affected
 *    count before clearing this task's rows for those photos (no file on disk is ever deleted).
 *
 * @param pendingPathsProvider supplies every photo path the open task currently holds as pending
 *   (unapplied Room rows merged with the swiper's in-memory batch). Defaults to no in-memory batch.
 * @param onScopeChanged called after the task's organize albums or scope-derived state changed;
 *   the receiver [ScopeChange] describes what happened so the caller can refresh its UI. When
 *   [ScopeChange.removedAlbumPath] is non-null the swiper also drops in-memory pending changes and
 *   queue entries belonging to that album.
 */
class SourceAlbumManager(
    private val context: Context,
    private val taskRepository: TaskRepository,
    private val mediaRepository: MediaRepository,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager,
    private val scope: CoroutineScope,
    private val pendingPathsProvider: () -> List<String> = { emptyList() },
    /**
     * Serialises the Room mutation with any in-flight swipe write of the open swiper.
     *
     * Without it a pending `saveState` launched just before removal could re-insert a row for a
     * photo that belonged to the removed album. Defaults to running the block directly.
     */
    private val withStateWriteLock: suspend (suspend () -> Unit) -> Unit = { block -> block() },
    private val onScopeChanged: suspend (ScopeChange) -> Unit = {}
) {

    /** What a scope mutation did, so the owning ViewModel can refresh its own state. */
    data class ScopeChange(
        val taskId: Long,
        val addedAlbumPath: String? = null,
        val removedAlbumPath: String? = null,
        /** Photos that left this task's scope because they belonged to the removed album. */
        val removedPhotoPaths: Set<String> = emptySet(),
        /** Photos that are still left to review after the change; non-zero => task is active. */
        val remainingUnprocessedCount: Int = 0,
        /** Photos recomputed as total in the task's current organize albums. */
        val totalCount: Int = 0,
        val processedCount: Int = 0,
        val status: String = ""
    )

    private val _state = MutableStateFlow(SourceAlbumManagerState())
    val state: StateFlow<SourceAlbumManagerState> = _state.asStateFlow()

    /** Opens the manager for [taskId] and loads its organize albums. */
    fun open(taskId: Long) {
        if (taskId <= 0L) return
        scope.launch {
            _state.update {
                it.copy(
                    isVisible = true,
                    taskId = taskId,
                    pendingRemoval = null,
                    showAddDialog = false,
                    isBusy = true
                )
            }
            reload(taskId)
            _state.update { it.copy(isBusy = false) }
        }
    }

    /** Closes the manager and any dialog it opened. */
    fun dismiss() {
        folderSearchManager.reset()
        _state.value = SourceAlbumManagerState()
    }

    /** Opens the reused folder-search / create-folder dialog, excluding current organize albums. */
    fun showAddDialog() {
        val existing = _state.value.albums.map { it.path }.toSet()
        _state.update { it.copy(showAddDialog = true) }
        scope.launch {
            folderSearchManager.prepareForSearch(
                initialPath = null,
                coroutineScope = scope,
                excludedFolders = existing
            )
        }
    }

    fun dismissAddDialog() {
        folderSearchManager.reset()
        _state.update { it.copy(showAddDialog = false) }
    }

    fun onSearchQueryChanged(query: String) = folderSearchManager.updateSearchQuery(query)

    fun onPathSelected(path: String) = folderSearchManager.selectPath(path)

    fun onSearchFocusChanged(isFocused: Boolean) {
        if (!isFocused) folderSearchManager.revertSearchIfEmpty()
    }

    fun resetFolderSelection() {
        folderSearchManager.reset()
    }

    /**
     * Confirms the reused folder dialog for an organize album.
     *
     * A non-blank [newFolderName] creates the directory under the selected parent (or typed path)
     * and then adds it; a blank name imports the selected folder as-is. Mirrors the existing
     * add-target behaviour so both dialogs feel identical.
     */
    fun confirmAddAlbum(
        newFolderName: String,
        @Suppress("UNUSED_PARAMETER") addToFavorites: Boolean,
        @Suppress("UNUSED_PARAMETER") alsoMove: Boolean
    ) {
        val search = folderSearchManager.state.value
        val taskId = _state.value.taskId
        if (taskId <= 0L) return

        if (newFolderName.isNotBlank()) {
            val parentPath = search.browsePath ?: search.searchQuery
            if (parentPath.isBlank()) {
                _state.update {
                    it.copy(message = context.getString(R.string.select_parent_location_toast))
                }
                return
            }
            scope.launch {
                mediaRepository.createNewFolder(newFolderName, parentPath).onSuccess { newFolderPath ->
                    folderUpdateEventBus.post(
                        FolderUpdateEvent.FolderAdded(newFolderPath, newFolderName)
                    )
                    persistAddedAlbum(taskId, newFolderPath, newFolderName)
                }.onFailure { error ->
                    _state.update {
                        it.copy(message = context.getString(R.string.error_prefix, error.message))
                    }
                }
            }
        } else {
            val importPath = search.browsePath
            if (importPath == null) {
                _state.update {
                    it.copy(message = context.getString(R.string.select_folder_import_toast))
                }
                return
            }
            scope.launch {
                val name = mediaRepository.getFolderNames(setOf(importPath))[importPath]
                    ?: File(importPath).name
                persistAddedAlbum(taskId, importPath, name)
            }
        }
    }

    /** Removes [album] immediately when no queued swipe lives there, otherwise asks first. */
    fun requestRemove(album: ManagedSourceAlbum) {
        scope.launch {
            val taskId = _state.value.taskId
            val albums = taskRepository.getSourceAlbums(taskId)
            val pendingPaths = collectPendingPaths(taskId)
            val decision = TaskSourceAlbumPolicy.removalDecision(
                currentAlbumPaths = albums,
                targetPath = album.path,
                pendingMediaPaths = pendingPaths
            )
            when (decision.outcome) {
                TaskSourceAlbumPolicy.RemoveOutcome.CONFIRM_REQUIRED -> {
                    _state.update {
                        it.copy(
                            pendingRemoval = album.copy(pendingCount = decision.pendingCount)
                        )
                    }
                }
                TaskSourceAlbumPolicy.RemoveOutcome.REMOVED -> performRemove(album)
                TaskSourceAlbumPolicy.RemoveOutcome.LAST_ALBUM -> {
                    _state.update {
                        it.copy(message = context.getString(R.string.source_album_keep_one_toast))
                    }
                }
                TaskSourceAlbumPolicy.RemoveOutcome.NOT_IN_TASK,
                TaskSourceAlbumPolicy.RemoveOutcome.INVALID_PATH -> {
                    reload(taskId)
                }
            }
        }
    }

    fun confirmRemove() {
        val album = _state.value.pendingRemoval ?: return
        _state.update { it.copy(pendingRemoval = null) }
        scope.launch { performRemove(album) }
    }

    fun cancelRemove() {
        _state.update { it.copy(pendingRemoval = null) }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    private suspend fun persistAddedAlbum(taskId: Long, path: String, name: String) {
        val current = taskRepository.getSourceAlbums(taskId)
        val outcome = TaskSourceAlbumPolicy.canAdd(
            existingPaths = current,
            candidatePath = path,
            isExistingDirectory = null
        )
        if (outcome != TaskSourceAlbumPolicy.AddOutcome.ADDED) {
            _state.update {
                it.copy(message = context.getString(R.string.source_album_already_exists, name))
            }
            return
        }
        val task = taskRepository.getTask(taskId)
        if (task == null || !taskRepository.addSourceAlbum(taskId, path)) {
            _state.update {
                it.copy(message = context.getString(R.string.source_album_already_exists, name))
            }
            return
        }
        val change = recomputeTaskScope(
            taskId = taskId,
            addedPath = path
        )
        folderSearchManager.reset()
        val reactivated = task.status == TaskStatus.COMPLETED &&
            change.status == TaskStatus.ACTIVE
        _state.update {
            it.copy(
                showAddDialog = false,
                message = context.getString(
                    if (reactivated) {
                        R.string.source_album_added_reactivated_toast
                    } else {
                        R.string.source_album_added_toast
                    },
                    name
                )
            )
        }
        onScopeChanged(change)
        reload(taskId)
    }

    private suspend fun performRemove(album: ManagedSourceAlbum) {
        val taskId = _state.value.taskId
        if (taskId <= 0L) return
        _state.update { it.copy(isBusy = true) }
        val task = taskRepository.getTask(taskId)
        val albums = taskRepository.getSourceAlbums(taskId)
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = albums,
            targetPath = album.path,
            pendingMediaPaths = collectPendingPaths(taskId)
        )
        when (decision.outcome) {
            TaskSourceAlbumPolicy.RemoveOutcome.LAST_ALBUM -> {
                _state.update {
                    it.copy(
                        isBusy = false,
                        message = context.getString(R.string.source_album_keep_one_toast)
                    )
                }
                reload(taskId)
                return
            }
            TaskSourceAlbumPolicy.RemoveOutcome.INVALID_PATH,
            TaskSourceAlbumPolicy.RemoveOutcome.NOT_IN_TASK -> {
                _state.update { it.copy(isBusy = false) }
                reload(taskId)
                return
            }
            else -> Unit
        }
        // Collect the task's own state paths under this album before removing them, plus any
        // still in-memory pending paths, so the swiper can drop matching queue entries too.
        val statesBefore = taskRepository.getStates(taskId)
        val statePathsUnderAlbum = TaskSourceAlbumPolicy.pathsUnderAlbum(
            mediaPaths = statesBefore.map { it.mediaPath },
            albumPath = album.path
        )
        val pendingPathsUnderAlbum = TaskSourceAlbumPolicy.pathsUnderAlbum(
            mediaPaths = collectPendingPaths(taskId),
            albumPath = album.path
        )
        val affectedPaths = statePathsUnderAlbum + pendingPathsUnderAlbum
        withStateWriteLock { taskRepository.removeSourceAlbum(taskId, album.path) }
        val change = if (task != null) {
            recomputeTaskScope(
                taskId = taskId,
                removedPath = album.path,
                affectedPaths = affectedPaths,
                previousStatus = task.status
            )
        } else {
            ScopeChange(taskId = taskId, removedAlbumPath = album.path, removedPhotoPaths = affectedPaths)
        }
        _state.update {
            it.copy(
                isBusy = false,
                message = context.getString(R.string.source_album_removed_toast, album.name)
            )
        }
        onScopeChanged(change)
        reload(taskId)
    }

    /**
     * Rescans the task's remaining organize albums with its own sort order, recomputes counters and
     * status from the live scope, writes the task row and reports what changed.
     */
    private suspend fun recomputeTaskScope(
        taskId: Long,
        addedPath: String? = null,
        removedPath: String? = null,
        affectedPaths: Set<String> = emptySet(),
        previousStatus: String? = null
    ): ScopeChange {
        val task = taskRepository.getTask(taskId)
            ?: return ScopeChange(taskId = taskId, addedAlbumPath = addedPath, removedAlbumPath = removedPath)
        val albums = taskRepository.getSourceAlbums(taskId)
        val sortOrder = task.sortOrderValue
        val mediaByAlbum = albums.map { album ->
            val paths = mutableListOf<String>()
            try {
                mediaRepository.getMediaFromBuckets(listOf(album), sortOrder, forceRefresh = true)
                    .collect { batch -> paths.addAll(batch.map { it.id }) }
            } catch (e: Exception) {
                android.util.Log.w(logTag, "Could not scan organize album '$album' for task $taskId.", e)
            }
            paths
        }
        val states = taskRepository.getStates(taskId)
        val finalDecided = states
            .filter { MediaDecision.isFinal(it.decision) }
            .map { it.mediaPath }
            .toSet()
        // After a removal the in-memory batch may still mention the removed album's photos (the
        // swiper drops them right after this callback), so those must not keep the task active.
        val pending = collectPendingPaths(taskId).filterNot { path ->
            removedPath != null && TaskSourceAlbumPolicy.isUnderAlbum(path, removedPath)
        }
        val progress = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = previousStatus ?: task.status,
            albumMediaPaths = mediaByAlbum,
            finalDecidedPaths = finalDecided,
            pendingMediaPaths = pending,
            preserveCompletedOnShrink = removedPath != null
        )
        // A completed task that gains photos without a decision has to become ACTIVE again, which
        // computeProgress already does; an ACTIVE task with every photo decided becomes COMPLETED.
        taskRepository.updateProgress(
            taskId = taskId,
            anchorMediaPath = task.anchorMediaPath,
            processedCount = progress.processedCount,
            totalCount = progress.totalCount,
            status = progress.status
        )
        val allPaths = mediaByAlbum.flatten().distinct()
        val remainingUnprocessed = allPaths.count { it !in finalDecided && it !in pending }
        return ScopeChange(
            taskId = taskId,
            addedAlbumPath = addedPath,
            removedAlbumPath = removedPath,
            removedPhotoPaths = affectedPaths,
            remainingUnprocessedCount = remainingUnprocessed,
            totalCount = progress.totalCount,
            processedCount = progress.processedCount,
            status = progress.status
        )
    }

    /** Every photo path this task currently holds as an unapplied swipe (Room + in-memory). */
    private suspend fun collectPendingPaths(taskId: Long): List<String> {
        val stored = taskRepository.getStates(taskId)
            .filter { MediaDecision.isPendingExecution(it.decision) }
            .map { it.mediaPath }
        return (stored + pendingPathsProvider()).distinct()
    }

    private suspend fun reload(taskId: Long) {
        val task = taskRepository.getTask(taskId)
        val albums = taskRepository.getSourceAlbums(taskId)
        val states = taskRepository.getStates(taskId)
        val pendingPaths = collectPendingPaths(taskId).toSet()
        val decidedPaths = states
            .filter { MediaDecision.isFinal(it.decision) }
            .map { it.mediaPath }
            .toSet()
        val countsByAlbum = HashMap<String, Int>()
        albums.forEach { album ->
            val path = TaskSourceAlbumPolicy.normalizePath(album)
            val count = try {
                var total = 0
                mediaRepository.getMediaFromBuckets(
                    listOf(path),
                    task?.sortOrderValue ?: MediaSortOrder.DATE_MODIFIED_DESC
                ).collect { batch -> total += batch.size }
                total
            } catch (e: Exception) {
                0
            }
            countsByAlbum[path] = count
        }
        val allStatePaths = states.map { it.mediaPath }
        val managed = albums.map { album ->
            val path = TaskSourceAlbumPolicy.normalizePath(album)
            val under = allStatePaths.filter { TaskSourceAlbumPolicy.isUnderAlbum(it, path) }
            ManagedSourceAlbum(
                path = path,
                name = album.substringAfterLast('/').ifBlank { album },
                pendingCount = under.count { it in pendingPaths },
                decidedCount = under.count { it in decidedPaths },
                photoCount = countsByAlbum[path] ?: 0
            )
        }
        _state.update {
            it.copy(taskId = taskId, albums = managed, isBusy = false)
        }
    }

    private companion object {
        const val logTag = "SourceAlbumManager"
    }
}
