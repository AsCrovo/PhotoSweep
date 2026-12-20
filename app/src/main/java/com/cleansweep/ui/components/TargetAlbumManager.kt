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
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.TaskRepository
import com.cleansweep.domain.task.TaskTargetAlbumPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** One target album row shown in [ManageTargetAlbumsDialog]. */
data class ManagedTargetAlbum(
    val path: String,
    val name: String,
    /** Photos whose queued `PENDING_MOVE` still points at this album. */
    val pendingMoveCount: Int = 0
)

/**
 * State of the "manage target albums" flow for one project.
 *
 * @param isVisible whether the album list dialog is open.
 * @param pendingRemoval a removal that is waiting for the user's confirmation because queued
 *   moves point at the album. Independent from [isVisible] so the quick bar's "remove" action can
 *   raise the same confirmation without opening the whole manager.
 * @param showAddDialog whether the reused [com.cleansweep.ui.screens.swiper.AddTargetFolderDialog]
 *   is open on top of the manager.
 * @param message one-shot toast text, cleared by [messageShown].
 */
data class TargetAlbumManagerState(
    val isVisible: Boolean = false,
    val taskId: Long = 0L,
    val albums: List<ManagedTargetAlbum> = emptyList(),
    val pendingRemoval: ManagedTargetAlbum? = null,
    val showAddDialog: Boolean = false,
    val isBusy: Boolean = false,
    val message: String? = null
)

/**
 * State holder shared by the task list and the swiper for editing a project's target albums.
 *
 * The holder is plain (not a ViewModel) so both screens can own it through their Hilt
 * ViewModel while the persistence and consistency rules stay in one place:
 *
 *  - reads/writes go through [TaskRepository] (Room), so edits are persisted immediately;
 *  - removal asks for confirmation when any queued `PENDING_MOVE` points at the album;
 *  - adding reuses [FolderSearchManager] and the existing "search / create folder" dialog, with
 *    duplicate protection through [TaskTargetAlbumPolicy] plus the database key.
 */
