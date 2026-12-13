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

package com.cleansweep.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Decisions a user can apply to a media item inside a task.
 *
 * Persisted by name, so the names must stay stable.
 */
object MediaDecision {
    const val KEEP = "KEEP"
    const val DELETE = "DELETE"
    const val MOVE = "MOVE"
    const val SKIP = "SKIP"
    const val PENDING = "PENDING"

    /**
     * Plan A-1: a swipe that has been queued but **not executed yet**.
     *
     * Before this existed, a swipe wrote the very same `DELETE` / `MOVE` value that applying the
     * batch writes, so a process kill (or "clear all" of the app) left rows that looked completed
     * while the photo was still sitting in the album. The swiper then filtered those photos out of
     * the queue on the next launch and the user silently lost their work.
     *
     * These two values mean "the user asked for this, the disk has not been touched". They are the
     * only values [isPendingExecution] accepts, and they are deliberately **not** final.
     */
    const val PENDING_DELETE = "PENDING_DELETE"
    const val PENDING_MOVE = "PENDING_MOVE"

    /**
     * The complete vocabulary.
     *
     * Appended rather than reordered: the values are persisted by name on rows written by older
     * versions, and nothing enumerates [ALL] positionally.
     */
    val ALL = listOf(KEEP, DELETE, MOVE, SKIP, PENDING, PENDING_DELETE, PENDING_MOVE)

    /** Decisions that never need a disk operation for the photo to be "dealt with". */
    val FINAL_DECISIONS = listOf(KEEP, DELETE, MOVE)

    /** Decisions that describe a queued-and-not-yet-executed swipe. */
    val PENDING_EXECUTION_DECISIONS = listOf(PENDING_DELETE, PENDING_MOVE)

    /**
     * A decision that means "the user has dealt with this item" as far as the
     * remaining queue is concerned.
     *
     * [SKIP] is deliberately NOT final: skipped items are kept around so they can
     * be reviewed again later, and they still show up in the queue. For the same
     * reason [PENDING_DELETE] and [PENDING_MOVE] are not final - the photo is still in
     * its album until the batch is applied.
     */
    fun isFinal(decision: String?): Boolean =
        decision == KEEP || decision == DELETE || decision == MOVE

    /**
     * True for a swipe that is queued but whose file operation has not run yet.
     *
     * Such a row has to be turned back into a pending change when the task is reopened; treating it
     * as final (the pre-1.2.1 behaviour) is what made unapplied photos disappear from the queue.
     */
    fun isPendingExecution(decision: String?): Boolean =
        decision == PENDING_DELETE || decision == PENDING_MOVE
}

/**
 * Per-task state of one media item.
 *
 * The primary key is the (taskId, mediaPath) pair, so a photo can have a
 * different decision in every task that happens to include it.
 */
@Entity(
    tableName = "task_media_states",
    primaryKeys = ["taskId", "mediaPath"],
    foreignKeys = [
        ForeignKey(
            entity = OrganizationTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId"), Index("mediaPath")]
)
data class TaskMediaStateEntity(
    val taskId: Long,
    val mediaPath: String,
    val mediaId: Long = 0L,
    val decision: String = MediaDecision.PENDING,
    val targetBucketPath: String? = null,
    /** Reserved for phase 3: marks photos added by external apps after the task was created. */
    val isNewExternal: Boolean = false,
    val updatedAt: Long = 0L
) {
    val isFinalDecision: Boolean
        get() = MediaDecision.isFinal(decision)

    /** True when this row is a queued swipe whose file operation has not run yet. */
    val isPendingExecutionDecision: Boolean
        get() = MediaDecision.isPendingExecution(decision)
}
