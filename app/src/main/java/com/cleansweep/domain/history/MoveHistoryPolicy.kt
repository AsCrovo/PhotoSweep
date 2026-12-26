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

package com.cleansweep.domain.history

import com.cleansweep.domain.mover.MoveVerificationPolicy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure JVM rules for deciding which moves belong in `move_history`, how records are searched
 * and grouped by date/batch, and how revert candidates are validated.
 */
object MoveHistoryPolicy {

    /** Maximum number of rows retained in `move_history`. */
    const val MAX_RETAINED_ROWS: Int = 5000

    /** One move outcome submitted for potential history persistence. */
    data class RecordCandidate(
        val sourcePath: String,
        val targetPath: String?,
        val fileName: String,
        val mimeType: String,
        val isVideo: Boolean,
        val fileSize: Long,
        val successful: Boolean,
        val hasResultingItem: Boolean,
        val isNoOp: Boolean,
        val verificationCode: MoveVerificationPolicy.ResultCode?
    )

    /** Pure representation of one history row for grouping, filtering, and revert planning. */
    data class EntrySnapshot(
        val id: Long,
        val batchId: String,
        val sourcePath: String,
        val sourceFolderName: String,
        val targetPath: String,
        val targetFolderName: String,
        val fileName: String,
        val taskName: String?,
        val movedAt: Long,
        val revertedAt: Long?,
        val targetExistsOnDisk: Boolean
    ) {
        val isReverted: Boolean get() = revertedAt != null
    }

    /** A batch card shown under a date section header. */
    data class BatchGroup<T>(
        val batchId: String,
        val movedAt: Long,
        val taskName: String?,
        val items: List<T>,
        val activeCount: Int,
        val revertibleCount: Int,
        val missingCount: Int,
        val revertedCount: Int
    ) {
        val canRevertBatch: Boolean get() = revertibleCount > 0
        val allReverted: Boolean get() = items.isNotEmpty() && revertedCount == items.size
    }

    /** A date section grouping one or more move batches in descending chronological order. */
    data class DateSection<T>(
        val date: LocalDate,
        val batches: List<BatchGroup<T>>
    )

    /** Result of splitting selected history rows into actionable vs non-actionable revert sets. */
    data class RevertSplit<T>(
        val revertible: List<T>,
        val alreadyReverted: List<T>,
        val missingTarget: List<T>
    )

    /**
     * Returns true only for real, landing-verified moves.
     *
     * Explicitly rejects:
     *  - failed moves
     *  - moves without a verified resulting item
     *  - same-folder no-ops
     *  - outcomes whose verification code is missing or anything other than [MoveVerificationPolicy.ResultCode.VERIFIED]
     *  - identical source and target paths
     */
    fun shouldRecord(candidate: RecordCandidate): Boolean {
        if (!candidate.successful || !candidate.hasResultingItem || candidate.isNoOp) return false
        if (candidate.verificationCode != MoveVerificationPolicy.ResultCode.VERIFIED) return false
        val src = candidate.sourcePath.trim()
        val dst = candidate.targetPath?.trim().orEmpty()
        if (src.isEmpty() || dst.isEmpty()) return false
        if (src == dst) return false
        return true
    }

    /** Filters [candidates] to only the verified moves that should be inserted into `move_history`. */
    fun filterRecordable(candidates: List<RecordCandidate>): List<RecordCandidate> =
        candidates.filter(::shouldRecord)

    /** Extracts the immediate parent directory path of an absolute file path. */
    fun parentFolderPath(filePath: String): String {
        val normalized = filePath.trim().trimEnd('/')
        val idx = normalized.lastIndexOf('/')
        return if (idx > 0) normalized.substring(0, idx) else ""
    }

    /** Extracts the human-readable album name (parent directory name) from a file path. */
    fun folderNameFromPath(filePath: String): String {
        val parent = parentFolderPath(filePath)
        if (parent.isEmpty()) return ""
        return parent.substringAfterLast('/').ifBlank { parent }
    }

