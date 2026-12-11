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
 *  - `.nomedia`-style dot files in general.
 *
 * ## What is deliberately **not** filtered (and why)
 *
 * Only *system-level* markers are rejected, i.e. names that begin with a **dot**. That is the same
 * rule `HiddenFileFilter` already applies to the rest of the app, and it is the only prefix family
 * that means "this is not a user photo" on every device.
 *
 * An earlier version of this filter also rejected `-*` and `~*` on the theory that they were vendor
 * scratch files. That was wrong and hid real photos: in a Chinese Android environment a leading dash
 * is an extremely common *legitimate* file name - negative-hash names from QQ, WeChat and the various
 * image-board downloaders look like `-123456789.jpg` or `-7b3a2e1f.png`, and `~01.png` is a normal
 * numbered export. Every one of those is a photo the user expects to see, and dropping it from the
 * album silently loses their pictures. A prefix guess is not worth that risk, so those prefixes are
 * gone: **a file is media unless a system-level dot marker says otherwise.**
 *
 * The one genuinely scratch-shaped case, a trailing tilde (`IMG_1.jpg~`), is still rejected - not by
 * its leading character, but because the resulting extension (`jpg~`) is not a media extension at
 * all, which `isMediaFileName` already handles.
 *
 * Everything here is pure string handling, so the rules are covered by fast JVM unit tests instead of
 * needing a device that happens to have a system recycle bin.
 */
object MediaScanFilter {

    /** `MediaProvider`'s in-place system-trash prefix, e.g. `.trashed-1730000000-IMG_0001.jpg`. */
    const val SYSTEM_TRASH_PREFIX = ".trashed-"

    /** `MediaProvider`'s not-yet-published row prefix, e.g. `.pending-1234-IMG_0001.jpg`. */
    const val PENDING_PREFIX = ".pending-"

    /** AppleDouble resource-fork prefix, e.g. `._IMG_0001.jpg` (metadata blob, not a photo). */
    const val APPLEDOUBLE_PREFIX = "._"

    /**
     * Every prefix this filter rejects.
     *
     * All three are **system-level** markers and all three begin with a dot, which is exactly why the
     * generic dot rule below catches them anyway: the list exists to document *why* those specific
     * shapes are never photos, and to keep `isSystemTrashedName` readable.
     *
     * Nothing user-nameable belongs here. See the class KDoc: `-123456789.jpg` and `~01.png` are real
     * photos in the markets this app ships to.
     */
    private val IGNORED_PREFIXES = listOf(
        SYSTEM_TRASH_PREFIX,
        PENDING_PREFIX,
        APPLEDOUBLE_PREFIX,
        ".is_pending",
        ".trashed"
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
     * Rejects only system-level markers: the known provider prefixes above and, as the catch-all,
     * **any** name starting with a dot (`.nomedia`, `.thumbnails`, `.thumbdata`, …). A blank name is
     * ignored as well, because it cannot describe a file on disk.
     *
     * A leading `-` or `~` is **not** a reason to hide a file - those are ordinary photo names.
     */
    fun isIgnoredFileName(fileName: String): Boolean {
        val name = fileName.trim()
        if (name.isEmpty()) return true
        val lower = name.lowercase(Locale.ROOT)
        if (IGNORED_PREFIXES.any { lower.startsWith(it) }) return true
        // The same policy the rest of the app uses for hidden entries: a leading dot marks a marker
        // or cache file, never a user photo.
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
