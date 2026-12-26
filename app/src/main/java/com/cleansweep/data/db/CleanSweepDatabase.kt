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
import com.cleansweep.data.db.dao.MoveHistoryDao
import com.cleansweep.data.db.dao.OrganizationTaskDao
import com.cleansweep.data.db.dao.TaskTargetAlbumDao
import com.cleansweep.data.db.dao.TrashDao
import com.cleansweep.data.db.entity.FolderDetailsCache
import com.cleansweep.data.db.entity.MoveHistoryEntity
import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskMediaStateEntity
import com.cleansweep.data.db.entity.TaskTargetAlbumEntity
import com.cleansweep.data.db.entity.TrashItemEntity

/**
 * PhotoSweep database.
 *
 * Version 2 adds the to-do task tables ([OrganizationTaskEntity] /
 * [TaskMediaStateEntity]) on top of the folder details cache that keeps folder
 * lists instant. Version 3 adds [TrashItemEntity] / [TrashDao], the backing store
 * of the in-app recycle bin. Version 4 adds [TaskTargetAlbumEntity] /
 * [TaskTargetAlbumDao], the per-project target album list. Version 5 adds
 * [MoveHistoryEntity] / [MoveHistoryDao], recording verified moves for audit and
 * one-tap revert back to the original album. Every table that existed purely to
 * serve the removed duplicate / similar media scanner has been dropped, so this
 * stays a clean schema for the `com.photosweep` package.
 */
@Database(
    entities = [
        FolderDetailsCache::class,
        OrganizationTaskEntity::class,
        TaskMediaStateEntity::class,
        TaskTargetAlbumEntity::class,
        TrashItemEntity::class,
        MoveHistoryEntity::class
    ],
    version = 5,
    autoMigrations = [],
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class CleanSweepDatabase : RoomDatabase() {
    abstract fun folderDetailsDao(): FolderDetailsDao

    abstract fun organizationTaskDao(): OrganizationTaskDao

    abstract fun taskTargetAlbumDao(): TaskTargetAlbumDao

    abstract fun trashDao(): TrashDao

    abstract fun moveHistoryDao(): MoveHistoryDao

    companion object {
        const val DATABASE_NAME = "photosweep_db"

        /** Room's schema version this class describes; bumped once per phase. */
        const val VERSION = 5
    }
}
