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

package com.cleansweep.domain.repository

import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskMediaStateEntity
import com.cleansweep.domain.model.MediaSortOrder
import kotlinx.coroutines.flow.Flow

/**
 * Everything the to-do task list and the task-driven swiper need.
 *
 * Deleting a task only ever removes organizing records: no photo is touched.
 */
interface TaskRepository {

    fun observeAllTasks(): Flow<List<OrganizationTaskEntity>>

    fun observeTask(taskId: Long): Flow<OrganizationTaskEntity?>

    suspend fun getTask(taskId: Long): OrganizationTaskEntity?

    /** Creates a task for [bucketPaths] and returns its fresh id. */
    suspend fun createTask(
        title: String,
        bucketPaths: List<String>,
        sortOrder: MediaSortOrder = MediaSortOrder.DEFAULT,
        initialTotalCount: Int = 0
    ): Long

    suspend fun renameTask(taskId: Long, newTitle: String)

    suspend fun changeSortOrder(taskId: Long, sortOrder: MediaSortOrder)

    suspend fun setStatus(taskId: Long, status: String)

    suspend fun archiveTask(taskId: Long)

    suspend fun restoreTask(taskId: Long)

    suspend fun deleteTask(taskId: Long)

    /** Clears every decision of the task and restarts it from the beginning. */
    suspend fun resetTask(taskId: Long, totalCount: Int = 0)

    suspend fun updateAnchor(taskId: Long, anchorMediaPath: String?)

    suspend fun updateProgress(
        taskId: Long,
        anchorMediaPath: String?,
        processedCount: Int,
        totalCount: Int,
        status: String
    )

    suspend fun getStates(taskId: Long): List<TaskMediaStateEntity>

    fun observeStates(taskId: Long): Flow<List<TaskMediaStateEntity>>

    suspend fun getDecisionMap(taskId: Long): Map<String, String>

    suspend fun saveState(
        taskId: Long,
        mediaPath: String,
        mediaId: Long,
        decision: String,
        targetBucketPath: String?,
        isNewExternal: Boolean = false
    )

    suspend fun saveStates(states: List<TaskMediaStateEntity>)

    suspend fun clearState(taskId: Long, mediaPath: String)
}
