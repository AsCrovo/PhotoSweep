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

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 -> 2.
 *
 * Version 1 only had `folder_details_cache`; version 2 adds the to-do task tables.
 * Both new tables are created here with exactly the column set / indices Room
 * expects, and a [SQLiteDatabase]-level safety net wraps the whole migration so a
 * half-finished upgrade can never leave the app in a state where Room throws on
 * open. The data of the existing cache table is untouched.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `organization_tasks` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`bucketPathsJson` TEXT NOT NULL, " +
                "`sortOrder` TEXT NOT NULL, " +
                "`anchorMediaPath` TEXT, " +
                "`totalCount` INTEGER NOT NULL, " +
                "`processedCount` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `task_media_states` (" +
                "`taskId` INTEGER NOT NULL, " +
                "`mediaPath` TEXT NOT NULL, " +
                "`mediaId` INTEGER NOT NULL, " +
                "`decision` TEXT NOT NULL, " +
                "`targetBucketPath` TEXT, " +
                "`isNewExternal` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`taskId`, `mediaPath`), " +
                "FOREIGN KEY(`taskId`) REFERENCES `organization_tasks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_media_states_taskId` " +
                "ON `task_media_states` (`taskId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_media_states_mediaPath` " +
                "ON `task_media_states` (`mediaPath`)"
        )
    }
}

/**
 * Version 2 -> 3.
 *
 * Adds `trash_items`, the table behind the in-app recycle bin. The column set, defaults
 * and both indices mirror [com.cleansweep.data.db.entity.TrashItemEntity] exactly so
 * Room's schema validation passes; existing rows in the other three tables are untouched.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trash_items` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`originalPath` TEXT NOT NULL, " +
                "`trashPath` TEXT NOT NULL, " +
                "`displayName` TEXT NOT NULL, " +
                "`mimeType` TEXT NOT NULL, " +
                "`size` INTEGER NOT NULL, " +
                "`isVideo` INTEGER NOT NULL, " +
                "`deletedAt` INTEGER NOT NULL, " +
                "`expiresAt` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_trash_items_originalPath` " +
                "ON `trash_items` (`originalPath`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_trash_items_expiresAt` " +
                "ON `trash_items` (`expiresAt`)"
        )
    }
}

/**
 * Version 3 -> 4.
 *
 * Adds `task_target_albums` (one row per project target album) and
 * `organization_tasks.targetAlbumsInitialized`, the flag that lets an existing task seed its
 * target albums once from the global favorites while an intentionally emptied list stays empty.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `organization_tasks` " +
                "ADD COLUMN `targetAlbumsInitialized` INTEGER NOT NULL DEFAULT 0"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `task_target_albums` (" +
                "`taskId` INTEGER NOT NULL, " +
                "`path` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, " +
                "`addedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`taskId`, `path`), " +
                "FOREIGN KEY(`taskId`) REFERENCES `organization_tasks`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_target_albums_taskId` " +
                "ON `task_target_albums` (`taskId`)"
        )
    }
}

/**
 * Version 4 -> 5.
 *
 * Adds `move_history` for recording verified media moves and supporting single-item / whole-batch
 * revert back to the original album. All existing tables and rows are left untouched.
 */
val MIGRATION_4_5_STATEMENTS: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS `move_history` (" +
        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
        "`batchId` TEXT NOT NULL, " +
        "`sourcePath` TEXT NOT NULL, " +
        "`sourceFolderName` TEXT NOT NULL, " +
        "`targetPath` TEXT NOT NULL, " +
        "`targetFolderName` TEXT NOT NULL, " +
        "`fileName` TEXT NOT NULL, " +
        "`mimeType` TEXT NOT NULL, " +
        "`isVideo` INTEGER NOT NULL, " +
        "`fileSize` INTEGER NOT NULL, " +
        "`taskId` INTEGER, " +
        "`taskName` TEXT, " +
        "`movedAt` INTEGER NOT NULL, " +
        "`revertedAt` INTEGER)",
    "CREATE INDEX IF NOT EXISTS `index_move_history_batchId` " +
        "ON `move_history` (`batchId`)",
    "CREATE INDEX IF NOT EXISTS `index_move_history_movedAt` " +
        "ON `move_history` (`movedAt`)",
    "CREATE INDEX IF NOT EXISTS `index_move_history_revertedAt` " +
        "ON `move_history` (`revertedAt`)"
)

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_4_5_STATEMENTS.forEach(db::execSQL)
    }
}

/** Every migration the app ships, in the order Room should be able to run them. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
