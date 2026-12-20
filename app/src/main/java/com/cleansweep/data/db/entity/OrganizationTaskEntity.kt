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

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cleansweep.domain.model.MediaSortOrder

/**
 * Lifecycle of a to-do organization task.
 *
 * Persisted by name, so the names must stay stable.
 */
object TaskStatus {
    const val ACTIVE = "ACTIVE"
    const val COMPLETED = "COMPLETED"
    const val ARCHIVED = "ARCHIVED"

    val ALL = listOf(ACTIVE, COMPLETED, ARCHIVED)
}

/**
 * A single "organize these albums" to-do item shown on the task list.
 *
 * [bucketPathsJson] holds the serialized list of album/folder paths the task covers,
 * [anchorMediaPath] lets the swiper resume exactly where the user stopped last time.
 */
@Entity(tableName = "organization_tasks")
data class OrganizationTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val bucketPathsJson: String,
    val sortOrder: String = MediaSortOrder.DEFAULT.name,
    val anchorMediaPath: String? = null,
    val totalCount: Int = 0,
    val processedCount: Int = 0,
    val status: String = TaskStatus.ACTIVE,
    /**
     * Whether [TaskTargetAlbumEntity] rows have been seeded for this task.
     *
     * A task created before target albums became a per-task list has no rows yet; the first open
     * seeds it from the current target favorites and flips this flag. The flag is what lets an
     * intentionally emptied list stay empty instead of being re-seeded on every launch.
     */
    @ColumnInfo(defaultValue = "0")
    val targetAlbumsInitialized: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val sortOrderValue: MediaSortOrder
        get() = MediaSortOrder.fromNameOrDefault(sortOrder)

    val progressFraction: Float
        get() = if (totalCount <= 0) 0f else (processedCount.toFloat() / totalCount).coerceIn(0f, 1f)

    val isArchived: Boolean
        get() = status == TaskStatus.ARCHIVED

    val isCompleted: Boolean
        get() = status == TaskStatus.COMPLETED
}
