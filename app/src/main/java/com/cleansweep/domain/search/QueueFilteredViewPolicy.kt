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

package com.cleansweep.domain.search

/**
 * Active filter definition backing the swiper's "view only filtered" mode.
 *
 * Pure Kotlin (no Android, no Compose) so every subset derivation, navigation step, and
 * completion guard is covered by JVM unit tests (`QueueFilteredViewPolicyTest`).
 */
data class QueueFilteredViewSpec(
    val query: String = "",
    val dateRange: QueueDateRange? = null,
    val statusFilters: Set<QueueStatusFilter> = emptySet(),
    val onlyExternalNew: Boolean = false
) {
    /** True when at least one filter criterion is set. */
    val isActive: Boolean
        get() = query.isNotBlank() ||
            dateRange != null ||
            statusFilters.isNotEmpty() ||
            onlyExternalNew

    /** Normalizes blank queries and degenerate date ranges to canonical values. */
    fun normalized(): QueueFilteredViewSpec = QueueFilteredViewSpec(
        query = query.trim(),
        dateRange = dateRange?.takeIf { it.startDate != null || it.endDate != null },
        statusFilters = statusFilters,
        onlyExternalNew = onlyExternalNew
    )
}

/**
 * Position snapshot of a filtered view over the full queue.
 *
 * @param matchingIndices full-queue indices that pass the active filter, in queue order.
 * @param currentPositionInFilter 0-based position of `currentIndex` inside [matchingIndices],
 *        or `-1` when the current item is not part of the filtered set.
 */
data class FilteredViewSnapshot(
    val matchingIndices: List<Int>,
    val currentPositionInFilter: Int
) {
    val total: Int get() = matchingIndices.size
    val isEmpty: Boolean get() = matchingIndices.isEmpty()
    val positionOneBased: Int
        get() = if (currentPositionInFilter in matchingIndices.indices) currentPositionInFilter + 1 else 0
    val hasPrevious: Boolean get() = currentPositionInFilter > 0
    val hasNext: Boolean get() = currentPositionInFilter in 0 until matchingIndices.lastIndex

    /** Full-queue index of the card peeking immediately behind the current card, or `null`. */
    fun nextQueueIndex(): Int? =
        if (hasNext) matchingIndices[currentPositionInFilter + 1] else null

    /** True when a third card exists behind the next card inside the filtered subset. */
    fun hasThirdCard(): Boolean =
        currentPositionInFilter >= 0 && currentPositionInFilter + 2 < matchingIndices.size
}

/**
 * Pure rules behind the "View only filtered results" mode in both active organizing and read-only
 * completed-task review.
 */
object QueueFilteredViewPolicy {

    /**
     * Builds a canonical spec from the jump sheet's filter fields, returning `null` when nothing
     * is active.
     */
    fun specFromFilters(
        query: String = "",
        selectedDate: String? = null,
        dateRange: QueueDateRange? = null,
        statusFilters: Set<QueueStatusFilter> = emptySet(),
        onlyExternalNew: Boolean = false
    ): QueueFilteredViewSpec? {
        val effectiveRange = dateRange ?: QueueDateRange.singleDay(selectedDate)
        val spec = QueueFilteredViewSpec(
            query = query,
            dateRange = effectiveRange,
            statusFilters = statusFilters,
            onlyExternalNew = onlyExternalNew
        ).normalized()
        return spec.takeIf { it.isActive }
    }

    /** Returns the full-queue indices that match [spec], preserving queue order. */
    fun <T : QueueSearchable> matchingIndices(
        queue: List<T>,
        spec: QueueFilteredViewSpec,
        statusByPath: Map<String, QueueItemStatus> = emptyMap(),
        newExternalPaths: Collection<String> = emptyList()
    ): List<Int> {
        if (queue.isEmpty() || !spec.isActive) return emptyList()
        return QueueSearchHelper.filterQueue(
            queue = queue,
            query = spec.query,
            dateRange = spec.dateRange,
            onlyExternalNew = spec.onlyExternalNew,
            newExternalPaths = newExternalPaths,
            statusFilters = spec.statusFilters,
            statusByPath = statusByPath
        ).map { it.index }
    }

    /** Computes position/navigation info for [currentIndex] inside [matchingIndices]. */
    fun snapshot(
        matchingIndices: List<Int>,
        currentIndex: Int
    ): FilteredViewSnapshot = FilteredViewSnapshot(
        matchingIndices = matchingIndices,
        currentPositionInFilter = matchingIndices.indexOf(currentIndex)
    )

    /**
     * Chooses the starting full-queue index when entering filtered view.
     *
     * Keeps [currentIndex] if it already belongs to [matchingIndices] so users do not lose their
     * place unnecessarily; otherwise lands on the first match. Returns `-1` when empty.
     */
    fun entryIndex(
        matchingIndices: List<Int>,
        currentIndex: Int
    ): Int {
        if (matchingIndices.isEmpty()) return -1
        return if (currentIndex in matchingIndices) currentIndex else matchingIndices.first()
    }

