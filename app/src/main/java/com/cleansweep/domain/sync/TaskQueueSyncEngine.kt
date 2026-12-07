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

package com.cleansweep.domain.sync

import com.cleansweep.data.repository.ExternalNewMediaStrategy

/**
 * The slice of a media item the reconciliation pass needs.
 *
 * Deliberately narrow and Android free so the whole sync engine can be unit tested
 * on a plain JVM (see `TaskQueueSyncEngineTest`).
 */
interface SyncedMedia {
    /** Absolute file path, which doubles as the stable identity of a media item. */
    val mediaPath: String
}

/**
 * Everything one reconciliation pass needs to know.
 *
 * @param currentQueue the queue the swiper is currently working through, in display order.
 * @param currentIndex index of the photo the user is looking at right now.
 * @param anchorMediaPath the anchor persisted with the task, kept when the queue empties.
 * @param pendingChangePaths media the user already decided on but has not committed yet.
 * @param knownMediaPaths history: media this task already handled, plus media the app
 *        already remembered as processed. Anything in here is never "new".
 * @param latestMedia the freshest scan of the album, already ordered by the task's sort order.
 * @param strategy how external additions should be handled.
 * @param acceptedExternalPaths externally added media the user explicitly pulled into the queue
 *        (only meaningful for [ExternalNewMediaStrategy.PROMPT_MANUAL]).
 */
data class QueueSyncInput<T : SyncedMedia>(
    val currentQueue: List<T>,
    val currentIndex: Int,
    val anchorMediaPath: String?,
    val pendingChangePaths: Collection<String> = emptyList(),
    val knownMediaPaths: Collection<String> = emptyList(),
    val latestMedia: List<T> = emptyList(),
    val strategy: ExternalNewMediaStrategy = ExternalNewMediaStrategy.PROMPT_MANUAL,
    val acceptedExternalPaths: Collection<String> = emptyList()
)

/**
 * The outcome of one reconciliation pass.
 *
 * The caller only has to apply this: replace the queue, jump to [currentIndex], show
 * the counters and (optionally) surface [removedPaths] / [appendedPaths] as a message.
 */
data class QueueSyncResult<T : SyncedMedia>(
    val queue: List<T>,
    val currentIndex: Int,
    val currentItem: T?,
    val anchorMediaPath: String?,
    /** Photos that vanished from the album and were therefore dropped, in queue order. */
    val removedPaths: List<String>,
    /** Photos that were just appended to the tail of the queue. */
    val appendedPaths: List<String>,
    /** Externally added photos waiting for the user to accept them (manual mode only). */
    val pendingExternalNewMedia: List<T>,
    val totalCount: Int,
    val processedCount: Int,
    val isQueueEmpty: Boolean
) {
    /** True when the queue itself changed, i.e. a sync message is worth showing. */
    val hasQueueChanges: Boolean
        get() = removedPaths.isNotEmpty() || appendedPaths.isNotEmpty()

    /** True when new photos were detected and stashed for the user to accept. */
    val hasStagedNewMedia: Boolean
        get() = pendingExternalNewMedia.isNotEmpty()
}

/**
 * Pure calculator that reconciles the swiper queue with an external MediaStore change.
 *
 * Every rule below is intentionally expressed as plain list math: no coroutines, no
 * Android types, no I/O. That keeps the tricky pointer arithmetic (delete before /
 * delete current / delete tail) directly unit testable.
 */
object TaskQueueSyncEngine {

