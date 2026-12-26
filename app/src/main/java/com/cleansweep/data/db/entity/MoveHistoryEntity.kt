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
 * Persists one verified media move so the user can review where photos/videos went and move them
 * back to their original album.
 *
 * Only moves that passed [com.cleansweep.domain.mover.MoveVerificationPolicy] (excluding no-ops
 * and failures) are written here. Moves applied together in one "Apply Changes" run share the same
 * [batchId] so the UI can group them and revert an entire batch in one authorization dialog.
 */
@Entity(
    tableName = "move_history",
    indices = [
        Index("batchId"),
        Index("movedAt"),
        Index("revertedAt")
    ]
)
data class MoveHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** Identifier shared by all moves executed in the same apply batch. */
    val batchId: String,
    /** Original absolute file path before the move. */
    val sourcePath: String,
    /** Original album folder display name (parent directory name of [sourcePath]). */
    val sourceFolderName: String,
    /** Verified absolute file path after the move landed. */
    val targetPath: String,
    /** Destination album folder display name (parent directory name of [targetPath]). */
    val targetFolderName: String,
    /** File display name at the destination. */
    val fileName: String,
    /** MIME type such as `image/jpeg` or `video/mp4`. */
    val mimeType: String,
    /** True when the moved media item is a video. */
    val isVideo: Boolean,
    /** Verified file size in bytes. */
    val fileSize: Long,
    /** Optional organizing task id that initiated the move. */
    val taskId: Long? = null,
    /** Optional snapshot of the task title at the time the move completed. */
    val taskName: String? = null,
    /** Wall-clock timestamp (epoch millis) when the verified move completed. */
    val movedAt: Long,
    /** Wall-clock timestamp (epoch millis) when the item was moved back, or `null` if active. */
    val revertedAt: Long? = null
) {
    val isReverted: Boolean get() = revertedAt != null

    companion object {
        /** Upper bound of retained rows to prevent unbounded database growth. */
        const val MAX_RETAINED_RECORDS = 5000
    }
}
