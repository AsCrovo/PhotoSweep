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

package com.cleansweep.di

import android.content.Context
import androidx.room.Room
import com.cleansweep.BuildConfig
import com.cleansweep.data.db.ALL_MIGRATIONS
import com.cleansweep.data.db.CleanSweepDatabase
import com.cleansweep.data.db.dao.FolderDetailsDao
import com.cleansweep.data.db.dao.MoveHistoryDao
import com.cleansweep.data.db.dao.OrganizationTaskDao
import com.cleansweep.data.db.dao.TaskTargetAlbumDao
import com.cleansweep.data.db.dao.TrashDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CleanSweepDatabase {
        return Room.databaseBuilder(
            context,
            CleanSweepDatabase::class.java,
            CleanSweepDatabase.DATABASE_NAME
        )
            .addMigrations(*ALL_MIGRATIONS)
            .apply {
                // Plan A-1, hardening: the destructive fallback used to be unconditional, so any
                // schema surprise in a **release** build silently dropped `organization_tasks` and
                // the recycle bin. Losing a user's whole to-do list and trash history is never an
                // acceptable price for a version mismatch, so the escape hatch now exists only in
                // debug builds, where a bad schema is the developer's own business.
                //
                // Release builds keep the explicit migrations (all 1 -> 5) and fail loudly instead:
                // an `IllegalStateException` from Room is recoverable, a wiped database is not.
                if (BuildConfig.DEBUG) {
                    fallbackToDestructiveMigration(dropAllTables = true)
                }
            }
            .build()
    }

    @Provides
    @Singleton
    fun provideFolderDetailsDao(database: CleanSweepDatabase): FolderDetailsDao {
        return database.folderDetailsDao()
    }

    @Provides
    @Singleton
    fun provideOrganizationTaskDao(database: CleanSweepDatabase): OrganizationTaskDao {
        return database.organizationTaskDao()
    }

    @Provides
    @Singleton
    fun provideTaskTargetAlbumDao(database: CleanSweepDatabase): TaskTargetAlbumDao {
        return database.taskTargetAlbumDao()
    }

    @Provides
    @Singleton
    fun provideTrashDao(database: CleanSweepDatabase): TrashDao {
        return database.trashDao()
    }

    @Provides
    @Singleton
    fun provideMoveHistoryDao(database: CleanSweepDatabase): MoveHistoryDao {
        return database.moveHistoryDao()
    }
}
