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

package com.cleansweep.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One photo or video sitting in the in-app recycle bin.
 *
 * The file itself lives under the hidden `.PhotoSweepTrash` directory, which carries a
 * `.nomedia` marker so no system or vendor gallery indexes it. This row remembers where the
 * file came from, so [com.cleansweep.data.repository.TrashRepository] can put it back on the
 * original path, and when the row expires, so the bin can clean itself up after 30 days.
 */
@Entity(
    tableName = "trash_items",
    indices = [Index("originalPath"), Index("expiresAt")]
)
data class TrashItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** Absolute path the file had before it was trashed. */
    val originalPath: String,
    /** Absolute path of the file inside the recycle bin directory. */
    val trashPath: String,
    val displayName: String,
    val mimeType: String,
    val size: Long,
    val isVideo: Boolean,
    /** Wall-clock time the item entered the bin. */
    val deletedAt: Long,
    /** Wall-clock time the bin may drop the item without asking. */
    val expiresAt: Long = deletedAt + TRASH_RETENTION_MILLIS
) {
    companion object {
        /** How long a trashed item stays restorable: 30 days. */
        const val TRASH_RETENTION_MILLIS: Long = 30L * 24L * 60L * 60L * 1000L
    }
}