    /** Case-insensitive match against file name, source album, target album, or task title. */
    fun matchesQuery(
        fileName: String,
        sourceFolderName: String,
        targetFolderName: String,
        taskName: String?,
        query: String
    ): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true
        return fileName.contains(trimmed, ignoreCase = true) ||
            sourceFolderName.contains(trimmed, ignoreCase = true) ||
            targetFolderName.contains(trimmed, ignoreCase = true) ||
            (!taskName.isNullOrBlank() && taskName.contains(trimmed, ignoreCase = true))
    }

    /** Returns a safe retention cap (never negative; falls back to [MAX_RETAINED_ROWS] if <= 0). */
    fun sanitizeRetentionLimit(maxRows: Int): Int =
        if (maxRows > 0) maxRows else MAX_RETAINED_ROWS

    /**
     * Splits history rows into those that can actually be moved back right now, those already
     * reverted, and those whose file is missing from the target path on disk.
     */
    fun <T> splitForRevert(
        items: List<T>,
        isReverted: (T) -> Boolean,
        targetExists: (T) -> Boolean
    ): RevertSplit<T> {
        val revertible = mutableListOf<T>()
        val alreadyReverted = mutableListOf<T>()
        val missing = mutableListOf<T>()
        items.forEach { item ->
            when {
                isReverted(item) -> alreadyReverted += item
                !targetExists(item) -> missing += item
                else -> revertible += item
            }
        }
        return RevertSplit(
            revertible = revertible,
            alreadyReverted = alreadyReverted,
            missingTarget = missing
        )
    }

    /**
     * Groups rows by local calendar date (descending) and then by `batchId` (descending by latest
     * `movedAt` within each batch).
     */
    fun <T> groupByDateAndBatch(
        items: List<T>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        batchIdOf: (T) -> String,
        movedAtOf: (T) -> Long,
        taskNameOf: (T) -> String?,
        isRevertedOf: (T) -> Boolean,
        targetExistsOf: (T) -> Boolean
    ): List<DateSection<T>> {
        if (items.isEmpty()) return emptyList()

        val sorted = items.sortedByDescending(movedAtOf)
        val byDate = LinkedHashMap<LocalDate, MutableMap<String, MutableList<T>>>()

        sorted.forEach { item ->
            val date = Instant.ofEpochMilli(movedAtOf(item)).atZone(zoneId).toLocalDate()
            val batches = byDate.getOrPut(date) { LinkedHashMap() }
            batches.getOrPut(batchIdOf(item)) { mutableListOf() }.add(item)
        }

        return byDate.entries
            .sortedByDescending { it.key }
            .map { (date, batchMap) ->
                val batchGroups = batchMap.entries
                    .map { (batchId, rows) ->
                        val active = rows.count { !isRevertedOf(it) }
                        val reverted = rows.size - active
                        val revertible = rows.count { !isRevertedOf(it) && targetExistsOf(it) }
                        val missing = rows.count { !isRevertedOf(it) && !targetExistsOf(it) }
                        BatchGroup(
                            batchId = batchId,
                            movedAt = rows.maxOf(movedAtOf),
                            taskName = rows.firstNotNullOfOrNull { taskNameOf(it)?.takeIf(String::isNotBlank) },
                            items = rows,
                            activeCount = active,
                            revertibleCount = revertible,
                            missingCount = missing,
                            revertedCount = reverted
                        )
                    }
                    .sortedByDescending { it.movedAt }
                DateSection(date = date, batches = batchGroups)
            }
    }

    /**
     * Resolves the original destination folder path to move a reverted item back into.
     * Returns `null` when [sourcePath] does not contain a valid parent directory.
     */
    fun resolveOriginalFolderPath(sourcePath: String): String? {
        val parent = parentFolderPath(sourcePath)
        return parent.takeIf { it.startsWith('/') && it.length > 1 }
    }
}
