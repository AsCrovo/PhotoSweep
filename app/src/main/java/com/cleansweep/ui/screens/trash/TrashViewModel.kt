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

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.data.db.entity.TrashItemEntity
import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.TrashBatchResult
import com.cleansweep.data.repository.TrashRepository
import com.cleansweep.domain.trash.TrashPathHelper
import com.cleansweep.domain.trash.TrashSelectionPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One trashed photo as the grid renders it. */
data class TrashRowUi(
    val id: Long,
    val displayName: String,
    /** Album the photo was deleted from, i.e. the name of its original parent directory. */
    val albumName: String,
    /** Absolute path the photo had before it was deleted; restored photos go back there. */
    val originalPath: String,
    val trashPath: String,
    val mimeType: String,
    val size: Long,
    val isVideo: Boolean,
    val deletedAt: Long,
    /** Whole days left before the automatic cleanup; 0 means "today is the last day". */
    val remainingDays: Int
) {
    /** `24.3 MB` style label, shared by the preview and the header. */
    val formattedSize: String get() = TrashPathHelper.formatSize(size)

    /** True when the retention window closes today, so the preview can say "today". */
    val expiresToday: Boolean get() = remainingDays <= 0
}

/** What the page just did, so the screen can phrase the confirmation in the user's language. */
sealed interface TrashFeedback {
    data class Restored(val succeeded: Int, val failed: Int) : TrashFeedback
    data class Deleted(val succeeded: Int, val failed: Int) : TrashFeedback
    data class Emptied(val succeeded: Int, val failed: Int) : TrashFeedback
    data object RestoreFailed : TrashFeedback
}

data class TrashUiState(
    val items: List<TrashRowUi> = emptyList(),
    val totalBytes: Long = 0L,
    val isLoading: Boolean = true,
    val selectedIds: Set<Long> = emptySet(),
    /**
     * The single photo shown full screen, or `null`.
     *
     * A tap opens this instead of ticking the row: the bin behaves like a gallery, so looking at a
     * photo must not have a side effect on a selection.
     */
    val previewItem: TrashRowUi? = null,
    val showEmptyTrashConfirm: Boolean = false,
    val showDeleteConfirm: Boolean = false,
    /** Rows the pending delete confirmation would erase, so single and batch share one dialog. */
    val pendingDeleteIds: List<Long> = emptyList(),
    /** True when the pending deletion came from the preview, so the dialog can say "this photo". */
    val pendingDeleteFromPreview: Boolean = false,
    val feedback: TrashFeedback? = null,
    /**
     * Fix 1(d): the delete mode the bin has to explain itself against.
     *
     * A photo deleted while the app is set to [DeleteMode.SYSTEM_TRASH] or
     * [DeleteMode.PERMANENT] never reaches this table, so an empty bin is correct in those modes
     * and the page has to say so instead of looking broken.
     */
    val deleteMode: DeleteMode = DeleteMode.APP_TRASH
) {
    val count: Int get() = items.size
    val isSelectionMode: Boolean get() = TrashSelectionPolicy.isSelectionMode(selectedIds)
    val allSelected: Boolean get() = items.isNotEmpty() && selectedIds.size == items.size
    val isEmpty: Boolean get() = !isLoading && items.isEmpty()
    val isPreviewing: Boolean get() = previewItem != null

    /** Number of rows the pending delete confirmation covers. */
    val pendingDeleteCount: Int get() = pendingDeleteIds.size

    /** True when an empty bin is the expected outcome rather than a bug. */
    val bypassesAppTrash: Boolean get() = deleteMode != DeleteMode.APP_TRASH
}

/**
 * Backs the in-app recycle bin page.
 *
 * The bin is a plain Room table plus a hidden directory, so the view model only has to fold the
 * two flows into one screen state, keep the selection valid, and forward restore / delete / empty
 * to [TrashRepository]. Expired rows and rows whose file vanished are purged on entry.
 *
 * Interaction rule: a tap is "show me this photo" and a long press is "I am selecting now". The
 * set arithmetic behind those two lives in [TrashSelectionPolicy], the preview is one nullable row
 * in the state, so back-press handling stays a plain priority question in the screen.
 */
