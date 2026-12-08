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
import com.cleansweep.data.repository.TrashRepository
import com.cleansweep.domain.trash.TrashPathHelper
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
    val albumName: String,
    val trashPath: String,
    val mimeType: String,
    val size: Long,
    val isVideo: Boolean,
    val deletedAt: Long,
    /** Whole days left before the automatic cleanup; 0 means "today is the last day". */
    val remainingDays: Int
)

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
    val showEmptyTrashConfirm: Boolean = false,
    val showDeleteConfirm: Boolean = false,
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
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val allSelected: Boolean get() = items.isNotEmpty() && selectedIds.size == items.size
    val isEmpty: Boolean get() = !isLoading && items.isEmpty()

    /** True when an empty bin is the expected outcome rather than a bug. */
    val bypassesAppTrash: Boolean get() = deleteMode != DeleteMode.APP_TRASH
}

/**
 * Backs the in-app recycle bin page.
 *
 * The bin is a plain Room table plus a hidden directory, so the view model only has to fold the
 * two flows into one screen state, keep the selection valid, and forward restore / delete / empty
 * to [TrashRepository]. Expired rows and rows whose file vanished are purged on entry.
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
                    _uiState.update { state ->
                        state.copy(
                            items = rows,
                            totalBytes = rows.sumOf { it.size },
                            isLoading = false,
                            // A selection must never point at a row that no longer exists.
                            selectedIds = state.selectedIds.intersect(rows.map { it.id }.toSet())
                        )
                    }
                }
        }
    }

    private fun TrashItemEntity.toRowUi(now: Long) = TrashRowUi(
        id = id,
        displayName = displayName,
        albumName = TrashPathHelper.originalAlbumName(originalPath),
        trashPath = trashPath,
        mimeType = mimeType,
        size = size,
        isVideo = isVideo,
        deletedAt = deletedAt,
        remainingDays = TrashPathHelper.remainingDays(expiresAt, now)
    )

    // ------------------------------------------------------------- selection

    fun toggleSelection(id: Long) {
        _uiState.update { state ->
            val next = if (state.selectedIds.contains(id)) {
                state.selectedIds - id
            } else {
                state.selectedIds + id
            }
            state.copy(selectedIds = next)
        }
    }

    fun clearSelection() = _uiState.update { it.copy(selectedIds = emptySet()) }

    fun selectAll() = _uiState.update { state ->
        if (state.allSelected) {
            state.copy(selectedIds = emptySet())
        } else {
            state.copy(selectedIds = state.items.map { it.id }.toSet())
        }
    }

    // --------------------------------------------------------------- actions

    fun restoreSelected() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.restoreItems(ids)
            _uiState.update {
                it.copy(
                    selectedIds = emptySet(),
                    feedback = if (result.succeeded == 0) {
                        TrashFeedback.RestoreFailed
                    } else {
                        TrashFeedback.Restored(result.succeeded, result.failed)
                    }
                )
            }
        }
    }

    fun requestDeleteSelected() {
        if (_uiState.value.selectedIds.isEmpty()) return
        _uiState.update { it.copy(showDeleteConfirm = true) }
    }

    fun dismissDeleteConfirm() = _uiState.update { it.copy(showDeleteConfirm = false) }

    fun confirmDeleteSelected() {
        val ids = _uiState.value.selectedIds.toList()
        _uiState.update { it.copy(showDeleteConfirm = false) }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.permanentlyDeleteItems(ids)
            _uiState.update {
                it.copy(
                    selectedIds = emptySet(),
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
                    feedback = TrashFeedback.Emptied(result.succeeded, result.failed)
                )
            }
        }
    }

    fun feedbackShown() = _uiState.update { it.copy(feedback = null) }
}
