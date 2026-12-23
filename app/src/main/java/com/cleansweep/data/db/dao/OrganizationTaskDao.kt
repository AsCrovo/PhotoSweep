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

package com.cleansweep.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskMediaStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OrganizationTaskDao {

    // ---------------------------------------------------------------- tasks

    @Query("SELECT * FROM organization_tasks ORDER BY updatedAt DESC, id DESC")
    fun observeAllTasks(): Flow<List<OrganizationTaskEntity>>

    @Query("SELECT * FROM organization_tasks WHERE status = :status ORDER BY updatedAt DESC, id DESC")
    fun observeTasksByStatus(status: String): Flow<List<OrganizationTaskEntity>>

    @Query("SELECT * FROM organization_tasks ORDER BY updatedAt DESC, id DESC")
    suspend fun getAllTasks(): List<OrganizationTaskEntity>

    @Query("SELECT * FROM organization_tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: Long): OrganizationTaskEntity?

    @Query("SELECT * FROM organization_tasks WHERE id = :taskId")
    fun observeTaskById(taskId: Long): Flow<OrganizationTaskEntity?>

    @Insert
    suspend fun insertTask(task: OrganizationTaskEntity): Long

    @Upsert
    suspend fun upsertTask(task: OrganizationTaskEntity)

    @Query("UPDATE organization_tasks SET title = :title, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun renameTask(taskId: Long, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE organization_tasks SET sortOrder = :sortOrder, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateSortOrder(taskId: Long, sortOrder: String, updatedAt: Long = System.currentTimeMillis())

    /** Replaces the organize-album list (source albums) of a task. */
    @Query("UPDATE organization_tasks SET bucketPathsJson = :bucketPathsJson, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateBucketPaths(
        taskId: Long,
        bucketPathsJson: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    /**
     * Shrinks a task's organize scope and drops that task's own decision rows for the removed
     * album's photos in one transaction.
     *
     * Only `task_media_states` rows of this task are touched; nothing on disk is deleted, and
     * other tasks that happen to scan the same album keep their own records intact.
     */
    @Transaction
    suspend fun updateBucketPathsAndClearStates(
        taskId: Long,
        bucketPathsJson: String,
        mediaPaths: Collection<String>,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        mediaPaths.chunked(MAX_BOUND_PATHS).forEach { chunk ->
            if (chunk.isNotEmpty()) deleteStates(taskId, chunk)
        }
        updateBucketPaths(taskId, bucketPathsJson, updatedAt)
    }

    @Query("UPDATE organization_tasks SET status = :status, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateStatus(taskId: Long, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE organization_tasks " +
            "SET anchorMediaPath = :anchorMediaPath, processedCount = :processedCount, " +
            "totalCount = :totalCount, status = :status, updatedAt = :updatedAt WHERE id = :taskId"
    )
    suspend fun updateProgress(
        taskId: Long,
        anchorMediaPath: String?,
        processedCount: Int,
        totalCount: Int,
        status: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE organization_tasks SET anchorMediaPath = :anchorMediaPath, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateAnchor(taskId: Long, anchorMediaPath: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM organization_tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: Long)

    // -------------------------------------------------------- media states

    @Query("SELECT * FROM task_media_states WHERE taskId = :taskId")
    suspend fun getStatesForTask(taskId: Long): List<TaskMediaStateEntity>

    @Query("SELECT * FROM task_media_states WHERE taskId = :taskId")
    fun observeStatesForTask(taskId: Long): Flow<List<TaskMediaStateEntity>>

    @Query("SELECT * FROM task_media_states WHERE taskId = :taskId AND mediaPath = :mediaPath")
    suspend fun getState(taskId: Long, mediaPath: String): TaskMediaStateEntity?

    @Query("SELECT * FROM task_media_states WHERE taskId = :taskId AND decision IN (:decisions)")
    suspend fun getStatesWithDecisions(taskId: Long, decisions: List<String>): List<TaskMediaStateEntity>

    @Upsert
    suspend fun upsertState(state: TaskMediaStateEntity)

    @Upsert
    suspend fun upsertStates(states: List<TaskMediaStateEntity>)

    @Query("DELETE FROM task_media_states WHERE taskId = :taskId")
    suspend fun clearStatesForTask(taskId: Long)

    @Query("DELETE FROM task_media_states WHERE taskId = :taskId AND mediaPath = :mediaPath")
    suspend fun deleteState(taskId: Long, mediaPath: String)

    /** Drops several states in one statement; used by discard, undo and recovery cleanups. */
    @Query("DELETE FROM task_media_states WHERE taskId = :taskId AND mediaPath IN (:mediaPaths)")
    suspend fun deleteStates(taskId: Long, mediaPaths: Collection<String>)

    /**
     * Drops every unexecuted swipe row of a task.
     *
     * The "discard everything" path needs exactly this: the photos keep whatever final decision they
     * had, but nothing is left claiming a delete or a move is waiting to be applied.
     */
    @Query("DELETE FROM task_media_states WHERE taskId = :taskId AND decision IN (:decisions)")
    suspend fun deleteStatesWithDecisions(taskId: Long, decisions: Collection<String>)

    /** Counts the unexecuted swipe rows of a task, so "is this task done" can also ask the database. */
    @Query("SELECT COUNT(*) FROM task_media_states WHERE taskId = :taskId AND decision IN (:decisions)")
    suspend fun countStatesWithDecisions(taskId: Long, decisions: Collection<String>): Int

    /** Drops every decision and the resume anchor, so the task starts over from scratch. */
    @Transaction
    suspend fun resetTask(taskId: Long, totalCount: Int, updatedAt: Long = System.currentTimeMillis()) {
        clearStatesForTask(taskId)
        updateProgress(
            taskId = taskId,
            anchorMediaPath = null,
            processedCount = 0,
            totalCount = totalCount,
            status = com.cleansweep.data.db.entity.TaskStatus.ACTIVE,
            updatedAt = updatedAt
        )
    }

    private companion object {
        /** Conservative SQLite bound-variable chunk for `mediaPath IN (...)`. */
        const val MAX_BOUND_PATHS = 900
    }
}
