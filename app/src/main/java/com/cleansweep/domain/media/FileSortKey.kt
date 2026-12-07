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

package com.cleansweep.domain.media

import com.cleansweep.domain.model.MediaSortOrder
import java.util.Locale

/**
 * One file's ordering inputs, resolved **once** before sorting.
 *
 * The old comparator called `File.lastModified()` and `File.length()` from inside
 * `compareBy` / `compareByDescending`. A comparator runs O(n log n) times, so opening a 13'000 photo
 * album performed roughly 180'000 `stat` syscalls on the main-thread-blocking path — the dominant
 * reason large albums took seconds to appear.
 *
 * Resolving the keys up front turns that into exactly one stat per file, and lets the values come from
 * the already-fetched MediaStore cursor whenever possible (no IO at all for indexed files).
 *
 * Pure Kotlin: this is plain data, so the ordering can be unit tested without a device.
 */
data class FileSortKey(
    /** Absolute path; also the deterministic tie breaker of every ordering. */
    val path: String,
    /** Capture date in milliseconds, already normalized by [MediaTimestampNormalizer]. */
    val dateTakenMillis: Long,
    /** Last-modified date in milliseconds, already normalized. */
    val dateModifiedMillis: Long,
    /** Size in bytes. */
    val sizeBytes: Long,
    /** Display name lower-cased with [Locale.ROOT], so ordering is locale independent. */
    val nameLowercase: String
) {

    companion object {

        /** Builds the key, lower-casing the name exactly once. */
        fun of(
            path: String,
            dateTakenMillis: Long,
            dateModifiedMillis: Long,
            sizeBytes: Long,
            name: String
        ): FileSortKey = FileSortKey(
            path = path,
            dateTakenMillis = dateTakenMillis,
            dateModifiedMillis = dateModifiedMillis,
            sizeBytes = sizeBytes,
            nameLowercase = name.lowercase(Locale.ROOT)
        )

        /** The ordering for [order] over pre-resolved keys. */
        fun comparatorFor(order: MediaSortOrder): Comparator<FileSortKey> {
            val primary: Comparator<FileSortKey> = when (order) {
                MediaSortOrder.DATE_TAKEN_DESC -> compareByDescending { it.dateTakenMillis }
                MediaSortOrder.DATE_TAKEN_ASC -> compareBy { it.dateTakenMillis }
                MediaSortOrder.DATE_MODIFIED_DESC -> compareByDescending { it.dateModifiedMillis }
                MediaSortOrder.DATE_MODIFIED_ASC -> compareBy { it.dateModifiedMillis }
                MediaSortOrder.NAME_ASC -> compareBy { it.nameLowercase }
                MediaSortOrder.NAME_DESC -> compareByDescending { it.nameLowercase }
                MediaSortOrder.SIZE_DESC -> compareByDescending { it.sizeBytes }
                MediaSortOrder.SIZE_ASC -> compareBy { it.sizeBytes }
            }
            // The absolute path makes the order deterministic when the primary key ties, which is
            // essential here: the queue is streamed in batches, so a stable order has to hold across
            // the whole album or the swiper would jump around while loading.
            return primary.thenBy { it.path }
        }
    }
}
