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

    val ALL = listOf(KEEP, DELETE, MOVE, SKIP, PENDING)

    /**
     * A decision that means "the user has dealt with this item" as far as the
     * remaining queue is concerned.
     *
     * [SKIP] is deliberately NOT final: skipped items are kept around so they can
     * be reviewed again later, and they still show up in the queue.
     */
    fun isFinal(decision: String?): Boolean =
        decision == KEEP || decision == DELETE || decision == MOVE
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
}