    /**
     * Picks the next full-queue index to display after an action (keep / delete / move / skip) is
     * performed on [actedIndex] inside an active filtered view.
     *
     * - Without a status filter (e.g. date range / query / only-new), steps forward to the next
     *   matching photo not in [handledIds] and returns `-1` at the end of the range.
     * - With a status filter that includes [QueueStatusFilter.UNPROCESSED], steps forward to the
     *   next match after [actedIndex]; if none remain ahead, wraps back to earlier matches that
     *   are still untouched (not in [handledIds]) so photos jumped past are not missed and
     *   already-skipped items never cause an infinite loop.
     * - With a status filter targeting only decided/skipped buckets (kept / delete / move /
     *   skipped), steps forward to the next match after [actedIndex] and returns `-1` at the end.
     */
    fun <T : QueueSearchable> nextIndexAfterAction(
        queue: List<T>,
        matchingIndices: List<Int>,
        actedIndex: Int,
        spec: QueueFilteredViewSpec,
        handledIds: Set<String> = emptySet()
    ): Int {
        if (queue.isEmpty() || matchingIndices.isEmpty()) return -1

        val hasStatusFilter = spec.statusFilters.isNotEmpty()
        val targetsUnprocessed = QueueStatusFilter.UNPROCESSED in spec.statusFilters

        val forward = matchingIndices.firstOrNull { index ->
            if (index !in queue.indices || index <= actedIndex) return@firstOrNull false
            hasStatusFilter || queue[index].queuePath !in handledIds
        }
        if (forward != null) return forward

        if (targetsUnprocessed) {
            return matchingIndices.firstOrNull { index ->
                index in queue.indices &&
                    index != actedIndex &&
                    queue[index].queuePath !in handledIds
            } ?: -1
        }

        return -1
    }

    /**
     * Resolves the target full-queue index when stepping [delta] (`-1` or `+1`) inside a filtered
     * read-only review. Returns `-1` when there is no step available in that direction.
     */
    fun stepIndex(
        matchingIndices: List<Int>,
        currentIndex: Int,
        delta: Int
    ): Int {
        if (matchingIndices.isEmpty()) return -1
        val pos = matchingIndices.indexOf(currentIndex)
        if (pos == -1) {
            return if (delta >= 0) {
                matchingIndices.firstOrNull { it > currentIndex } ?: -1
            } else {
                matchingIndices.lastOrNull { it < currentIndex } ?: -1
            }
        }
        val targetPos = pos + if (delta >= 0) 1 else -1
        return matchingIndices.getOrNull(targetPos) ?: -1
    }

    /**
     * Re-anchors a filtered view after the underlying queue changed (external sync, sort reorder,
     * album removal) without crashing or leaving an invalid index.
     *
     * Prefers keeping [currentItemPath] when it still matches; otherwise falls back to the first
     * matching index at or after [fallbackIndex], or the first matching index overall, or `-1`.
     */
    fun <T : QueueSearchable> reconcileCurrentIndex(
        queue: List<T>,
        matchingIndices: List<Int>,
        currentItemPath: String?,
        fallbackIndex: Int
    ): Int {
        if (queue.isEmpty() || matchingIndices.isEmpty()) return -1
        if (!currentItemPath.isNullOrEmpty()) {
            val samePath = matchingIndices.firstOrNull { queue.getOrNull(it)?.queuePath == currentItemPath }
            if (samePath != null) return samePath
        }
        return matchingIndices.firstOrNull { it >= fallbackIndex } ?: matchingIndices.first()
    }

    /**
     * Determines whether the FULL task is genuinely complete after an action inside a filtered view.
     *
     * Finishing a filtered subset MUST NEVER mark the entire task as complete unless every photo
     * in the full queue has been committed and nothing is waiting in the pending batch.
     */
    fun isFullQueueCompleted(
        fullQueuePaths: Collection<String>,
        committedPaths: Set<String>,
        pendingCount: Int
    ): Boolean {
        if (fullQueuePaths.isEmpty()) return false
        if (pendingCount > 0) return false
        return fullQueuePaths.all { it in committedPaths }
    }

    /**
     * Builds the compact summary label inside the top filtered-view banner.
     *
     * Localized status names and range prefixes are injected by the caller so this policy stays
     * pure Kotlin and testable on the JVM.
     */
    fun formatFilterSummary(
        spec: QueueFilteredViewSpec,
        statusLabels: Map<QueueStatusFilter, String>,
        fromPrefix: String,
        toPrefix: String,
        newOnlyLabel: String,
        fallbackLabel: String = ""
    ): String {
        val parts = ArrayList<String>(4)
        if (spec.statusFilters.isNotEmpty()) {
            val names = QueueStatusFilter.entries
                .filter { it in spec.statusFilters }
                .mapNotNull { statusLabels[it] }
            if (names.isNotEmpty()) {
                parts += names.joinToString("/")
            }
        }
        spec.dateRange?.formatCompact(fromPrefix, toPrefix)
            ?.takeIf { it.isNotBlank() }
            ?.let { parts += it }
        if (spec.onlyExternalNew) {
            parts += newOnlyLabel
        }
        if (spec.query.isNotBlank()) {
            parts += "“${spec.query.trim()}”"
        }
        return if (parts.isNotEmpty()) parts.joinToString(" · ") else fallbackLabel
    }
}
