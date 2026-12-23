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
import com.cleansweep.data.db.entity.TaskTargetAlbumEntity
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

    // ----- per-project organize (source) albums -----

    /**
     * Appends [path] to the task's organize albums (the folders the task scans and organizes).
     *
     * Only the task's own scope record changes; no photo or folder on disk is touched.
     *
     * @return true when the album was newly added; false when the task does not exist, the path
     *   is blank or it was already one of the task's organize albums.
     */
    suspend fun addSourceAlbum(taskId: Long, path: String): Boolean

    /**
     * Removes [path] from the task's organize albums and drops the task's own decision rows whose
     * photo belongs to that album (including queued `PENDING_*` swipes).
     *
     * The folder and its photos on disk are never deleted: this only shrinks the task's scope.
     *
     * @return number of task decision rows that belonged to the removed album; the album itself
     *   was present when either a row was removed or it was in the task's list (see
     *   [getSourceAlbums]).
     */
    suspend fun removeSourceAlbum(taskId: Long, path: String): Int

    /** Decoded organize-album paths of [taskId], empty when the task does not exist. */
    suspend fun getSourceAlbums(taskId: Long): List<String>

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

    // ----- per-project target albums -----

    /**
     * Seeds the task's target albums once from the persisted global target favorites.
     *
     * A project created before target albums became a per-project list has no rows yet; its first
     * open keeps the quick bar it always had. The persisted initialization flag means an
     * intentionally emptied list stays empty instead of being re-seeded on every launch.
     */
    suspend fun ensureTargetAlbumsInitialized(taskId: Long)

    fun observeTargetAlbums(taskId: Long): Flow<List<TaskTargetAlbumEntity>>

    suspend fun getTargetAlbums(taskId: Long): List<TaskTargetAlbumEntity>

    /**
     * Adds [path] as a target album of [taskId] unless the task already has it.
     *
     * @return true when a new row was written; false when the task does not exist, the path is
     *   blank, or the path is already one of the task's target albums.
     */
    suspend fun addTargetAlbum(taskId: Long, path: String, name: String): Boolean

    /**
     * Removes [path] from the task's target albums and drops any `PENDING_MOVE` rows pointing at it.
     *
     * @return number of target rows removed (0 when nothing matched).
     */
    suspend fun removeTargetAlbum(taskId: Long, path: String): Int

    /**
     * Follows a folder rename through the task's target list and queued moves.
     *
     * @return number of target rows changed.
     */
    suspend fun renameTargetAlbum(taskId: Long, oldPath: String, newPath: String, newName: String): Int

    /** Number of unexecuted move rows of [taskId] queued into [targetPath]. */
    suspend fun countPendingMovesTo(taskId: Long, targetPath: String): Int

    /** Per-album count of unexecuted move rows of [taskId]. */
    suspend fun pendingMoveCountsByTarget(taskId: Long): Map<String, Int>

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

    /**
     * Drops the state rows of [mediaPaths] in one transaction.
     *
     * Used by recovery (a photo or a move destination that vanished while the process was dead) and
     * by discarding a batch: doing it one row at a time on a 3'000 photo task is a lot of I/O for
     * something the user asked for in a single tap.
     */
    suspend fun clearStates(taskId: Long, mediaPaths: Collection<String>)

    /**
     * Drops every row of the task whose decision is one of [decisions].
     *
     * The "discard all pending changes" path passes [com.cleansweep.data.db.entity.MediaDecision.PENDING_EXECUTION_DECISIONS]
     * here, which is what guarantees that no unexecuted swipe survives a discard even when the
     * in-memory batch and the database had drifted apart.
     */
    suspend fun clearStatesWithDecisions(taskId: Long, decisions: Collection<String>)

    /** Number of unexecuted swipe rows of the task; part of the "is this task really done" check. */
    suspend fun countStatesWithDecisions(taskId: Long, decisions: Collection<String>): Int
}
