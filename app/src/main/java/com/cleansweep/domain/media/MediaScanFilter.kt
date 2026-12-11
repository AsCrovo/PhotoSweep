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
 * Decides whether a file on disk is *visible media* that the album scan may pick up.
 *
 * ## The bug these rules exist for
 *
 * Android 11's system recycle bin does not move a trashed file into a hidden directory the way the
 * in-app bin does. MediaProvider renames it **in place**:
 *
 * ```
 * /DCIM/Camera/IMG_0001.jpg  ->  /DCIM/Camera/.trashed-1730000000-IMG_0001.jpg
 * ```
 *
 * The file keeps its extension, so an extension-only media check accepts it, and the folder listing
 * hands it straight back to the swiper as a brand-new photo in the very album the user just deleted
 * it from. The user sees the deleted photo come back - the exact symptom this change set fixes - only
 * this time it is not even a cloud restore but our own scan.
 *
 * The same pattern shows up with
 *  - `.pending-<id>-<name>` - a row MediaProvider is still inserting,
 *  - Apple's `._<name>` double files, which carry an image extension but no image,
 *  - `-<name>` scratch files some Chinese ROMs leave next to a deleted photo,
 *  - `.nomedia`-style dot files in general.
 *
 * Everything here is pure string handling, so the rules are covered by fast JVM unit tests instead of
 * needing a device that happens to have a system recycle bin.
 */
object MediaScanFilter {

    /** `MediaProvider`'s in-place system-trash prefix, e.g. `.trashed-1730000000-IMG_0001.jpg`. */
    const val SYSTEM_TRASH_PREFIX = ".trashed-"

    /**
     * Prefixes a provider writes for a row that is not (yet) a real photo in the album.
     *
     * `.pending-` is what `MediaStore` uses for an insert that has not been published, and every one
     * of these is a file the user must never see in the queue.
     */
    private val PROVIDER_PREFIXES = listOf(
        SYSTEM_TRASH_PREFIX,
        ".pending-",
        ".is_pending",
        ".trashed"
    )

    /** Scratch / helper prefixes that are never user photos, whatever the ROM calls them. */
    private val SCRATCH_PREFIXES = listOf(
        "._",   // AppleDouble resource fork: an image extension on a metadata blob
        "-" ,   // vendor thumbnail / scratch file (`-app_img.jpg`)
        "~"     // editor backup (`IMG_1.jpg~`)
    )

    /**
     * True for a file MediaProvider renamed because it sits in the system recycle bin.
     *
     * Case-insensitive on purpose: the prefix is lowercase on AOSP, but a vendor fork that writes
     * `.Trashed-` must not be able to resurrect a photo either.
     */
    fun isSystemTrashedName(fileName: String): Boolean =
        fileName.trim().lowercase(Locale.ROOT).startsWith(SYSTEM_TRASH_PREFIX)

    /**
     * True when [fileName] must never be treated as media.
     *
     * Covers the system-trash and pending prefixes above, every hidden dot file (`.nomedia`,
     * `.thumbnails`, …), and the scratch prefixes. A blank name is ignored as well, because it
     * cannot describe a file on disk.
     */
    fun isIgnoredFileName(fileName: String): Boolean {
        val name = fileName.trim()
        if (name.isEmpty()) return true
        val lower = name.lowercase(Locale.ROOT)
        if (PROVIDER_PREFIXES.any { lower.startsWith(it) }) return true
        if (SCRATCH_PREFIXES.any { name.startsWith(it) }) return true
        // Every remaining dot file is a marker or cache entry, never a photo.
        return name.startsWith(".")
    }

    /**
     * True when a file with [fileName] and lowercase [extension] should be indexed as media.
     *
     * @param imageExtensions the extensions this app treats as images.
     * @param videoExtensions the extensions this app treats as videos.
     */
    fun isMediaFileName(
        fileName: String,
        extension: String,
        imageExtensions: Set<String>,
        videoExtensions: Set<String>
    ): Boolean {
        if (isIgnoredFileName(fileName)) return false
        val ext = extension.trim().lowercase(Locale.ROOT)
        if (ext.isEmpty()) return false
        return ext in imageExtensions || ext in videoExtensions
    }

    /**
     * The marker `MediaProvider` writes when a file moves into the system recycle bin.
     *
     * Kept for the inverse direction: a recorded trash name can be turned back into the original
     * name, which is what a "did this row merely get trashed?" check needs.
     */
    fun originalNameFromSystemTrash(fileName: String): String? {
        val name = fileName.trim()
        if (!isSystemTrashedName(name)) return null
        val remainder = name.substring(SYSTEM_TRASH_PREFIX.length)
        // `.trashed-<timestamp>-<original>`: the timestamp is the first dash-delimited field.
        val dash = remainder.indexOf('-')
        if (dash < 0 || dash == remainder.length - 1) return null
        val original = remainder.substring(dash + 1)
        return original.takeIf { it.isNotBlank() }
    }
}
