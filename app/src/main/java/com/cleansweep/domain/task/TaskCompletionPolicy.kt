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

import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.TaskStatus

/**
 * Decides the counters and the status a task row may be written with (plan A-1).
 *
 * Before this policy existed, the swiper counted the photos sitting in its *pending* batch as
 * processed and wrote `COMPLETED` as soon as the queue ran dry - even when every one of those
 * photos was still untouched on disk and only waiting for the user to tap "apply". The to-do list
 * then showed a finished task whose photos had never been moved or deleted, and the pending queue
 * itself was dropped when the process died.
 *
 * The rules encoded here are the fix:
 *  - **processed counts final decisions only** ([countProcessed]);
 *  - a swipe waiting to be applied is counted separately, as pending ([countPending]);
 *  - `COMPLETED` requires the queue to be exhausted **and** no pending row and no unapplied
 *    `PENDING_*` row to exist;
 *  - a task with anything still pending stays `ACTIVE`, and a task that was already stored as
 *    `COMPLETED` is pushed back to `ACTIVE` when a discard leaves photos to review again.
 *
 * Pure Kotlin on purpose: the whole "is this task done" question is unit tested on the JVM.
 */
object TaskCompletionPolicy {

    /**
     * Number of photos with a final decision.
     *
     * @param decisions the decision string of every state row of the task.
     */
    fun countProcessed(decisions: Iterable<String?>): Int =
        decisions.count { MediaDecision.isFinal(it) }

    /** Number of photos whose swipe is still waiting to be applied. */
    fun countPending(decisions: Iterable<String?>): Int =
        decisions.count { MediaDecision.isPendingExecution(it) }

    /**
     * The status the task row has to carry.
     *
     * @param isQueueExhausted true when the swiper has nothing left to show ([state.isSortingComplete]).
     * @param pendingChangeCount size of the in-memory pending batch.
     * @param storedPendingCount number of `PENDING_DELETE` / `PENDING_MOVE` rows still in the database.
     * @param processed photos with a final decision, clamped by the caller or here.
     * @param total size of the queue.
     * @param forceCompleted the caller explicitly says everything settled (`completed = true`); it is
     *   still vetoed by any pending work, because that would be the same lie in a different place.
     */
    fun resolveStatus(
        isQueueExhausted: Boolean,
        pendingChangeCount: Int,
        storedPendingCount: Int,
        processed: Int,
        total: Int,
        forceCompleted: Boolean = false
    ): String {
        val hasPendingWork = pendingChangeCount > 0 || storedPendingCount > 0
        if (hasPendingWork) return TaskStatus.ACTIVE
        val queueIsDone = isQueueExhausted && total > 0
        val allCounted = total > 0 && processed >= total
        return if (forceCompleted || queueIsDone || allCounted) TaskStatus.COMPLETED else TaskStatus.ACTIVE
    }

    /**
     * The counter shown on the progress bar.
     *
     * A completed task reports a full bar even when the album holds photos organized before the task
     * existed (they have no state row, so [processed] can legitimately be lower than [total]).
     */
    fun reportedProcessed(processed: Int, total: Int, status: String): Int {
        val clamped = processed.coerceIn(0, maxOf(total, 0))
        return if (status == TaskStatus.COMPLETED) maxOf(clamped, total) else clamped
    }

    /**
     * Re-derives a *stored* status from what the database proves right now.
     *
     * Used by the to-do list, which must be able to undo the 1.2.0 "false completed" without breaking
     * two other cases:
     *
     *  - `ARCHIVED` is a user choice, not a progress fact, so it is never overwritten;
     *  - a task the user really finished must not be demoted just because its album was later emptied
     *    (then `total == 0` proves nothing either way), or because photos organized before the task
     *    existed have no state row (then `processed < total` understates a finished task).
     *
     * So this only ever *demotes* on the one fact that is conclusive: an unapplied swipe row. The
     * promotion to `COMPLETED` stays with [resolveStatus], which the swiper drives.
     */
    fun reconcileStoredStatus(
        storedStatus: String,
        pendingCount: Int,
        processed: Int,
        total: Int
    ): String = when {
        storedStatus == TaskStatus.ARCHIVED -> TaskStatus.ARCHIVED
        // The only conclusive demotion: there is work the user still has to confirm.
        pendingCount > 0 -> TaskStatus.ACTIVE
        total <= 0 -> storedStatus
        processed >= total -> TaskStatus.COMPLETED
        else -> storedStatus
    }
}
