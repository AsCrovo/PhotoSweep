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
import com.cleansweep.data.db.entity.MoveHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MoveHistoryDao {

    @Query("SELECT * FROM move_history ORDER BY movedAt DESC, id DESC")
    fun observeAll(): Flow<List<MoveHistoryEntity>>

    @Query("SELECT * FROM move_history ORDER BY movedAt DESC, id DESC")
    suspend fun getAll(): List<MoveHistoryEntity>

    @Query(
        "SELECT * FROM move_history " +
            "WHERE fileName LIKE '%' || :query || '%' COLLATE NOCASE " +
            "OR sourceFolderName LIKE '%' || :query || '%' COLLATE NOCASE " +
            "OR targetFolderName LIKE '%' || :query || '%' COLLATE NOCASE " +
            "OR COALESCE(taskName, '') LIKE '%' || :query || '%' COLLATE NOCASE " +
            "ORDER BY movedAt DESC, id DESC"
    )
    fun search(query: String): Flow<List<MoveHistoryEntity>>

    @Query("SELECT * FROM move_history WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<MoveHistoryEntity>

    @Query("SELECT * FROM move_history WHERE batchId = :batchId ORDER BY movedAt DESC, id DESC")
    suspend fun getByBatchId(batchId: String): List<MoveHistoryEntity>

    @Query(
        "SELECT * FROM move_history " +
            "WHERE batchId = :batchId AND revertedAt IS NULL " +
            "ORDER BY movedAt DESC, id DESC"
    )
    suspend fun getActiveByBatchId(batchId: String): List<MoveHistoryEntity>

    @Query("SELECT COUNT(*) FROM move_history")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM move_history WHERE revertedAt IS NULL")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM move_history")
    suspend fun count(): Int

    @Insert
    suspend fun insertAll(items: List<MoveHistoryEntity>): List<Long>

    @Query(
        "UPDATE move_history SET revertedAt = :revertedAt " +
            "WHERE id IN (:ids) AND revertedAt IS NULL"
    )
    suspend fun markReverted(ids: List<Long>, revertedAt: Long)

    @Query(
        "DELETE FROM move_history WHERE id NOT IN (" +
            "SELECT id FROM move_history ORDER BY movedAt DESC, id DESC LIMIT :maxRows" +
            ")"
    )
    suspend fun pruneToLimit(maxRows: Int)

    @Query("DELETE FROM move_history")
    suspend fun deleteAll()

    /**
     * Inserts newly verified moves and trims older rows beyond [maxRows] in a single transaction.
     */
    @Transaction
    suspend fun insertAndPrune(
        items: List<MoveHistoryEntity>,
        maxRows: Int = MoveHistoryEntity.MAX_RETAINED_RECORDS
    ): List<Long> {
        if (items.isEmpty()) return emptyList()
        val ids = insertAll(items)
        if (maxRows > 0) {
            pruneToLimit(maxRows)
        }
        return ids
    }
}
