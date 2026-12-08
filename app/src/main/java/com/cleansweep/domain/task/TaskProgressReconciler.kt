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

/** The two numbers a task card renders, after they have been reconciled with reality. */
data class TaskProgressCounts(val processed: Int, val total: Int) {
    val fraction: Float
        get() = if (total <= 0) 0f else (processed.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * Reconciles the counters stored on `organization_task` with what the app can prove right now.
 *
 * The swipe screen keeps writing the counters, but the to-do list is also re-entered after the
 * process was killed, after a restore from the recycle bin or after another app deleted photos.
 * In those cases the stored row may lag behind (progress was lost) or overstate (the photos are
 * gone), so the card is recomputed from two cheap sources only - no album scan is involved here:
 *
 * - [decidedCount] is the number of photos with a *final* decision in `task_media_state`;
 * - [liveTotal] is an optionally fresher album size (only passed after a MediaStore change).
 *
 * [storedProcessed] is kept as a lower bound on purpose: photos organized before the task existed
 * are counted through the legacy "remember organized media" set and have no state row, so a pure
 * state recount would make the bar jump backwards. Over-counting is bounded instead by clamping to
 * the total, which is what makes deleted photos shrink the bar correctly.
 */
object TaskProgressReconciler {

    fun reconcile(
        storedProcessed: Int,
        storedTotal: Int,
        decidedCount: Int,
        liveTotal: Int? = null
    ): TaskProgressCounts {
        val total = (liveTotal ?: storedTotal).coerceAtLeast(0)
        if (total == 0) {
            return TaskProgressCounts(processed = 0, total = 0)
        }
        val processed = maxOf(storedProcessed.coerceAtLeast(0), decidedCount.coerceAtLeast(0))
        return TaskProgressCounts(processed = processed.coerceIn(0, total), total = total)
    }

    /** True when [counts] says something different from the stored row, i.e. a write is needed. */
    fun needsWrite(counts: TaskProgressCounts, storedProcessed: Int, storedTotal: Int): Boolean =
        counts.processed != storedProcessed || counts.total != storedTotal
}
