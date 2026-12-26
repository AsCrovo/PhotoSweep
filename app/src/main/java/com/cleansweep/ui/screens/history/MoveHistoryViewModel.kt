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

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.R
import com.cleansweep.data.db.entity.MoveHistoryEntity
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.MediaMoveRepository
import com.cleansweep.data.repository.MoveHistoryRepository
import com.cleansweep.data.repository.MoveMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.domain.history.MoveHistoryPolicy
import com.cleansweep.domain.mover.MoveVerificationPolicy
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.trash.TrashPathHelper
import com.cleansweep.util.FileOperationsHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/** One move history record enriched with live disk presence checks for safe UI rendering. */
data class MoveHistoryRowUi(
    val id: Long,
    val batchId: String,
    val sourcePath: String,
    val sourceFolderName: String,
    val targetPath: String,
    val targetFolderName: String,
    val fileName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val fileSize: Long,
    val taskId: Long?,
    val taskName: String?,
    val movedAt: Long,
    val revertedAt: Long?,
    val targetExistsOnDisk: Boolean,
    val sourceExistsOnDisk: Boolean
) {
    val isReverted: Boolean get() = revertedAt != null
    val canRevert: Boolean get() = !isReverted && targetExistsOnDisk
    val isMissingAtTarget: Boolean get() = !isReverted && !targetExistsOnDisk
    val formattedSize: String get() = TrashPathHelper.formatSize(fileSize)

    /** Best existing path for Coil thumbnail loading, or `null` when neither location exists. */
    val thumbnailPath: String?
        get() = when {
            isReverted && sourceExistsOnDisk -> sourcePath
            targetExistsOnDisk -> targetPath
            isReverted && targetExistsOnDisk -> targetPath
            else -> null
        }
}

/** Date section containing one or more move batches. */
data class MoveHistoryDateSectionUi(
    val date: LocalDate,
    val batches: List<MoveHistoryPolicy.BatchGroup<MoveHistoryRowUi>>
)

/** Confirmation payload for reverting an entire batch. */
data class PendingBatchRevertConfirm(
    val batchId: String,
    val revertibleCount: Int
)

/** Typed snackbar feedback so messages stay localized. */
sealed interface MoveHistoryFeedback {
    data class Reverted(val succeeded: Int) : MoveHistoryFeedback
    data class Partial(val succeeded: Int, val failed: Int, val reason: String) : MoveHistoryFeedback
    data class Failed(val reason: String) : MoveHistoryFeedback
    data object Cancelled : MoveHistoryFeedback
    data object WriteRequestFailed : MoveHistoryFeedback
    data object MissingFile : MoveHistoryFeedback
    data object InvalidSource : MoveHistoryFeedback
    data object Cleared : MoveHistoryFeedback
}

