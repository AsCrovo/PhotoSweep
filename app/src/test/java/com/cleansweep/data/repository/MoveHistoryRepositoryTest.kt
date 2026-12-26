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

import com.cleansweep.data.db.dao.MoveHistoryDao
import com.cleansweep.data.db.entity.MoveHistoryEntity
import com.cleansweep.domain.history.MoveHistoryPolicy
import com.cleansweep.domain.mover.MoveVerificationPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveHistoryRepositoryTest {

    private class FakeMoveHistoryDao : MoveHistoryDao {
        private var nextId = 1L
        private val rows = MutableStateFlow<List<MoveHistoryEntity>>(emptyList())

        override fun observeAll(): Flow<List<MoveHistoryEntity>> =
            rows.map { list -> list.sortedWith(compareByDescending<MoveHistoryEntity> { it.movedAt }.thenByDescending { it.id }) }

        override suspend fun getAll(): List<MoveHistoryEntity> = observeAll().first()

        override fun search(query: String): Flow<List<MoveHistoryEntity>> =
            observeAll().map { list ->
                list.filter { row ->
                    row.fileName.contains(query, ignoreCase = true) ||
                        row.sourceFolderName.contains(query, ignoreCase = true) ||
                        row.targetFolderName.contains(query, ignoreCase = true) ||
                        row.taskName.orEmpty().contains(query, ignoreCase = true)
                }
            }

        override suspend fun getByIds(ids: List<Long>): List<MoveHistoryEntity> =
            rows.value.filter { it.id in ids }

        override suspend fun getByBatchId(batchId: String): List<MoveHistoryEntity> =
            getAll().filter { it.batchId == batchId }

        override suspend fun getActiveByBatchId(batchId: String): List<MoveHistoryEntity> =
            getAll().filter { it.batchId == batchId && it.revertedAt == null }

        override fun observeTotalCount(): Flow<Int> = rows.map { it.size }

        override fun observeActiveCount(): Flow<Int> = rows.map { list -> list.count { it.revertedAt == null } }

        override suspend fun count(): Int = rows.value.size

        override suspend fun insertAll(items: List<MoveHistoryEntity>): List<Long> {
            val insertedIds = mutableListOf<Long>()
            val added = items.map { item ->
                val assignedId = if (item.id > 0L) item.id else nextId++
                insertedIds += assignedId
                item.copy(id = assignedId)
            }
            rows.value = rows.value + added
            return insertedIds
        }

        override suspend fun markReverted(ids: List<Long>, revertedAt: Long) {
            rows.value = rows.value.map { row ->
                if (row.id in ids && row.revertedAt == null) row.copy(revertedAt = revertedAt) else row
            }
        }

        override suspend fun pruneToLimit(maxRows: Int) {
            val sorted = rows.value.sortedWith(compareByDescending<MoveHistoryEntity> { it.movedAt }.thenByDescending { it.id })
            rows.value = sorted.take(maxRows)
        }

        override suspend fun deleteAll() {
            rows.value = emptyList()
        }
    }

    private fun candidate(
        sourcePath: String,
        targetPath: String?,
        fileName: String,
        isVideo: Boolean = false,
        fileSize: Long = 2048L,
        successful: Boolean = true,
        isNoOp: Boolean = false,
        verificationCode: MoveVerificationPolicy.ResultCode? = MoveVerificationPolicy.ResultCode.VERIFIED
    ) = MoveHistoryPolicy.RecordCandidate(
        sourcePath = sourcePath,
        targetPath = targetPath,
        fileName = fileName,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        isVideo = isVideo,
        fileSize = fileSize,
        successful = successful,
        hasResultingItem = targetPath != null,
        isNoOp = isNoOp,
        verificationCode = verificationCode
    )

    @Test
    fun recordCandidates_persistsOnlyVerifiedNonNoOpsAndSharesBatchId() = runTest {
        val dao = FakeMoveHistoryDao()
        val repo = MoveHistoryRepository(dao)

        val candidates = listOf(
            candidate(
                sourcePath = "/storage/emulated/0/DCIM/Camera/a.jpg",
                targetPath = "/storage/emulated/0/Pictures/Travel/a.jpg",
                fileName = "a.jpg",
                fileSize = 4096L
            ),
            candidate(
                sourcePath = "/storage/emulated/0/DCIM/Camera/b.mp4",
                targetPath = "/storage/emulated/0/Pictures/Travel/b.mp4",
                fileName = "b.mp4",
                isVideo = true,
                fileSize = 9000L
            ),
            // No-op: must NOT be recorded
            candidate(
                sourcePath = "/storage/emulated/0/DCIM/Camera/noop.jpg",
                targetPath = "/storage/emulated/0/DCIM/Camera/noop.jpg",
                fileName = "noop.jpg",
                isNoOp = true
            ),
            // Failed move: must NOT be recorded
            candidate(
                sourcePath = "/storage/emulated/0/DCIM/Camera/fail.jpg",
                targetPath = null,
                fileName = "fail.jpg",
                successful = false,
                verificationCode = MoveVerificationPolicy.ResultCode.SOURCE_STILL_EXISTS
            )
        )

        val inserted = repo.recordCandidates(
            candidates = candidates,
            taskId = 42L,
            taskName = "Weekend Photos",
            batchId = "batch-123",
            movedAt = 50_000L
        )

        assertEquals(2, inserted)
        val stored = repo.allHistoryFlow.first()
        assertEquals(2, stored.size)
        assertTrue(stored.all { it.batchId == "batch-123" })
        assertTrue(stored.all { it.taskId == 42L && it.taskName == "Weekend Photos" })
        assertTrue(stored.all { it.sourceFolderName == "Camera" && it.targetFolderName == "Travel" })
        assertTrue(stored.all { it.revertedAt == null })
    }

    @Test
    fun recordCandidates_prunesOldestBeyondLimit() = runTest {
        val dao = FakeMoveHistoryDao()
        val repo = MoveHistoryRepository(dao)

        repeat(5) { idx ->
            repo.recordCandidates(
                candidates = listOf(
                    candidate(
                        sourcePath = "/a/$idx.jpg",
                        targetPath = "/b/$idx.jpg",
                        fileName = "$idx.jpg"
                    )
                ),
                taskId = null,
                taskName = null,
                movedAt = 1000L * (idx + 1),
                maxRetainedRows = 3
            )
        }

        val remaining = repo.allHistoryFlow.first()
        assertEquals(3, remaining.size)
        assertEquals(listOf("4.jpg", "3.jpg", "2.jpg"), remaining.map { it.fileName })
    }

    @Test
    fun searchAndMarkRevertedAndClearAll_behaveAsExpected() = runTest {
        val dao = FakeMoveHistoryDao()
        val repo = MoveHistoryRepository(dao)

        repo.recordCandidates(
            candidates = listOf(
                candidate(
                    sourcePath = "/DCIM/Camera/cat.jpg",
                    targetPath = "/Pictures/Pets/cat.jpg",
                    fileName = "cat.jpg"
                ),
                candidate(
                    sourcePath = "/DCIM/Screenshots/doc.png",
                    targetPath = "/Pictures/Work/doc.png",
                    fileName = "doc.png"
                )
            ),
            taskId = 1L,
            taskName = "Daily Sort",
            batchId = "b-1",
            movedAt = 10_000L
        )

        assertEquals(1, repo.observeHistory("pets").first().size)
        assertEquals(1, repo.observeHistory("screenshots").first().size)
        assertEquals(2, repo.observeHistory("daily").first().size)
        assertEquals(2, repo.observeHistory("  ").first().size)

        val catRow = repo.observeHistory("cat").first().single()
        repo.markReverted(listOf(catRow.id), revertedAt = 20_000L)
        // Second markReverted must not overwrite the original revertedAt timestamp
        repo.markReverted(listOf(catRow.id), revertedAt = 99_999L)

        val afterRevert = repo.getByIds(listOf(catRow.id)).single()
        assertEquals(20_000L, afterRevert.revertedAt)
        assertEquals(1, repo.activeCountFlow.first())
        assertEquals(2, repo.totalCountFlow.first())

        val docRow = repo.observeHistory("doc").first().single()
        assertNull(docRow.revertedAt)
        assertNotNull(afterRevert.revertedAt)

        repo.clearAll()
        assertEquals(0, repo.totalCountFlow.first())
    }
}
