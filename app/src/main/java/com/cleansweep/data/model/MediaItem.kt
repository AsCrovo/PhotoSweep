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

package com.cleansweep.data.model

import android.net.Uri
import android.os.Parcelable
import com.cleansweep.domain.model.SortableMedia
import com.cleansweep.domain.search.QueueSearchable
import com.cleansweep.domain.sync.SyncedMedia
import kotlinx.parcelize.Parcelize
import java.io.File

@Parcelize
data class MediaItem(
    val id: String,
    val uri: Uri,
    override val displayName: String,
    val mimeType: String,
    val dateAdded: Long,
    override val dateModified: Long,
    override val size: Long,
    val bucketId: String,
    val bucketName: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    /**
     * Capture time in milliseconds. Falls back to [dateModified] when MediaStore has no
     * DATE_TAKEN value for the row (videos and freshly pushed files often do not).
     */
    override val dateTaken: Long = dateModified
) : Parcelable, SortableMedia, SyncedMedia, QueueSearchable {

    /** The absolute path doubles as the stable identity of a media item. */
    override val sortId: String
        get() = id

    /** Identity used by the queue sync engine; same value as [sortId]. */
    override val mediaPath: String
        get() = id

    // ----- Phase 4: queue search and jump -----

    /** Identity the queue search matches and jumps by; same value as [mediaPath]. */
    override val queuePath: String
        get() = id

    /** File name the queue search matches on. */
    override val queueFileName: String
        get() = displayName

    /** Album the photo belongs to, i.e. the name of its parent directory. */
    override val queueAlbumName: String
        get() = bucketName

    /** Capture time the date buckets are built from. */
    override val queueDateTaken: Long
        get() = dateTaken

    /** Fallback timestamp used when [dateTaken] is missing. */
    override val queueDateModified: Long
        get() = dateModified

    val isImage: Boolean
        get() = !isVideo

    val filePath: String
        get() = when (uri.scheme) {
            "file" -> uri.path ?: ""
            else -> ""
        }

    val file: File
        get() = if (filePath.isNotEmpty()) File(filePath) else File("")
}