@HiltViewModel
class TrashViewModel @Inject constructor(
    private val trashRepository: TrashRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrashUiState())
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

    private companion object {
        private const val logTag = "TrashViewModel"
    }

    init {
        observeDeleteMode()
        purgeThenObserve()
    }

    /**
     * Keeps the empty-state explanation in sync with the current delete mode. Without this the page
     * cannot tell "nothing deleted yet" apart from "deletes never land here".
     */
    private fun observeDeleteMode() {
        viewModelScope.launch {
            preferencesRepository.deleteModeFlow.collect { mode ->
                _uiState.update { it.copy(deleteMode = mode) }
            }
        }
    }

    /**
     * Housekeeping before the list is shown: anything past its 30 days, and any row whose file
     * disappeared, is dropped. Running this ahead of the observation means the user never sees a
     * ghost they cannot act on.
     */
    private fun purgeThenObserve() {
        viewModelScope.launch {
            try {
                val purged = trashRepository.purgeExpiredAndOrphans()
                if (purged > 0) Log.d(logTag, "Purged $purged expired or orphaned rows on entry.")
            } catch (e: Exception) {
                Log.e(logTag, "Purge failed", e)
            }
            observeItems()
        }
    }

    private fun observeItems() {
        viewModelScope.launch {
            combine(
                trashRepository.trashItemsFlow,
                trashRepository.trashTotalBytesFlow
            ) { entities, _ -> entities }
                .collect { entities ->
                    val now = System.currentTimeMillis()
                    val rows = entities.map { it.toRowUi(now) }
                    val byId = rows.associateBy { it.id }
                    _uiState.update { state ->
                        state.copy(
                            items = rows,
                            totalBytes = rows.sumOf { it.size },
                            isLoading = false,
                            // A selection must never point at a row that no longer exists.
                            selectedIds = TrashSelectionPolicy.retainExisting(
                                state.selectedIds,
                                byId.keys
                            ),
                            // Same for the preview: a restored or purged photo closes it.
                            previewItem = state.previewItem?.let { byId[it.id] }
                        )
                    }
                }
        }
    }

    private fun TrashItemEntity.toRowUi(now: Long) = TrashRowUi(
        id = id,
        displayName = displayName,
        albumName = TrashPathHelper.originalAlbumName(originalPath),
        originalPath = originalPath,
        trashPath = trashPath,
        mimeType = mimeType,
        size = size,
        isVideo = isVideo,
        deletedAt = deletedAt,
        remainingDays = TrashPathHelper.remainingDays(expiresAt, now)
    )

    // -------------------------------------------------------------- preview

    /** Opens the full-screen preview of [row] without touching the selection. */
    fun openPreview(row: TrashRowUi) = _uiState.update { it.copy(previewItem = row) }

    fun closePreview() = _uiState.update { it.copy(previewItem = null) }

    // ------------------------------------------------------------- selection

    /**
     * One tap on a grid cell - the single entry point the grid uses.
     *
     * Outside multi-select mode a tap means "show me this photo", so it opens the preview and
     * leaves the selection alone; inside it, a tap is the usual tick / untick. Deciding here rather
     * than in the composable keeps the two modes from drifting apart.
     */
    fun onItemTapped(id: Long) {
        val state = _uiState.value
        if (TrashSelectionPolicy.isSelectionMode(state.selectedIds)) {
            toggleSelection(id)
        } else {
            val row = state.items.firstOrNull { it.id == id } ?: return
            openPreview(row)
        }
    }

    /** Long press: enter multi-select mode with [id] selected. */
    fun enterSelection(id: Long) = _uiState.update { state ->
        state.copy(
            selectedIds = TrashSelectionPolicy.enter(state.selectedIds, id),
            // The preview must not stay on top of the selection mode it just left.
            previewItem = if (state.previewItem?.id == id) null else state.previewItem
        )
    }

    /** Ticks or unticks one row; emptying the set leaves multi-select mode. */
    fun toggleSelection(id: Long) = _uiState.update { state ->
        state.copy(selectedIds = TrashSelectionPolicy.toggle(state.selectedIds, id))
    }

    fun clearSelection() = _uiState.update { it.copy(selectedIds = emptySet()) }

    fun selectAll() = _uiState.update { state ->
        state.copy(
            selectedIds = TrashSelectionPolicy.toggleAll(
                state.selectedIds,
                state.items.map { it.id }
            )
        )
    }

    // --------------------------------------------------------------- actions

    fun restoreSelected() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        restore(ids)
    }

    /** Restores the photo in the preview and closes it once the file is back in place. */
    fun restoreSingle(id: Long) = restore(listOf(id))

    private fun restore(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.restoreItems(ids)
            _uiState.update { state ->
                state.copy(
                    selectedIds = emptySet(),
                    // Only a successful restore closes the preview: on a failure the photo is
                    // still in the bin, and dropping the viewer would look like it vanished.
                    previewItem = state.previewItem?.takeIf { result.succeeded == 0 || it.id !in ids },
                    feedback = if (result.succeeded == 0) {
                        TrashFeedback.RestoreFailed
                    } else {
                        TrashFeedback.Restored(result.succeeded, result.failed)
                    }
                )
            }
        }
    }

    fun requestDeleteSelected() = requestDelete(_uiState.value.selectedIds.toList(), fromPreview = false)

    /** Permanent deletion of the photo in the preview, through the same confirmation dialog. */
    fun requestDeleteSingle(row: TrashRowUi) = requestDelete(listOf(row.id), fromPreview = true)

    private fun requestDelete(ids: List<Long>, fromPreview: Boolean) {
        if (ids.isEmpty()) return
        _uiState.update {
            it.copy(
                showDeleteConfirm = true,
                pendingDeleteIds = ids,
                pendingDeleteFromPreview = fromPreview
            )
        }
    }

    fun dismissDeleteConfirm() = _uiState.update {
        it.copy(showDeleteConfirm = false, pendingDeleteIds = emptyList(), pendingDeleteFromPreview = false)
    }

    fun confirmDeleteSelected() {
        val ids = _uiState.value.pendingDeleteIds
        _uiState.update {
            it.copy(showDeleteConfirm = false, pendingDeleteIds = emptyList(), pendingDeleteFromPreview = false)
        }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result: TrashBatchResult = trashRepository.permanentlyDeleteItems(ids)
            _uiState.update { state ->
                state.copy(
                    selectedIds = emptySet(),
                    previewItem = state.previewItem?.takeIf { it.id !in ids },
                    feedback = TrashFeedback.Deleted(result.succeeded, result.failed)
                )
            }
        }
    }

    fun requestEmptyTrash() {
        if (_uiState.value.items.isEmpty()) return
        _uiState.update { it.copy(showEmptyTrashConfirm = true) }
    }

    fun dismissEmptyTrashConfirm() = _uiState.update { it.copy(showEmptyTrashConfirm = false) }

    fun confirmEmptyTrash() {
        _uiState.update { it.copy(showEmptyTrashConfirm = false) }
        viewModelScope.launch {
            val result = trashRepository.emptyTrash()
            _uiState.update {
                it.copy(
                    selectedIds = emptySet(),
                    previewItem = null,
                    feedback = TrashFeedback.Emptied(result.succeeded, result.failed)
                )
            }
        }
    }

    fun feedbackShown() = _uiState.update { it.copy(feedback = null) }
}
