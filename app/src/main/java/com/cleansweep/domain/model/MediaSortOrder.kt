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

package com.cleansweep.domain.model

import java.util.Locale

/**
 * The dimensions a media queue can be ordered by.
 *
 * The enum name is what gets persisted inside [com.cleansweep.data.db.entity.OrganizationTaskEntity.sortOrder],
 * so the names must stay stable.
 */
enum class MediaSortOrder {
    /** Date taken (newest first). The default for a freshly created task. */
    DATE_TAKEN_DESC,

    /** Date taken (oldest first). */
    DATE_TAKEN_ASC,

    /** Last modified date (newest first). */
    DATE_MODIFIED_DESC,

    /** Last modified date (oldest first). */
    DATE_MODIFIED_ASC,

    /** File name A -> Z. */
    NAME_ASC,

    /** File name Z -> A. */
    NAME_DESC,

    /** File size, biggest first. */
    SIZE_DESC,

    /** File size, smallest first. */
    SIZE_ASC;

    companion object {
        val DEFAULT: MediaSortOrder = DATE_TAKEN_DESC

        /**
         * Tolerant parser used when reading the persisted value, so a corrupted or
         * unknown row can never crash the task list.
         */
        fun fromNameOrNull(name: String?): MediaSortOrder? =
            entries.firstOrNull { it.name == name }

        fun fromNameOrDefault(name: String?): MediaSortOrder =
            fromNameOrNull(name) ?: DEFAULT
    }
}

/**
 * The subset of media attributes the sorting layer needs.
 *
 * Keeping this as an interface (instead of depending on the Android-backed
 * [com.cleansweep.data.model.MediaItem]) means the ordering rules can be unit
 * tested on a plain JVM without Robolectric.
 */
interface SortableMedia {
    /** Absolute path / stable identity of the media item. Used as the tie breaker. */
    val sortId: String

    /** Capture date in milliseconds, falling back to the modified date when unknown. */
    val dateTaken: Long

    /** Last modified date in milliseconds. */
    val dateModified: Long

    /** Display / file name. */
    val displayName: String

    /** Size in bytes. */
    val size: Long
}

/**
 * Applies [order] to [items].
 *
 * Every rule is *stable*: items that compare equal keep their original relative
 * order, and the media path is always used as a final deterministic tie breaker
 * so the same input always produces the same queue.
 */
fun <T : SortableMedia> List<T>.sortedByMediaOrder(order: MediaSortOrder): List<T> {
    val comparator: Comparator<T> = when (order) {
        MediaSortOrder.DATE_TAKEN_DESC -> compareByDescending<T> { it.dateTaken }
        MediaSortOrder.DATE_TAKEN_ASC -> compareBy<T> { it.dateTaken }
        MediaSortOrder.DATE_MODIFIED_DESC -> compareByDescending<T> { it.dateModified }
        MediaSortOrder.DATE_MODIFIED_ASC -> compareBy<T> { it.dateModified }
        MediaSortOrder.NAME_ASC -> compareBy<T> { it.nameKey() }
        MediaSortOrder.NAME_DESC -> compareByDescending<T> { it.nameKey() }
        MediaSortOrder.SIZE_DESC -> compareByDescending<T> { it.size }
        MediaSortOrder.SIZE_ASC -> compareBy<T> { it.size }
    }.thenBy { it.sortId }

    return sortedWith(comparator)
}

private fun SortableMedia.nameKey(): String = displayName.lowercase(Locale.ROOT)
