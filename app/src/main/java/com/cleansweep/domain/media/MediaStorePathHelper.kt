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

import java.util.Locale

/**
 * Pure path arithmetic for a MediaStore *atomic move* (plan A).
 *
 * The bug this exists for: a cloud-synced album (Xiaomi / HyperOS Gallery, Google Photos, …) watches
 * the album through MediaStore. If a photo is moved with a plain `File.renameTo`, the provider sees
 * one row vanish and a brand-new row appear, decides that a *new* photo arrived, and pulls the
 * original down from the cloud again. The user ends up with a copy in the source album **and** the
 * target album.
 *
 * The fix is to move the row itself instead of the file: `ContentResolver.update(uri,
 * RELATIVE_PATH = …, DISPLAY_NAME = …)`. The row keeps its `_ID`, its `DATE_TAKEN` and its identity,
 * so the sync engine sees "the same photo, same id, new folder" and has nothing to restore.
 *
 * MediaProvider only accepts such an update for
 *  - media that lives on the **primary** external volume, and
 *  - target directories below one of the type's **allowed top-level directories**
 *    (photos: `DCIM/`, `Pictures/`; videos: `DCIM/`, `Movies/`, `Pictures/`).
 *
 * Everything here is string handling only - no `Environment`, no `Context` - so the tricky
 * normalisation is covered by fast JVM unit tests. A target that fails any of these checks is not an
 * error: it is routed to the hardened file-level move instead (see [MediaStoreMovePlanner]).
 */
object MediaStorePathHelper {

    /** Top-level directories MediaProvider accepts for a photo. */
    val IMAGE_ALLOWED_TOP_LEVEL_DIRECTORIES: Set<String> = setOf("DCIM", "Pictures")

    /** Top-level directories MediaProvider accepts for a video. */
    val VIDEO_ALLOWED_TOP_LEVEL_DIRECTORIES: Set<String> = setOf("DCIM", "Movies", "Pictures")

    /**
     * Last path segment of a `MediaStore.MediaColumns.RELATIVE_PATH` value.
     *
     * Always lowercase-compared so a folder the user typed as `pictures` still counts.
     */
    fun topLevelDirectory(relativePath: String?): String? =
        relativePath
            ?.split('/')
            ?.firstOrNull { it.isNotEmpty() }
            ?.lowercase(Locale.ROOT)