    /**
     * Recomputes the queue after the album changed behind the user's back.
     *
     * Deletions are applied first so the pointer lands on the photo the user expects,
     * then additions are appended at the tail (auto mode) or staged (manual mode).
     * Appending never moves [QueueSyncResult.currentIndex], which is what keeps the
     * currently visible photo from jumping around.
     */
    fun <T : SyncedMedia> sync(input: QueueSyncInput<T>): QueueSyncResult<T> {
        val currentQueue = input.currentQueue
        val latestPathSet = input.latestMedia.mapTo(HashSet()) { it.mediaPath }

        // ----- 1. External removals -----
        val currentPaths = currentQueue.map { it.mediaPath }
        val removedPathSet = currentPaths.filterTo(HashSet()) { it !in latestPathSet }
        val survivors = currentQueue.filterIndexed { index, _ -> currentPaths[index] !in removedPathSet }

        val safeCurrentIndex = input.currentIndex.coerceIn(0, maxOf(0, currentQueue.lastIndex))
        val currentItemBefore = currentQueue.getOrNull(safeCurrentIndex)
        val removedBeforePointer = currentPaths.take(safeCurrentIndex).count { it in removedPathSet }

        // ----- 2. Pointer correction -----
        // The shift is the same for both cases: everything removed in front of the pointer
        // is one step less to travel, and a pointer sitting on a deleted photo inherits the
        // slot of the photo that took its place (the next one, or the previous one at the tail).
        val shiftedIndex = if (currentItemBefore == null) {
            0
        } else {
            (safeCurrentIndex - removedBeforePointer).coerceIn(0, maxOf(0, survivors.lastIndex))
        }
        val currentSurvived = currentItemBefore != null && currentItemBefore.mediaPath !in removedPathSet

        // ----- 3. External additions -----
        val queuedPaths = survivors.mapTo(HashSet()) { it.mediaPath }
        val knownPaths = input.knownMediaPaths.toHashSet()
        val acceptedPaths = input.acceptedExternalPaths.toHashSet()
        val candidates = input.latestMedia.filter { media ->
            media.mediaPath !in queuedPaths && media.mediaPath !in knownPaths
        }

        val appended: List<T>
        val staged: List<T>
        when (input.strategy) {
            ExternalNewMediaStrategy.AUTO_APPEND -> {
                appended = candidates
                staged = emptyList()
            }

            ExternalNewMediaStrategy.PROMPT_MANUAL -> {
                appended = candidates.filter { it.mediaPath in acceptedPaths }
                staged = candidates.filter { it.mediaPath !in acceptedPaths }
            }
        }

        val queue = if (appended.isEmpty()) survivors else survivors + appended
        val newIndex = when {
            queue.isEmpty() -> 0
            // Nothing was showing before (empty queue) -> start at the head of the new queue.
            currentItemBefore == null -> 0
            else -> shiftedIndex.coerceIn(0, queue.lastIndex)
        }

        val settledPaths = knownPaths + input.pendingChangePaths.toHashSet()
        val processed = queue.count { it.mediaPath in settledPaths }

        return QueueSyncResult(
            queue = queue,
            currentIndex = newIndex,
            currentItem = queue.getOrNull(newIndex),
            anchorMediaPath = queue.getOrNull(newIndex)?.mediaPath
                ?: survivors.lastOrNull()?.mediaPath
                ?: input.anchorMediaPath,
            removedPaths = currentQueue.map { it.mediaPath }.filter { it in removedPathSet },
            appendedPaths = appended.map { it.mediaPath },
            pendingExternalNewMedia = staged,
            totalCount = queue.size,
            processedCount = processed,
            isQueueEmpty = queue.isEmpty()
        )
    }

    /**
     * The paths that must carry the "NEW" mark after a sync.
     *
     * Keeps whatever the database already flagged and adds the photos that were appended
     * during this pass, so a relaunch of the task re-renders the badge.
     */
    fun newExternalPathsToPersist(
        alreadyPersisted: Collection<String>,
        appendedPaths: Collection<String>
    ): Set<String> = alreadyPersisted.toHashSet().apply { addAll(appendedPaths) }

    /**
     * Drops flags for photos that are no longer part of the queue (deleted or already
     * committed) while keeping the flag for every photo that is still around.
     */
    fun retainNewExternalFlags(
        persistedPaths: Collection<String>,
        queuePaths: Collection<String>
    ): Set<String> {
        val remaining = queuePaths.toHashSet()
        return persistedPaths.filterTo(LinkedHashSet()) { it in remaining }
    }
}
