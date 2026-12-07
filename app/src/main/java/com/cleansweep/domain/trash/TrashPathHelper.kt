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

package com.cleansweep.domain.trash

import com.cleansweep.data.db.entity.TrashItemEntity

/**
 * Pure naming / expiry rules of the in-app recycle bin.
 *
 * Everything here is deliberately free of Android and of the file system: the repository feeds
 * in plain values and lambdas, so the tricky parts — collision suffixes, the 30 day window,
 * orphan detection — are covered by fast JVM unit tests instead of an emulator run.
 */
object TrashPathHelper {

    /** Name of the hidden directory that backs the in-app recycle bin. */
    const val TRASH_DIR_NAME = ".PhotoSweepTrash"

    /** Marker file that keeps every gallery out of [TRASH_DIR_NAME]. */
    const val NOMEDIA_FILE_NAME = ".nomedia"

    /** Length of the UUID fragment baked into trash file names, for readability. */
    const val UUID_PREFIX_LENGTH = 8

    // ------------------------------------------------------------ trash names

    /**
     * Builds the unique name a file gets inside the recycle bin.
     *
     * The timestamp keeps entries in rough chronological order on disk, the short UUID fragment
     * guarantees two photos deleted in the same millisecond never collide, and the original
     * display name stays visible for the user and for the restore path.
     */
    fun trashFileName(
        timestamp: Long,
        uuidPrefix: String,
        displayName: String
    ): String {
        val safeName = displayName.ifBlank { "media" }
        val safeUuid = uuidPrefix.take(UUID_PREFIX_LENGTH).ifBlank { "00000000" }
        return "${timestamp}_${safeUuid}_$safeName"
    }

    /** Absolute path of a trashed file inside [trashDirPath]. */
    fun trashFilePath(trashDirPath: String, trashFileName: String): String {
        val normalizedDir = trashDirPath.trimEnd('/', '\\')
        return "$normalizedDir/$trashFileName"
    }

    // ----------------------------------------------------------- restore names

    /** Splits `IMG_001.jpg` into `IMG_001` and `.jpg`; hidden files keep their dot prefix. */
    fun splitNameAndExtension(displayName: String): Pair<String, String> {
        if (displayName.isBlank()) return "media" to ""
        val dot = displayName.lastIndexOf('.')
        // A leading dot (".nomedia") is part of the name, not an extension.
        if (dot <= 0 || dot == displayName.length - 1) return displayName to ""
        return displayName.substring(0, dot) to displayName.substring(dot)
    }

    /**
     * Picks a name that does not collide with what already sits in the restore directory.
     *
     * `IMG_001.jpg` becomes `IMG_001 (1).jpg`, then `IMG_001 (2).jpg`, and so on. [takenNames]
     * is the set of file names already present in the destination directory, compared
     * case-insensitively because Android storage is.
     */
    fun resolveRestoreName(displayName: String, takenNames: Set<String>): String {
        val (base, extension) = splitNameAndExtension(displayName)
        if (displayName.isBlank() || !containsIgnoreCase(takenNames, displayName)) {
            return displayName.ifBlank { "restored_media" }
        }
        var counter = 1
        while (counter <= MAX_RESTORE_ATTEMPTS) {
            val candidate = "$base ($counter)$extension"
            if (!containsIgnoreCase(takenNames, candidate)) return candidate
            counter++
        }
        // Extremely unlikely; a timestamp suffix still guarantees uniqueness.
        return "$base (${System.currentTimeMillis()})$extension"
    }

    private const val MAX_RESTORE_ATTEMPTS = 999

    private fun containsIgnoreCase(names: Set<String>, candidate: String): Boolean =
        names.any { it.equals(candidate, ignoreCase = true) }

    // --------------------------------------------------------------- expiry

    /** Default retention window: 30 days of restorable photos. */
    const val RETENTION_MILLIS: Long = TrashItemEntity.TRASH_RETENTION_MILLIS

    /** Expiry stamp for an item that entered the bin at [deletedAt]. */
    fun expiryFor(deletedAt: Long): Long = deletedAt + RETENTION_MILLIS

    /** True once the item is past its retention window and may be dropped without asking. */
    fun isExpired(expiresAt: Long, now: Long): Boolean = expiresAt <= now

    /** Whole days the user still has to restore the item; never negative. */
    fun remainingDays(expiresAt: Long, now: Long): Int {
        val remaining = expiresAt - now
        if (remaining <= 0L) return 0
        return ((remaining + DAY_MILLIS - 1) / DAY_MILLIS).toInt()
    }

    private const val DAY_MILLIS: Long = 24L * 60L * 60L * 1000L

    // ------------------------------------------------------- batch filtering

    /** Items whose retention window has closed. */
    fun filterExpired(items: List<TrashItemEntity>, now: Long): List<TrashItemEntity> =
        items.filter { isExpired(it.expiresAt, now) }

    /**
     * Items whose file disappeared behind the app's back (the user deleted the hidden folder,
     * a cleaner app wiped it, storage was re-mounted). Their rows are pure garbage.
     */
    fun filterOrphans(
        items: List<TrashItemEntity>,
        fileExists: (String) -> Boolean
    ): List<TrashItemEntity> = items.filterNot { fileExists(it.trashPath) }

    // ------------------------------------------------------------- formatting

    /** `1.4 MB` style label used by the bin header. */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(java.util.Locale.US, "%.2f GB", gb)
    }

    /** The album a trashed file came from, i.e. the name of its original parent directory. */
    fun originalAlbumName(originalPath: String): String {
        val parent = originalPath.substringBeforeLast('/', "")
        if (parent.isEmpty()) return ""
        return parent.substringAfterLast('/')
    }
}