class TargetAlbumManager(
    private val context: Context,
    private val taskRepository: TaskRepository,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager,
    private val scope: CoroutineScope,
    /**
     * Queued moves that only exist in the swiper's in-memory batch (already persisted as
     * `PENDING_MOVE`, but counted here as well to cover a write still in flight).
     */
    private val inMemoryPendingMoveCounts: () -> Map<String, Int> = { emptyMap() },
    /**
     * Called after the album list was mutated; [removedPath] is the album that was just removed
     * (so the swiper can drop its in-memory queued moves), null for an addition.
     */
    private val onAlbumsChanged: suspend (removedPath: String?) -> Unit = {}
) {

    private val _state = MutableStateFlow(TargetAlbumManagerState())
    val state: StateFlow<TargetAlbumManagerState> = _state.asStateFlow()

    private var defaultCreationPath: String? = null

    /** Opens the manager for [taskId] and loads its target albums. */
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
        _state.value = TargetAlbumManagerState()
    }

    /**
     * Removes [path] from [taskId]'s target albums, asking for confirmation when queued moves
     * still point at it. Used by the quick bar's "remove from bar" entry in task mode.
     */
    fun requestRemovePath(taskId: Long, path: String) {
        if (taskId <= 0L || path.isBlank()) return
        scope.launch {
            _state.update { it.copy(taskId = taskId) }
            val album = findAlbum(taskId, path) ?: run {
                // Not a project target album: nothing to persist.
                _state.update {
                    it.copy(message = context.getString(R.string.target_album_not_in_project))
                }
                return@launch
            }
            requestRemove(album)
        }
    }

    /** Removes [album] immediately when no queued move points at it, otherwise asks first. */
    fun requestRemove(album: ManagedTargetAlbum) {
        scope.launch {
            val pending = pendingCountFor(album.path)
            if (TaskTargetAlbumPolicy.removalDecision(pending, album.path).outcome ==
                TaskTargetAlbumPolicy.RemoveOutcome.CONFIRM_REQUIRED
            ) {
                _state.update {
                    it.copy(pendingRemoval = album.copy(pendingMoveCount = pending))
                }
            } else {
                performRemove(album)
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

    /** Opens the reused add-target-folder dialog, excluding the current targets from the picker. */
    fun showAddDialog() {
        val existing = _state.value.albums.map { it.path }.toSet()
        _state.update { it.copy(showAddDialog = true) }
        scope.launch {
            val initialPath = defaultCreationPath ?: runCatching {
                preferencesRepository.defaultAlbumCreationPathFlow.first()
            }.getOrNull()
            defaultCreationPath = initialPath
            folderSearchManager.prepareForSearch(
                initialPath = initialPath,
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
        val fallback = defaultCreationPath
        if (fallback.isNullOrBlank()) {
            folderSearchManager.reset()
        } else {
            folderSearchManager.selectPath(fallback)
        }
    }

    /**
     * Confirms the reused add-target-folder dialog.
     *
     * A non-blank [newFolderName] creates the directory under the selected parent (or typed path)
     * and then adds it; a blank name imports the selected folder as-is. Mirrors the swiper's
     * dialog strings and validation so both entries behave identically.
     */
    fun confirmAddTargetFolder(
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

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    private suspend fun persistAddedAlbum(taskId: Long, path: String, name: String) {
        val current = _state.value.albums.map { it.path }
        when (TaskTargetAlbumPolicy.canAdd(current, path)) {
            TaskTargetAlbumPolicy.AddOutcome.ADDED -> {
                val added = taskRepository.addTargetAlbum(taskId, path, name)
                if (added) {
                    folderSearchManager.reset()
                    _state.update { it.copy(showAddDialog = false) }
                    onAlbumsChanged(null)
                    reload(taskId)
                    _state.update {
                        it.copy(message = context.getString(R.string.target_album_added_toast, name))
                    }
                } else {
                    // The database rejected the insert (task vanished or concurrent duplicate).
                    _state.update {
                        it.copy(message = context.getString(R.string.target_album_already_exists, name))
                    }
                }
            }
            TaskTargetAlbumPolicy.AddOutcome.DUPLICATE,
            TaskTargetAlbumPolicy.AddOutcome.INVALID_PATH,
            TaskTargetAlbumPolicy.AddOutcome.NOT_A_DIRECTORY -> {
                _state.update {
                    it.copy(message = context.getString(R.string.target_album_already_exists, name))
                }
            }
        }
    }

    private suspend fun performRemove(album: ManagedTargetAlbum) {
        val taskId = _state.value.taskId
        if (taskId <= 0L) return
        _state.update { it.copy(isBusy = true) }
        val removed = taskRepository.removeTargetAlbum(taskId, album.path)
        if (removed > 0) {
            onAlbumsChanged(album.path)
            reload(taskId)
            _state.update {
                it.copy(
                    isBusy = false,
                    message = context.getString(R.string.target_album_removed_toast, album.name)
                )
            }
        } else {
            // The row vanished meanwhile (e.g. task deleted): refresh the list anyway.
            reload(taskId)
            _state.update { it.copy(isBusy = false) }
        }
    }

    private suspend fun reload(taskId: Long) {
        val rows = taskRepository.getTargetAlbums(taskId)
        val state = _state.value
        val albums = rows.map { row ->
            ManagedTargetAlbum(
                path = row.path,
                name = row.name,
                pendingMoveCount = pendingCountFor(row.path)
            )
        }
        _state.update {
            it.copy(taskId = taskId, albums = albums, isBusy = false)
        }
    }

    private suspend fun findAlbum(taskId: Long, path: String): ManagedTargetAlbum? {
        val normalized = TaskTargetAlbumPolicy.normalizePath(path)
        val rows = taskRepository.getTargetAlbums(taskId)
        val row = rows.firstOrNull { TaskTargetAlbumPolicy.normalizePath(it.path) == normalized }
            ?: return null
        return ManagedTargetAlbum(
            path = row.path,
            name = row.name,
            pendingMoveCount = pendingCountFor(row.path)
        )
    }

    private suspend fun pendingCountFor(path: String): Int {
        val taskId = _state.value.taskId
        val persisted = if (taskId > 0L) taskRepository.countPendingMovesTo(taskId, path) else 0
        val inMemory = inMemoryPendingMoveCounts()[path] ?: 0
        return maxOf(persisted, inMemory).coerceAtLeast(0)
    }
}
