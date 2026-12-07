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

package com.cleansweep.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.cleansweep.data.db.converter.Converters
import com.cleansweep.data.db.dao.FolderDetailsDao
import com.cleansweep.data.db.entity.FolderDetailsCache

/**
 * PhotoSweep database.
 *
 * Only the folder details cache survives here: it is part of the indexing /
 * thumbnail pre-warm infrastructure that keeps folder lists instant. Every table
 * that existed purely to serve the removed duplicate / similar media scanner has
 * been dropped, so this is a clean schema for the new `com.photosweep` package.
 */
@Database(
    entities = [
        FolderDetailsCache::class
    ],
    version = 1,
    autoMigrations = [],
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class CleanSweepDatabase : RoomDatabase() {
    abstract fun folderDetailsDao(): FolderDetailsDao

    companion object {
        const val DATABASE_NAME = "photosweep_db"
    }
}
