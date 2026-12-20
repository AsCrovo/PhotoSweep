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
 * One target album (move destination) belonging to an organize task.
 *
 * Target albums used to live only in DataStore as a global "quick bar" shortcut list. Making them
 * a per-task Room table lets a project's quick bar be edited after the task was created and
 * survive process death with the rest of the project data. The primary key is
 * `(taskId, path)`, which is the database-level de-duplication guard: adding the same folder twice
 * is ignored rather than creating a duplicate quick-bar chip.
 */
@Entity(
    tableName = "task_target_albums",
    primaryKeys = ["taskId", "path"],
    foreignKeys = [
        ForeignKey(
            entity = OrganizationTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class TaskTargetAlbumEntity(
    val taskId: Long,
    val path: String,
    val name: String,
    /** Insertion order, so the quick bar stays stable across launches. */
    val position: Int = 0,
    val addedAt: Long = 0L
)
