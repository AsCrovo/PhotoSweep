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

package com.cleansweep.data.repository

/**
 * Encodes and decodes DataStore path lists/sets as JSON arrays so paths containing commas
 * (e.g. `DCIM/Paris, France/IMG_001.jpg`) are never corrupted.
 *
 * Backward-compatible on read: values saved by older builds using plain comma separation
 * are still decoded gracefully and automatically re-encoded as JSON on the next write.
 */
object PreferencePathSetCodec {

    fun encodeList(paths: List<String>): String =
        TaskBucketPathsCodec.encode(paths.filter { it.isNotBlank() })

    fun encodeSet(paths: Set<String>): String =
        TaskBucketPathsCodec.encode(paths.filter { it.isNotBlank() })

    fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val trimmed = raw.trim()
        return if (trimmed.startsWith("[")) {
            TaskBucketPathsCodec.decode(trimmed).filter { it.isNotBlank() }
        } else {
            raw.split(",").filter { it.isNotBlank() }
        }
    }

    fun decodeSet(raw: String?): Set<String> = decodeList(raw).toSet()
}