    /**
     * Normalises an already-relative path into the exact shape MediaStore expects:
     * no leading `/`, no `..`, and exactly one trailing `/` (`Pictures/Anime/`).
     *
     * Returns `null` for anything that cannot be expressed as a relative path: blank input, the
     * storage root itself, or a fragment that tries to escape upwards.
     */
    fun normalizeRelativePath(rawPath: String?): String? {
        val trimmed = rawPath?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val segments = trimmed.split('/', '\\').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty()) return null
        if (segments.any { it == ".." }) return null
        if (segments.any { segment -> SEGMENT_FORBIDDEN_CHARS.any { it in segment } }) return null
        return segments.joinToString("/") + "/"
    }

    /**
     * Converts an absolute target folder into the `RELATIVE_PATH` value for MediaStore.
     *
     * [storageRoots] is the set of absolute paths that count as the root of the primary external
     * volume; PhotoSweep passes both `Environment.getExternalStorageDirectory().absolutePath` and the
     * `/sdcard` alias. The longest matching root wins, so a device where the real root is
     * `/storage/emulated/0` is never mis-parsed because `/sdcard` also happens to be a prefix.
     *
     * A target outside every root is a different volume (SD card, USB OTG): `null`, i.e. not
     * eligible for an atomic move.
     */
    fun toRelativePath(absoluteTargetFolder: String?, storageRoots: List<String>): String? {
        val target = absoluteTargetFolder?.trim().orEmpty()
        if (target.isEmpty() || !target.startsWith('/')) return null

        val matchingRoot = storageRoots
            .asSequence()
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() && it != "/" }
            .distinct()
            .sortedByDescending { it.length }
            .firstOrNull { root -> target == root || target.startsWith("$root/") }
            ?: return null

        val remainder = target.removePrefix(matchingRoot)
        return normalizeRelativePath(remainder)
    }

    /**
     * Whether [relativePath] is a target MediaProvider will accept for this media type.
     *
     * Rejects the volume root (MediaStore insists on a top-level directory), unknown top-level
     * directories, and the private `.PhotoSweepTrash` folder.
     */
    fun isAllowedRelativePath(relativePath: String?, isVideo: Boolean): Boolean {
        val normalized = normalizeRelativePath(relativePath) ?: return false
        val topLevel = topLevelDirectory(normalized) ?: return false
        if (topLevel == TRASH_DIRECTORY.lowercase(Locale.ROOT)) return false
        val allowed = if (isVideo) {
            VIDEO_ALLOWED_TOP_LEVEL_DIRECTORIES
        } else {
            IMAGE_ALLOWED_TOP_LEVEL_DIRECTORIES
        }
        return allowed.any { it.equals(topLevel, ignoreCase = true) }
    }

    /**
     * True when both paths live on the primary external volume.
     *
     * [storageRoots] is the list of **aliases of that one volume** - the canonical
     * `Environment.getExternalStorageDirectory().absolutePath` plus `/sdcard` - which is exactly what
     * `MediaMoveRepository.storageRoots()` builds. Two spellings of the same volume must compare equal,
     * otherwise every move whose target came back as `/sdcard/Pictures/...` would be mis-classified as
     * cross-volume and lose its MediaStore row (and with it, a cloud album would restore a duplicate).
     *
     * A secondary volume (SD card, USB OTG) is under none of those roots and therefore never matches.
     */
    fun isSameVolume(sourcePath: String?, targetPath: String?, storageRoots: List<String>): Boolean =
        rootFor(sourcePath, storageRoots) != null && rootFor(targetPath, storageRoots) != null

    /**
     * Rewrites [path] so any primary-volume alias (such as `/sdcard`) is normalized to [canonicalRoot]
     * (such as `/storage/emulated/0`). Paths outside [storageRoots] are trimmed and returned as-is.
     */
    fun canonicalizePath(
        path: String?,
        storageRoots: List<String>,
        canonicalRoot: String? = storageRoots.firstOrNull()
    ): String {
        val trimmed = path?.trim().orEmpty().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val targetRoot = canonicalRoot?.trim()?.trimEnd('/').orEmpty()
        if (targetRoot.isEmpty()) return trimmed
        val matchedRoot = rootFor(trimmed, storageRoots) ?: return trimmed
        if (matchedRoot == targetRoot) return trimmed
        return if (trimmed == matchedRoot) {
            targetRoot
        } else {
            targetRoot + trimmed.removePrefix(matchedRoot)
        }
    }

    /**
     * True when [folderA] and [folderB] refer to the same directory even if spelled with different
     * primary-volume aliases (`/sdcard/DCIM/Camera` vs `/storage/emulated/0/DCIM/Camera`).
     */
    fun areSameFolder(
        folderA: String?,
        folderB: String?,
        storageRoots: List<String>
    ): Boolean {
        val a = folderA?.trim().orEmpty().trimEnd('/')
        val b = folderB?.trim().orEmpty().trimEnd('/')
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val rootA = rootFor(a, storageRoots)
        val rootB = rootFor(b, storageRoots)
        if (rootA != null && rootB != null) {
            val relA = a.removePrefix(rootA).trimEnd('/')
            val relB = b.removePrefix(rootB).trimEnd('/')
            return relA == relB
        }
        return false
    }

    /** The storage root [path] lives under, or `null` when it is on an unsupported volume. */
    fun rootFor(path: String?, storageRoots: List<String>): String? {
        val value = path?.trim().orEmpty()
        if (value.isEmpty()) return null
        return storageRoots
            .asSequence()
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() && it != "/" }
            .distinct()
            .sortedByDescending { it.length }
            .firstOrNull { root -> value == root || value.startsWith("$root/") }
    }

    /**
     * A file name MediaStore and the file system both accept, or `null` when nothing usable is left.
     *
     * `DISPLAY_NAME` is a *single* path segment: a value containing a separator would silently be
     * turned into a sub-directory by the provider, so those are rejected outright.
     */
    fun sanitizeDisplayName(displayName: String?): String? {
        val value = displayName?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value == "." || value == "..") return null
        if ('/' in value || '\\' in value) return null
        if (value.any { it in SEGMENT_FORBIDDEN_CHARS }) return null
        return value
    }

    /** Character set that would break either a path segment or a SQL/shell round-trip. */
    private val SEGMENT_FORBIDDEN_CHARS = charArrayOf('\u0000', '\n', '\r')

    /** Internal name of the in-app recycle bin; never a legal MediaStore target. */
    private const val TRASH_DIRECTORY = ".PhotoSweepTrash"
}
