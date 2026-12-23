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

package com.cleansweep.domain.task

import com.cleansweep.domain.search.QueueItemStatus
import com.cleansweep.domain.search.QueueStatusFilter

/**
 * Rules behind browsing a task that is already completed.
 *
 * Before this policy existed, opening a finished task landed on the completion panel with no way
 * to see a single photo: every photo already carried a final decision, so the swiper queue had no
 * "next unprocessed" item, `currentItem` was null and the jump sheet's progress strip was hidden.
 * The only way back to the photos was to reset the whole task - which is exactly the complaint this
 * policy removes.
 *
 * The completed panel now offers explicit entries for the kept, processed and entire photo list;
 * each entry presets the same [QueueStatusFilter] buckets the jump sheet already understands, so
 * the user can browse and tap any photo without touching their progress.
 *
 * Pure Kotlin on purpose so every count, filter preset and visibility rule is unit tested on the
 * JVM.
 */
object CompletedTaskReviewPolicy {

    /** What slice of a completed task's photos the user asked to browse. */
    enum class ReviewMode {
        /** Photos whose decision is (or is queued as) keep. */
        KEPT,

        /** Every photo with any decision: kept, deleted or moved. */
        PROCESSED,

        /** The whole queue, including skipped and not-reviewed photos. */
        ALL,

        /** Photos skipped for later review. */
        SKIPPED
    }

    /** Per-status counts over the queue of a completed task. */
    data class ReviewSummary(
        val total: Int,
        val kept: Int,
        val deleted: Int,
        val moved: Int,
        val skipped: Int,
        val unprocessed: Int
    ) {
        /** Kept + deleted + moved: photos with a decision (applied or queued). */
        val processed: Int get() = kept + deleted + moved

        fun countFor(mode: ReviewMode): Int = when (mode) {
            ReviewMode.KEPT -> kept
            ReviewMode.PROCESSED -> processed
            ReviewMode.ALL -> total
            ReviewMode.SKIPPED -> skipped
        }

        /** True when there is at least one photo worth opening the browser for. */
        val hasPhotos: Boolean get() = total > 0
    }

    /** One entry on the completed panel: how many photos it shows and whether it can be tapped. */
    data class ReviewOption(val mode: ReviewMode, val count: Int, val enabled: Boolean)

    /**
     * Counts [queuePaths] by their [statusByPath] entry.
     *
     * Paths missing from the map count as unprocessed, which mirrors the jump sheet's own rule.
     * A queue that still holds pending items is still summarized honestly; the completion panel
     * itself only shows when nothing is pending.
     */
    fun summarize(
        queuePaths: List<String>,
        statusByPath: Map<String, QueueItemStatus>
    ): ReviewSummary {
        var kept = 0
        var deleted = 0
        var moved = 0
        var skipped = 0
        var unprocessed = 0
        queuePaths.forEach { path ->
            when (statusByPath[path]) {
                is QueueItemStatus.PendingKeep, is QueueItemStatus.AppliedKeep -> kept++
                is QueueItemStatus.PendingDelete, is QueueItemStatus.AppliedDelete -> deleted++
                is QueueItemStatus.PendingMove, is QueueItemStatus.AppliedMove -> moved++
                QueueItemStatus.Skipped -> skipped++
                QueueItemStatus.Unprocessed, null -> unprocessed++
            }
        }
        return ReviewSummary(
            total = queuePaths.size,
            kept = kept,
            deleted = deleted,
            moved = moved,
            skipped = skipped,
            unprocessed = unprocessed
        )
    }

    /**
     * Jump-sheet status filters that show [mode].
     *
     * [ReviewMode.ALL] uses an empty set: in the jump sheet that is the documented "no status
     * filter" state and keeps the existing "全部" chip selected.
     */
    fun filterFor(mode: ReviewMode): Set<QueueStatusFilter> = when (mode) {
        ReviewMode.KEPT -> setOf(QueueStatusFilter.KEPT)
        ReviewMode.PROCESSED -> setOf(
            QueueStatusFilter.KEPT,
            QueueStatusFilter.DELETE,
            QueueStatusFilter.MOVE
        )
        ReviewMode.ALL -> emptySet()
        ReviewMode.SKIPPED -> setOf(QueueStatusFilter.SKIPPED)
    }

    /**
     * Entries the completed panel should render, in display order.
     *
     * "Kept", "Processed" and "Skipped" are only enabled when they actually contain photos;
     * "All" is enabled whenever the queue is non-empty, so a completed task always has at least
     * one working entry back into its photos.
     */
    fun optionsFor(summary: ReviewSummary): List<ReviewOption> {
        val order = listOf(
            ReviewMode.KEPT,
            ReviewMode.PROCESSED,
            ReviewMode.ALL,
            ReviewMode.SKIPPED
        )
        return order.map { mode ->
            val count = summary.countFor(mode)
            val enabled = when (mode) {
                ReviewMode.ALL -> summary.total > 0
                else -> count > 0
            }
            ReviewOption(mode = mode, count = count, enabled = enabled)
        }
    }

    /**
     * True when the swiper should render the completion panel instead of the photo card.
     *
     * Task-less sessions keep their legacy "already organized" dialog, so `taskId` must be > 0.
     * A non-empty pending batch means there is still work to confirm, never the completed state.
     */
    fun shouldShowCompletedPanel(
        taskId: Long,
        isSortingComplete: Boolean,
        pendingCount: Int
    ): Boolean = taskId > 0L && isSortingComplete && pendingCount == 0

    /**
     * Fallback status filter set after "全部" was chosen; kept as a tiny helper so the reset
     * behaviour of "browse all" is pinned by tests rather than implied by the UI.
     */
    fun clearedFilters(): Set<QueueStatusFilter> = emptySet()
}
