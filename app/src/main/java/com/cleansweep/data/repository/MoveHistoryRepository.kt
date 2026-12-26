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

package com.cleansweep.data.repository

import android.util.Log
import com.cleansweep.data.db.dao.MoveHistoryDao
import com.cleansweep.data.db.entity.MoveHistoryEntity
import com.cleansweep.domain.history.MoveHistoryPolicy
import com.cleansweep.domain.mover.MoveVerificationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistence facade for `move_history`.
 *
 * Ensures only landing-verified, non-no-op moves are recorded, keeps the table bounded to
 * [MoveHistoryEntity.MAX_RETAINED_RECORDS], and exposes reactive queries/search plus revert marking.
 */
@Singleton
class MoveHistoryRepository @Inject constructor(
    private val moveHistoryDao: MoveHistoryDao
) {

    private val logTag = "MoveHistoryRepo"

    /** Every history row, newest first. */
    val allHistoryFlow: Flow<List<MoveHistoryEntity>> = moveHistoryDao.observeAll()

    /** Total count of recorded move rows (including reverted ones). */
    val totalCountFlow: Flow<Int> = moveHistoryDao.observeTotalCount()

    /** Count of moves that have not yet been reverted. */
    val activeCountFlow: Flow<Int> = moveHistoryDao.observeActiveCount()

    /** Reactive search over file name, source album, target album, and optional task name. */
    fun observeHistory(query: String): Flow<List<MoveHistoryEntity>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            moveHistoryDao.observeAll()
        } else {
            moveHistoryDao.search(trimmed)
        }
    }

    /** Looks up active (not yet reverted) records belonging to [batchId]. */
    suspend fun getActiveByBatchId(batchId: String): List<MoveHistoryEntity> =
        withContext(Dispatchers.IO) {
            moveHistoryDao.getActiveByBatchId(batchId)
        }

    /** Looks up records by their primary keys. */
    suspend fun getByIds(ids: List<Long>): List<MoveHistoryEntity> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) emptyList() else moveHistoryDao.getByIds(ids)
        }

    /**
     * Records all landing-verified moves from one apply batch under a shared [batchId].
     *
     * Failed moves, no-op moves, and outcomes without [MoveVerificationPolicy.ResultCode.VERIFIED]
     * are filtered out defensively here as well as at the call site.
     *
     * @return the number of rows inserted.
     */
    suspend fun recordVerifiedMoves(
        outcomes: List<MediaMoveRepository.MoveOutcome>,
        noOpPaths: Set<String>,
        taskId: Long?,
        taskName: String?,
        batchId: String = UUID.randomUUID().toString(),
        movedAt: Long = System.currentTimeMillis(),
        maxRetainedRows: Int = MoveHistoryEntity.MAX_RETAINED_RECORDS
    ): Int {
        if (outcomes.isEmpty()) return 0
        val candidates = outcomes.map { outcome ->
            val resulting = outcome.resultingItem
            MoveHistoryPolicy.RecordCandidate(
                sourcePath = outcome.sourcePath,
                targetPath = resulting?.id,
                fileName = resulting?.displayName.orEmpty(),
                mimeType = resulting?.mimeType.orEmpty(),
                isVideo = resulting?.isVideo == true,
                fileSize = resulting?.size ?: 0L,
                successful = outcome.successful,
                hasResultingItem = resulting != null,
                isNoOp = outcome.sourcePath in noOpPaths,
                verificationCode = outcome.verificationCode
            )
        }
        return recordCandidates(
            candidates = candidates,
            taskId = taskId,
            taskName = taskName,
            batchId = batchId,
            movedAt = movedAt,
            maxRetainedRows = maxRetainedRows
        )
    }

    /**
     * Pure-JVM testable entry point behind [recordVerifiedMoves].
     *
     * Filters [candidates] through [MoveHistoryPolicy.shouldRecord], persists accepted rows under
     * [batchId], and prunes the oldest rows beyond [maxRetainedRows] in one transaction.
     */
    suspend fun recordCandidates(
        candidates: List<MoveHistoryPolicy.RecordCandidate>,
        taskId: Long?,
        taskName: String?,
        batchId: String = UUID.randomUUID().toString(),
        movedAt: Long = System.currentTimeMillis(),
        maxRetainedRows: Int = MoveHistoryEntity.MAX_RETAINED_RECORDS
    ): Int = withContext(Dispatchers.IO) {
        val verified = MoveHistoryPolicy.filterRecordable(candidates)
        if (verified.isEmpty()) return@withContext 0

        val entities = verified.map { candidate ->
            val targetPath = candidate.targetPath!!
            MoveHistoryEntity(
                batchId = batchId,
                sourcePath = candidate.sourcePath,
                sourceFolderName = MoveHistoryPolicy.folderNameFromPath(candidate.sourcePath),
                targetPath = targetPath,
                targetFolderName = MoveHistoryPolicy.folderNameFromPath(targetPath),
                fileName = candidate.fileName.ifBlank {
                    targetPath.substringAfterLast('/')
                },
                mimeType = candidate.mimeType.ifBlank {
                    if (candidate.isVideo) "video/mp4" else "image/jpeg"
                },
                isVideo = candidate.isVideo,
                fileSize = candidate.fileSize.coerceAtLeast(0L),
                taskId = taskId?.takeIf { it > 0L },
                taskName = taskName?.trim()?.takeIf { it.isNotEmpty() },
                movedAt = movedAt,
                revertedAt = null
            )
        }

        val limit = MoveHistoryPolicy.sanitizeRetentionLimit(maxRetainedRows)
        moveHistoryDao.insertAndPrune(entities, limit)
        logDebug("Recorded ${entities.size} verified move(s) under batch $batchId (cap=$limit).")
        entities.size
    }

    /** Marks the given record IDs as reverted with timestamp [revertedAt]. */
    suspend fun markReverted(
        ids: List<Long>,
        revertedAt: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        moveHistoryDao.markReverted(ids, revertedAt)
        logDebug("Marked ${ids.size} move history record(s) as reverted.")
    }

    /**
     * Deletes every row in `move_history`.
     *
     * Never touches any photo or video file on disk.
     */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        moveHistoryDao.deleteAll()
        logDebug("Cleared all move history records.")
    }

    private fun logDebug(message: String) {
        // Safe in pure JVM unit tests where android.util.Log is stubbed.
        runCatching { Log.d(logTag, message) }
    }
}
