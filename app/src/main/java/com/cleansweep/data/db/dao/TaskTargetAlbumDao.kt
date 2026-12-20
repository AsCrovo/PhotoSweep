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
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.cleansweep.data.db.entity.TaskTargetAlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskTargetAlbumDao {

    @Query("SELECT * FROM task_target_albums WHERE taskId = :taskId ORDER BY position ASC, addedAt ASC, path ASC")
    fun observeForTask(taskId: Long): Flow<List<TaskTargetAlbumEntity>>

    @Query("SELECT * FROM task_target_albums WHERE taskId = :taskId ORDER BY position ASC, addedAt ASC, path ASC")
    suspend fun getForTask(taskId: Long): List<TaskTargetAlbumEntity>

    @Query("SELECT COUNT(*) FROM task_target_albums WHERE taskId = :taskId AND path = :path")
    suspend fun countPath(taskId: Long, path: String): Int

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM task_target_albums WHERE taskId = :taskId")
    suspend fun nextPosition(taskId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTarget(target: TaskTargetAlbumEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTargets(targets: List<TaskTargetAlbumEntity>)

    @Query("SELECT targetAlbumsInitialized FROM organization_tasks WHERE id = :taskId")
    suspend fun isInitialized(taskId: Long): Boolean?

    @Query("UPDATE organization_tasks SET targetAlbumsInitialized = 1 WHERE id = :taskId")
    suspend fun markInitialized(taskId: Long)

    /**
     * Seeds [defaults] once for a task that predates per-project target albums.
     *
     * `isInitialized` is `null` when the task does not exist, so a missing row is never touched.
     * Returns true only when this call actually flipped the flag. The whole seed is one
     * transaction, so the flag can never be set while the default rows are missing.
     */
    @Transaction
    suspend fun ensureInitialized(taskId: Long, defaults: List<TaskTargetAlbumEntity>): Boolean {
        if (isInitialized(taskId) != false) return false
        if (defaults.isNotEmpty()) insertTargets(defaults)
        markInitialized(taskId)
        return true
    }

    /** Appends [path] unless it is already one of the task's target albums. */
    @Transaction
    suspend fun addTarget(taskId: Long, path: String, name: String, addedAt: Long): Boolean {
        if (countPath(taskId, path) > 0) return false
        val position = nextPosition(taskId)
        return insertTarget(
            TaskTargetAlbumEntity(
                taskId = taskId,
                path = path,
                name = name,
                position = position,
                addedAt = addedAt
            )
        ) != -1L
    }

    @Query("DELETE FROM task_target_albums WHERE taskId = :taskId AND path = :path")
    suspend fun deleteTarget(taskId: Long, path: String): Int

    @Query("UPDATE task_target_albums SET path = :newPath, name = :newName WHERE taskId = :taskId AND path = :oldPath")
    suspend fun updateTargetPath(taskId: Long, oldPath: String, newPath: String, newName: String): Int

    // ----- consistency with queued PENDING_MOVE rows in the task's media states -----

    @Query(
        "SELECT COUNT(*) FROM task_media_states " +
            "WHERE taskId = :taskId AND decision = :decision AND targetBucketPath = :targetPath"
    )
    suspend fun countPendingMovesTo(taskId: Long, decision: String, targetPath: String): Int

    @Query(
        "SELECT targetBucketPath, COUNT(*) AS count FROM task_media_states " +
            "WHERE taskId = :taskId AND decision = :decision " +
            "AND targetBucketPath IS NOT NULL AND targetBucketPath != '' " +
            "GROUP BY targetBucketPath"
    )
    suspend fun countPendingMovesByTarget(taskId: Long, decision: String): List<TargetPendingCountRow>

    @Query(
        "DELETE FROM task_media_states " +
            "WHERE taskId = :taskId AND decision = :decision AND targetBucketPath = :targetPath"
    )
    suspend fun deletePendingMovesTo(taskId: Long, decision: String, targetPath: String): Int

    @Query(
        "UPDATE task_media_states SET targetBucketPath = :newPath " +
            "WHERE taskId = :taskId AND targetBucketPath = :oldPath AND decision = :decision"
    )
    suspend fun retargetPendingMoves(taskId: Long, decision: String, oldPath: String, newPath: String): Int

    /**
     * Removes [path] from the task's target albums and drops queued moves into it as one
     * transaction, so a crash between the two writes can never leave one half behind.
     *
     * The pending-move cleanup runs even when no target-album row matched: a queued move may
     * reference a folder the project no longer lists (for example a session-added folder written
     * by an older build), and leaving that ghost move behind would let the user apply a move to
     * an album they just removed.
     */
    @Transaction
    suspend fun removeTargetAndPendingMoves(
        taskId: Long,
        path: String,
        pendingMoveDecision: String
    ): Int {
        val removed = deleteTarget(taskId, path)
        deletePendingMovesTo(taskId, pendingMoveDecision, path)
        return removed
    }

    /**
     * Follows a target album rename through both the target list and the queued moves in one
     * transaction. When [newPath] is already another target of the same task, the old row is
     * dropped so the list can never hold two entries for the same folder.
     */
    @Transaction
    suspend fun renameTargetAndPendingMoves(
        taskId: Long,
        oldPath: String,
        newPath: String,
        newName: String,
        pendingMoveDecision: String
    ): Int {
        val updated = if (countPath(taskId, newPath) > 0) {
            deleteTarget(taskId, oldPath)
        } else {
            updateTargetPath(taskId, oldPath, newPath, newName)
        }
        if (updated > 0) {
            retargetPendingMoves(taskId, pendingMoveDecision, oldPath, newPath)
        }
        return updated
    }
}
