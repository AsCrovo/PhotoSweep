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
import com.cleansweep.data.db.entity.TrashItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrashDao {

    @Query("SELECT * FROM trash_items ORDER BY deletedAt DESC, id DESC")
    fun observeAll(): Flow<List<TrashItemEntity>>

    @Query("SELECT * FROM trash_items ORDER BY deletedAt DESC, id DESC")
    suspend fun getAll(): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE id = :id")
    suspend fun getById(id: Long): TrashItemEntity?

    /**
     * The original paths of everything currently in the bin.
     *
     * Used by the swiper to tell "we trashed this" apart from "another app deleted this" without
     * loading whole rows for a glance at the paths.
     */
    @Query("SELECT originalPath FROM trash_items")
    suspend fun getAllOriginalPaths(): List<String>

    @Query("SELECT * FROM trash_items WHERE trashPath = :trashPath LIMIT 1")
    suspend fun getByTrashPath(trashPath: String): TrashItemEntity?

    @Query("SELECT COUNT(*) FROM trash_items")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM trash_items")
    fun observeCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(size), 0) FROM trash_items")
    suspend fun totalBytes(): Long

    @Query("SELECT COALESCE(SUM(size), 0) FROM trash_items")
    fun observeTotalBytes(): Flow<Long>

    @Query("SELECT * FROM trash_items WHERE expiresAt <= :now")
    suspend fun getExpired(now: Long): List<TrashItemEntity>

    @Insert
    suspend fun insert(item: TrashItemEntity): Long

    @Insert
    suspend fun insertAll(items: List<TrashItemEntity>): List<Long>

    @Query("DELETE FROM trash_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM trash_items WHERE trashPath = :trashPath")
    suspend fun deleteByTrashPath(trashPath: String)

    @Query("DELETE FROM trash_items")
    suspend fun deleteAll()
}
