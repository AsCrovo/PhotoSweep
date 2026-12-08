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

/**
 * Pure checks that decide whether a file really landed in the in-app recycle bin.
 *
 * ## Why this exists: the Android 11+ FUSE trap
 *
 * On Android 11 and later, `/sdcard` is served through a FUSE layer that MediaProvider owns. On
 * many vendor ROMs (HyperOS / MIUI, ColorOS, One UI) a plain `renameTo` into
 * `.PhotoSweepTrash/` is *not* a silent file-system operation: MediaProvider notices the move and
 * rewrites the `_DATA` column of the **existing** MediaStore row to the new path, keeping the same
 * `_ID`. The row therefore still points at our trashed file.
 *
 * A cleanup step that then ran `resolver.delete(uri, "_ID = ?", id)` — as PhotoSweep used to do —
 * deleted that row *and its file*, i.e. it deleted the photo we had just moved into the bin. The
 * bin then looked empty, while the orphan purge correctly removed the now file-less rows.
 *
 * The fix is twofold and this file guards the second half:
 *  1. MediaStore cleanup after an app-trash move may only ever re-scan the **old** path
 *     ([mediaStoreCleanupPaths]); it must never delete by `_ID`.
 *  2. A row is only written after the destination was verified to exist on disk
 *     ([check] / [isRecordable]).
 */
object AppTrashMoveVerification {

    /** Outcome of inspecting the destination file right after the move. */
    enum class MoveCheck {
        /** The destination exists, is a regular file and holds the expected payload. */
        VERIFIED,

        /** Nothing at the destination path: the move silently failed. */
        MISSING,

        /** Something sits there but it is a directory or a broken link. */
        NOT_A_FILE,

        /** The bytes did not survive the move (interrupted copy, full volume, …). */
        SIZE_MISMATCH
    }

    /**
     * Verifies a completed move.
     *
     * An empty source (`expectedSize == 0`) is legitimate - a freshly created placeholder photo, a
     * zero-byte note next to the album - and only requires the destination to exist as a regular
     * file. Any non-empty source must match its length exactly, because a truncated copy in the bin
     * would "restore" into a corrupt photo.
     */
    fun check(
        expectedSize: Long,
        destinationExists: Boolean,
        destinationIsFile: Boolean,
        destinationLength: Long
    ): MoveCheck {
        if (!destinationExists) return MoveCheck.MISSING
        if (!destinationIsFile) return MoveCheck.NOT_A_FILE
        if (expectedSize <= 0L) return MoveCheck.VERIFIED
        return if (destinationLength == expectedSize) MoveCheck.VERIFIED else MoveCheck.SIZE_MISMATCH
    }

    /**
     * Whether a [MoveCheck] is good enough to persist a trash row.
     *
     * Only a verified destination may be recorded: a row pointing at a file that is not there is
     * what the orphan purge deletes again a moment later, which is exactly the "empty bin"
     * symptom this policy exists to prevent.
     */
    fun isRecordable(check: MoveCheck): Boolean = check == MoveCheck.VERIFIED

    /**
     * The paths handed to MediaScanner after an app-trash move.
     *
     * Deliberately *only* the original paths: re-scanning a path that no longer exists makes
     * MediaProvider drop the stale row, which is all we want. Never `_ID` deletes - see the class
     * documentation for the FUSE interaction that turns such a delete into data loss.
     */
    fun mediaStoreCleanupPaths(originalPaths: List<String>): List<String> =
        originalPaths
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            // A path that already points into the bin must never be scanned: that would ask
            // MediaProvider to index the hidden directory and expose what the user just deleted.
            .filter { path ->
                val segments = path.split('/')
                TrashPathHelper.TRASH_DIR_NAME !in segments
            }
            .distinct()
            .toList()
}