data class MoveHistoryUiState(
    val isLoading: Boolean = true,
    val searchQuery: String = "",
    val totalCount: Int = 0,
    val activeCount: Int = 0,
    val revertedCount: Int = 0,
    val sections: List<MoveHistoryDateSectionUi> = emptyList(),
    val isReverting: Boolean = false,
    val detailItem: MoveHistoryRowUi? = null,
    val showClearConfirm: Boolean = false,
    val batchRevertConfirm: PendingBatchRevertConfirm? = null,
    val pendingWriteRequest: IntentSender? = null,
    val feedback: MoveHistoryFeedback? = null
) {
    val isEmpty: Boolean get() = !isLoading && sections.isEmpty()
    val hasSearchQuery: Boolean get() = searchQuery.isNotBlank()
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class MoveHistoryViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val moveHistoryRepository: MoveHistoryRepository,
    private val mediaMoveRepository: MediaMoveRepository,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val fileOperationsHelper: FileOperationsHelper
) : ViewModel() {

    private val _uiState = MutableStateFlow(MoveHistoryUiState())
    val uiState: StateFlow<MoveHistoryUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    private val _diskRefreshTick = MutableStateFlow(0L)

    /** Pending move-back batch waiting on an API 30+ `createWriteRequest` confirmation. */
    private data class PendingRevertExecution(
        val entriesByCurrentPath: Map<String, MoveHistoryEntity>,
        val preparedMoves: MediaMoveRepository.PreparedMoves
    )

    private var pendingRevertExecution: PendingRevertExecution? = null

    init {
        observeHistory()
    }

    private fun observeHistory() {
        viewModelScope.launch {
            val filteredEntries = _searchQuery
                .debounce(120L)
                .distinctUntilChanged()
                .flatMapLatest { query -> moveHistoryRepository.observeHistory(query) }

            combine(
                filteredEntries,
                moveHistoryRepository.allHistoryFlow,
                _diskRefreshTick
            ) { matching, allRows, _ ->
                Triple(matching, allRows, _searchQuery.value)
            }.collect { (matching, allRows, _) ->
                val rows = withContext(Dispatchers.IO) {
                    matching.map { entity -> entity.toRowUi() }
                }
                val sections = MoveHistoryPolicy.groupByDateAndBatch(
                    items = rows,
                    batchIdOf = { it.batchId },
                    movedAtOf = { it.movedAt },
                    taskNameOf = { it.taskName },
                    isRevertedOf = { it.isReverted },
                    targetExistsOf = { it.targetExistsOnDisk }
                ).map { section ->
                    MoveHistoryDateSectionUi(
                        date = section.date,
                        batches = section.batches
                    )
                }

                val activeTotal = allRows.count { !it.isReverted }
                val revertedTotal = allRows.size - activeTotal

                _uiState.update { state ->
                    val updatedDetail = state.detailItem?.let { current ->
                        rows.firstOrNull { it.id == current.id }
                    }
                    state.copy(
                        isLoading = false,
                        totalCount = allRows.size,
                        activeCount = activeTotal,
                        revertedCount = revertedTotal,
                        sections = sections,
                        detailItem = updatedDetail
                    )
                }
            }
        }
    }

    private fun MoveHistoryEntity.toRowUi(): MoveHistoryRowUi {
        val targetExists = runCatching {
            val f = File(targetPath)
            f.exists() && f.isFile
        }.getOrDefault(false)
        val sourceExists = runCatching {
            val f = File(sourcePath)
            f.exists() && f.isFile
        }.getOrDefault(false)
        return MoveHistoryRowUi(
            id = id,
            batchId = batchId,
            sourcePath = sourcePath,
            sourceFolderName = sourceFolderName,
            targetPath = targetPath,
            targetFolderName = targetFolderName,
            fileName = fileName,
            mimeType = mimeType,
            isVideo = isVideo,
            fileSize = fileSize,
            taskId = taskId,
            taskName = taskName,
            movedAt = movedAt,
            revertedAt = revertedAt,
            targetExistsOnDisk = targetExists,
            sourceExistsOnDisk = sourceExists
        )
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearSearchQuery() {
        onSearchQueryChanged("")
    }

    fun refreshFilePresence() {
        _diskRefreshTick.update { it + 1L }
    }

    fun openDetail(row: MoveHistoryRowUi) {
        _uiState.update { it.copy(detailItem = row) }
    }

    fun closeDetail() {
        _uiState.update { it.copy(detailItem = null) }
    }

    // ------------------------------------------------------------- clear records

    fun requestClearAll() {
        if (_uiState.value.totalCount == 0) return
        _uiState.update { it.copy(showClearConfirm = true) }
    }

    fun dismissClearAll() {
        _uiState.update { it.copy(showClearConfirm = false) }
    }

    fun confirmClearAll() {
        _uiState.update { it.copy(showClearConfirm = false, detailItem = null) }
        viewModelScope.launch {
            moveHistoryRepository.clearAll()
            _uiState.update { it.copy(feedback = MoveHistoryFeedback.Cleared) }
        }
    }

    // ------------------------------------------------------------ revert actions

    fun revertSingle(row: MoveHistoryRowUi) {
        if (_uiState.value.isReverting) return
        if (row.isReverted) return
        if (!row.targetExistsOnDisk) {
            _uiState.update { it.copy(feedback = MoveHistoryFeedback.MissingFile) }
            return
        }
        viewModelScope.launch {
            val entities = moveHistoryRepository.getByIds(listOf(row.id))
            prepareAndStartRevert(entities)
        }
    }

    fun requestRevertBatch(batch: MoveHistoryPolicy.BatchGroup<MoveHistoryRowUi>) {
        if (_uiState.value.isReverting) return
        if (!batch.canRevertBatch) {
            _uiState.update { it.copy(feedback = MoveHistoryFeedback.MissingFile) }
            return
        }
        _uiState.update {
            it.copy(
                batchRevertConfirm = PendingBatchRevertConfirm(
                    batchId = batch.batchId,
                    revertibleCount = batch.revertibleCount
                )
            )
        }
    }

    fun dismissBatchRevertConfirm() {
        _uiState.update { it.copy(batchRevertConfirm = null) }
    }

    fun confirmBatchRevert() {
        val confirm = _uiState.value.batchRevertConfirm ?: return
        _uiState.update { it.copy(batchRevertConfirm = null) }
        if (_uiState.value.isReverting) return
        viewModelScope.launch {
            val entities = moveHistoryRepository.getActiveByBatchId(confirm.batchId)
            prepareAndStartRevert(entities)
        }
    }

    private suspend fun prepareAndStartRevert(entities: List<MoveHistoryEntity>) {
        if (entities.isEmpty()) {
            _uiState.update { it.copy(feedback = MoveHistoryFeedback.MissingFile) }
            return
        }

        _uiState.update { it.copy(isReverting = true) }

        val split = withContext(Dispatchers.IO) {
            MoveHistoryPolicy.splitForRevert(
                items = entities,
                isReverted = { it.isReverted },
                targetExists = { entry ->
                    runCatching {
                        val f = File(entry.targetPath)
                        f.exists() && f.isFile
                    }.getOrDefault(false)
                }
            )
        }

        if (split.revertible.isEmpty()) {
            refreshFilePresence()
            _uiState.update {
                it.copy(
                    isReverting = false,
                    feedback = MoveHistoryFeedback.MissingFile
                )
            }
            return
        }

        val moveItems = mutableListOf<MediaMoveRepository.MoveItem>()
        val entriesByPath = LinkedHashMap<String, MoveHistoryEntity>()
        var invalidSourceCount = 0

        split.revertible.forEach { entry ->
            val originalFolder = MoveHistoryPolicy.resolveOriginalFolderPath(entry.sourcePath)
            if (originalFolder == null) {
                invalidSourceCount++
                return@forEach
            }
            val currentFile = File(entry.targetPath)
            val currentFolder = MoveHistoryPolicy.parentFolderPath(entry.targetPath)
            val mediaItem = MediaItem(
                id = entry.targetPath,
                uri = Uri.fromFile(currentFile),
                displayName = entry.fileName.ifBlank { currentFile.name },
                mimeType = entry.mimeType.ifBlank {
                    if (entry.isVideo) "video/mp4" else "image/jpeg"
                },
                dateAdded = entry.movedAt,
                dateModified = currentFile.lastModified().takeIf { it > 0L } ?: entry.movedAt,
                size = currentFile.length().takeIf { it > 0L } ?: entry.fileSize,
                bucketId = currentFolder,
                bucketName = entry.targetFolderName.ifBlank {
                    MoveHistoryPolicy.folderNameFromPath(entry.targetPath)
                },
                isVideo = entry.isVideo,
                width = 0,
                height = 0
            )
            moveItems += MediaMoveRepository.MoveItem(
                item = mediaItem,
                targetFolderPath = originalFolder
            )
            entriesByPath[entry.targetPath] = entry
        }

        if (moveItems.isEmpty()) {
            _uiState.update {
                it.copy(
                    isReverting = false,
                    feedback = if (invalidSourceCount > 0) {
                        MoveHistoryFeedback.InvalidSource
                    } else {
                        MoveHistoryFeedback.MissingFile
                    }
                )
            }
            return
        }

        val moveMode = preferencesRepository.moveModeFlow.first()
        val prepared = mediaMoveRepository.prepareMoves(
            moves = moveItems,
            atomic = moveMode == MoveMode.MEDIA_STORE_ATOMIC
        )

        if (prepared.needsWriteRequest && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sender = mediaMoveRepository.createWriteRequest(prepared.atomicUris)
            if (sender == null) {
                Log.e(logTag, "createWriteRequest returned null for revert batch of ${prepared.atomicUris.size} URI(s)")
                _uiState.update {
                    it.copy(
                        isReverting = false,
                        feedback = MoveHistoryFeedback.WriteRequestFailed
                    )
                }
                return
            }
            pendingRevertExecution = PendingRevertExecution(entriesByPath, prepared)
            _uiState.update { it.copy(pendingWriteRequest = sender) }
            return
        }

        executePreparedRevert(entriesByPath, prepared)
    }

    fun onWriteRequestLaunched() {
        _uiState.update { it.copy(pendingWriteRequest = null) }
    }

    fun onWriteRequestConfirmed() {
        val pending = pendingRevertExecution ?: run {
            _uiState.update { it.copy(isReverting = false, pendingWriteRequest = null) }
            return
        }
        pendingRevertExecution = null
        viewModelScope.launch {
            executePreparedRevert(pending.entriesByCurrentPath, pending.preparedMoves)
        }
    }

    fun onWriteRequestCancelled() {
        pendingRevertExecution = null
        _uiState.update {
            it.copy(
                isReverting = false,
                pendingWriteRequest = null,
                feedback = MoveHistoryFeedback.Cancelled
            )
        }
    }

    private suspend fun executePreparedRevert(
        entriesByPath: Map<String, MoveHistoryEntity>,
        preparedMoves: MediaMoveRepository.PreparedMoves
    ) {
        try {
            val batchOutcome = mediaMoveRepository.executeMoves(preparedMoves)
            val noOpPaths = preparedMoves.noOps.map { it.sourcePath }.toSet()

            val verifiedOutcomes = batchOutcome.outcomes.filter { outcome ->
                outcome.successful &&
                    outcome.resultingItem != null &&
                    outcome.verificationCode == MoveVerificationPolicy.ResultCode.VERIFIED &&
                    outcome.sourcePath !in noOpPaths
            }
            val failedOutcomes = batchOutcome.outcomes.filterNot { it.successful }

            val revertedIds = verifiedOutcomes.mapNotNull { outcome ->
                entriesByPath[outcome.sourcePath]?.id
            }
            if (revertedIds.isNotEmpty()) {
                moveHistoryRepository.markReverted(revertedIds)
                mediaRepository.invalidateMediaCache(null)
            }

            // Repair stale MediaStore rows or trigger a batched scan for file-level moves only.
            val fileLevelMoved = verifiedOutcomes.filter { it.usedFileLevelMove }
            if (fileLevelMoved.isNotEmpty()) {
                val pathsToScan = mutableListOf<String>()
                fileLevelMoved.forEach { outcome ->
                    val entry = entriesByPath[outcome.sourcePath]
                    val newPath = outcome.resultingItem?.id ?: return@forEach
                    val repaired = mediaMoveRepository.tryUpdateStaleRow(
                        oldPath = outcome.sourcePath,
                        newPath = newPath,
                        isVideo = entry?.isVideo == true
                    )
                    if (!repaired) {
                        pathsToScan += outcome.sourcePath
                        pathsToScan += newPath
                    }
                }
                if (pathsToScan.isNotEmpty()) {
                    fileOperationsHelper.scanPaths(pathsToScan.distinct())
                }
            }

            val dominantFailureCode = MoveVerificationPolicy.dominantFailureCode(
                failedOutcomes.mapNotNull { outcome ->
                    outcome.verificationCode
                        ?: if (MoveVerificationPolicy.isProviderFailure(outcome.failureReason)) {
                            MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
                        } else {
                            null
                        }
                }
            )
            val failureReason = localizedFailureReason(dominantFailureCode)

            val feedback = when {
                revertedIds.isNotEmpty() && failedOutcomes.isEmpty() ->
                    MoveHistoryFeedback.Reverted(revertedIds.size)
                revertedIds.isNotEmpty() ->
                    MoveHistoryFeedback.Partial(revertedIds.size, failedOutcomes.size, failureReason)
                else ->
                    MoveHistoryFeedback.Failed(failureReason)
            }

            refreshFilePresence()
            _uiState.update {
                it.copy(
                    isReverting = false,
                    feedback = feedback
                )
            }
        } catch (e: Exception) {
            Log.e(logTag, "Revert execution failed", e)
            refreshFilePresence()
            _uiState.update {
                it.copy(
                    isReverting = false,
                    feedback = MoveHistoryFeedback.Failed(
                        context.getString(R.string.move_fail_reason_generic)
                    )
                )
            }
        }
    }

    private fun localizedFailureReason(code: MoveVerificationPolicy.ResultCode?): String =
        context.getString(
            when (code) {
                MoveVerificationPolicy.ResultCode.SOURCE_STILL_EXISTS -> R.string.move_fail_reason_source_still_exists
                MoveVerificationPolicy.ResultCode.DEST_MISSING,
                MoveVerificationPolicy.ResultCode.DEST_NOT_A_FILE -> R.string.move_fail_reason_dest_missing
                MoveVerificationPolicy.ResultCode.WRONG_TARGET_FOLDER,
                MoveVerificationPolicy.ResultCode.RELATIVE_PATH_MISMATCH -> R.string.move_fail_reason_wrong_folder
                MoveVerificationPolicy.ResultCode.SIZE_MISMATCH -> R.string.move_fail_reason_size_mismatch
                MoveVerificationPolicy.ResultCode.SOURCE_DELETE_FAILED -> R.string.move_fail_reason_source_delete_failed
                MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED -> R.string.move_fail_reason_provider_rejected
                else -> R.string.move_fail_reason_generic
            }
        )

    fun feedbackShown() {
        _uiState.update { it.copy(feedback = null) }
    }

    private companion object {
        const val logTag = "MoveHistoryVM"
    }
}
