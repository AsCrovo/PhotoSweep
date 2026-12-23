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

package com.cleansweep.data.repository

import com.cleansweep.data.db.dao.OrganizationTaskDao
import com.cleansweep.data.db.dao.TaskTargetAlbumDao
import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskMediaStateEntity
import com.cleansweep.data.db.entity.TaskTargetAlbumEntity
import com.cleansweep.data.db.entity.TaskStatus
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.task.TaskSourceAlbumPolicy
import com.cleansweep.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepositoryImpl @Inject constructor(
    private val dao: OrganizationTaskDao,
    private val targetDao: TaskTargetAlbumDao,
    private val preferencesRepository: PreferencesRepository
) : TaskRepository {

    override fun observeAllTasks(): Flow<List<OrganizationTaskEntity>> = dao.observeAllTasks()

    override fun observeTask(taskId: Long): Flow<OrganizationTaskEntity?> = dao.observeTaskById(taskId)

    override suspend fun getTask(taskId: Long): OrganizationTaskEntity? = dao.getTaskById(taskId)

    override suspend fun createTask(
        title: String,
        bucketPaths: List<String>,
        sortOrder: MediaSortOrder,
        initialTotalCount: Int
    ): Long {
        val now = System.currentTimeMillis()
        return dao.insertTask(
            OrganizationTaskEntity(
                title = title.trim().ifBlank { DEFAULT_TASK_TITLE },
                bucketPathsJson = TaskBucketPathsCodec.encode(bucketPaths),
                sortOrder = sortOrder.name,
                anchorMediaPath = null,
                totalCount = initialTotalCount.coerceAtLeast(0),
                processedCount = 0,
                status = TaskStatus.ACTIVE,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    override suspend fun renameTask(taskId: Long, newTitle: String) {
        dao.renameTask(taskId, newTitle.trim().ifBlank { DEFAULT_TASK_TITLE })
    }

    override suspend fun changeSortOrder(taskId: Long, sortOrder: MediaSortOrder) {
        dao.updateSortOrder(taskId, sortOrder.name)
    }

    // ----- per-project organize (source) albums -----

    override suspend fun getSourceAlbums(taskId: Long): List<String> {
        if (taskId <= 0L) return emptyList()
        val task = dao.getTaskById(taskId) ?: return emptyList()
        return TaskBucketPathsCodec.decode(task.bucketPathsJson)
    }

    override suspend fun addSourceAlbum(taskId: Long, path: String): Boolean {
        if (taskId <= 0L || path.isBlank()) return false
        val task = dao.getTaskById(taskId) ?: return false
        val existing = TaskBucketPathsCodec.decode(task.bucketPathsJson)
        val normalized = TaskSourceAlbumPolicy.normalizePath(path)
        if (normalized.isEmpty()) return false
        if (TaskSourceAlbumPolicy.canAdd(existing, normalized) != TaskSourceAlbumPolicy.AddOutcome.ADDED) {
            return false
        }
        val updated = existing + normalized
        dao.updateBucketPaths(taskId, TaskBucketPathsCodec.encode(updated))
        return true
    }

    override suspend fun removeSourceAlbum(taskId: Long, path: String): Int {
        if (taskId <= 0L || path.isBlank()) return 0
        val task = dao.getTaskById(taskId) ?: return 0
        val existing = TaskBucketPathsCodec.decode(task.bucketPathsJson)
        val normalized = TaskSourceAlbumPolicy.normalizePath(path)
        if (normalized.isEmpty()) return 0
        val remaining = TaskSourceAlbumPolicy.removeAlbum(existing, normalized)
        if (remaining.size == existing.size) return 0
        // Drop only this task's own decision rows for photos under the removed album; files on
        // disk are untouched and stay available to other tasks.
        val states = dao.getStatesForTask(taskId)
        val pathsToClear = TaskSourceAlbumPolicy.pathsUnderAlbum(
            mediaPaths = states.map { it.mediaPath },
            albumPath = normalized
        )
        dao.updateBucketPathsAndClearStates(
            taskId = taskId,
            bucketPathsJson = TaskBucketPathsCodec.encode(remaining),
            mediaPaths = pathsToClear
        )
        return pathsToClear.size
    }

    override suspend fun setStatus(taskId: Long, status: String) {
        dao.updateStatus(taskId, status)
    }

    override suspend fun archiveTask(taskId: Long) = setStatus(taskId, TaskStatus.ARCHIVED)

    override suspend fun restoreTask(taskId: Long) = setStatus(taskId, TaskStatus.ACTIVE)

    override suspend fun deleteTask(taskId: Long) {
        // Cascade removes the task's media states too. Media on disk is never touched here.
        dao.deleteTaskById(taskId)
    }

    override suspend fun resetTask(taskId: Long, totalCount: Int) {
        dao.resetTask(taskId = taskId, totalCount = totalCount)
    }

    override suspend fun updateAnchor(taskId: Long, anchorMediaPath: String?) {
        dao.updateAnchor(taskId, anchorMediaPath)
    }

    override suspend fun updateProgress(
        taskId: Long,
        anchorMediaPath: String?,
        processedCount: Int,
        totalCount: Int,
        status: String
    ) {
        dao.updateProgress(
            taskId = taskId,
            anchorMediaPath = anchorMediaPath,
            processedCount = processedCount.coerceAtLeast(0),
            totalCount = totalCount.coerceAtLeast(0),
            status = status
        )
    }

    override suspend fun getStates(taskId: Long): List<TaskMediaStateEntity> = dao.getStatesForTask(taskId)

    override fun observeStates(taskId: Long): Flow<List<TaskMediaStateEntity>> = dao.observeStatesForTask(taskId)

    override suspend fun getDecisionMap(taskId: Long): Map<String, String> =
        dao.getStatesForTask(taskId).associate { it.mediaPath to it.decision }

    // ----- per-project target albums -----

    override suspend fun ensureTargetAlbumsInitialized(taskId: Long) {
        if (taskId <= 0L) return
        // Fast path: an initialized task never touches the preferences flow again.
        if (targetDao.isInitialized(taskId) != false) return
        val defaults = preferencesRepository.targetFavoriteFoldersFlow.first()
        val now = System.currentTimeMillis()
        val entities = defaults.mapIndexed { index, path ->
            TaskTargetAlbumEntity(
                taskId = taskId,
                path = path,
                name = path.substringAfterLast('/').ifBlank { path },
                position = index,
                addedAt = now
            )
        }
        targetDao.ensureInitialized(taskId, entities)
    }

    override fun observeTargetAlbums(taskId: Long): Flow<List<TaskTargetAlbumEntity>> =
        targetDao.observeForTask(taskId)

    override suspend fun getTargetAlbums(taskId: Long): List<TaskTargetAlbumEntity> {
        if (taskId <= 0L) return emptyList()
        ensureTargetAlbumsInitialized(taskId)
        return targetDao.getForTask(taskId)
    }

    override suspend fun addTargetAlbum(taskId: Long, path: String, name: String): Boolean {
        if (taskId <= 0L || path.isBlank()) return false
        ensureTargetAlbumsInitialized(taskId)
        return targetDao.addTarget(
            taskId = taskId,
            path = path,
            name = name.ifBlank { path.substringAfterLast('/').ifBlank { path } },
            addedAt = System.currentTimeMillis()
        )
    }

    override suspend fun removeTargetAlbum(taskId: Long, path: String): Int {
        if (taskId <= 0L || path.isBlank()) return 0
        return targetDao.removeTargetAndPendingMoves(taskId, path, MediaDecision.PENDING_MOVE)
    }

    override suspend fun renameTargetAlbum(
        taskId: Long,
        oldPath: String,
        newPath: String,
        newName: String
    ): Int {
        if (taskId <= 0L || oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return 0
        return targetDao.renameTargetAndPendingMoves(
            taskId = taskId,
            oldPath = oldPath,
            newPath = newPath,
            newName = newName,
            pendingMoveDecision = MediaDecision.PENDING_MOVE
        )
    }

    override suspend fun countPendingMovesTo(taskId: Long, targetPath: String): Int {
        if (taskId <= 0L || targetPath.isBlank()) return 0
        return targetDao.countPendingMovesTo(taskId, MediaDecision.PENDING_MOVE, targetPath)
    }

    override suspend fun pendingMoveCountsByTarget(taskId: Long): Map<String, Int> {
        if (taskId <= 0L) return emptyMap()
        return targetDao.countPendingMovesByTarget(taskId, MediaDecision.PENDING_MOVE)
            .associate { it.targetBucketPath to it.count }
    }

    override suspend fun saveState(
        taskId: Long,
        mediaPath: String,
        mediaId: Long,
        decision: String,
        targetBucketPath: String?,
        isNewExternal: Boolean
    ) {
        dao.upsertState(
            TaskMediaStateEntity(
                taskId = taskId,
                mediaPath = mediaPath,
                mediaId = mediaId,
                decision = decision,
                targetBucketPath = targetBucketPath,
                isNewExternal = isNewExternal,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun saveStates(states: List<TaskMediaStateEntity>) {
        if (states.isEmpty()) return
        dao.upsertStates(states)
    }

    override suspend fun clearState(taskId: Long, mediaPath: String) {
        dao.deleteState(taskId, mediaPath)
    }

    override suspend fun clearStates(taskId: Long, mediaPaths: Collection<String>) {
        if (mediaPaths.isEmpty()) return
        // SQLite caps the number of bound variables per statement, so a very large cleanup is
        // chunked instead of failing halfway through.
        mediaPaths.chunked(MAX_BOUND_PATHS).forEach { chunk -> dao.deleteStates(taskId, chunk) }
    }

    override suspend fun clearStatesWithDecisions(taskId: Long, decisions: Collection<String>) {
        if (decisions.isEmpty()) return
        dao.deleteStatesWithDecisions(taskId, decisions)
    }

    override suspend fun countStatesWithDecisions(taskId: Long, decisions: Collection<String>): Int =
        if (decisions.isEmpty()) 0 else dao.countStatesWithDecisions(taskId, decisions)

    /** Maps a swiper action onto the persisted decision vocabulary. */
    companion object {
        const val DEFAULT_TASK_TITLE = "PhotoSweep"

        /**
         * Conservative bound for `... AND mediaPath IN (...)`.
         *
         * SQLite's default limit is 999 variables; 900 leaves room for the task id and stays well
         * inside every build SQLite that Android ships.
         */
        private const val MAX_BOUND_PATHS = 900

        fun decisionFor(actionName: String): String = when (actionName) {
            MediaDecision.KEEP -> MediaDecision.KEEP
            MediaDecision.DELETE -> MediaDecision.DELETE
            MediaDecision.MOVE -> MediaDecision.MOVE
            MediaDecision.SKIP -> MediaDecision.SKIP
            MediaDecision.PENDING_DELETE -> MediaDecision.PENDING_DELETE
            MediaDecision.PENDING_MOVE -> MediaDecision.PENDING_MOVE
            else -> MediaDecision.PENDING
        }
    }
}
