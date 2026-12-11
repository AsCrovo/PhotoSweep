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

package com.cleansweep.domain.mover

import com.cleansweep.data.repository.DeleteMode

/**
 * Plans how one delete batch reaches the platform.
 *
 * The delete half of the swiper had two gaps that this policy closes, both of them visible to the
 * user as "the photo comes back":
 *
 *  1. `PERMANENT` deleted through `ContentResolver.delete(url, "_ID IN (…)" )` / `File.delete()`.
 *     On Android 11+ the resolver call is refused for media the app did not create
 *     (`SecurityException` → silent `File.delete` fallback), and either way the album sees a file
 *     vanish with no system-level deletion behind it, which a cloud-synced album (Xiaomi / HyperOS,
 *     Google Photos) treats as "local data was lost" and repairs by downloading the original again.
 *  2. `SYSTEM_TRASH` handed *every* item to `createTrashRequest`, including files MediaProvider has
 *     no row for. Both request builders reject a mixed or unknown batch outright ("All requested
 *     items must be Media items"), so one unindexed file could take the whole batch down.
 *
 * The fix is the same shape the move path already uses (plan A): resolve the batch to concrete
 * MediaStore URIs, split the batch into "the platform can delete this" and "only the file system can",
 * and raise **one** confirmation dialog for the indexed half.
 *
 * Everything here is pure: paths and booleans in, a plan out. The URI resolution itself lives in
 * `MediaStoreRowResolver`, so the rules below can be tested on a plain JVM.
 */
object DeleteRequestPolicy {

    /** Which platform request builder (if any) carries this batch. */
    enum class RequestKind {
        /** Nothing to ask for: the batch has no indexed item, or the platform has no API. */
        NONE,

        /** `MediaStore.createTrashRequest` - the system recycle bin (recoverable in the gallery). */
        SYSTEM_TRASH,

        /** `MediaStore.createDeleteRequest` - permanent, the platform deletes row *and* file. */
        PERMANENT_DELETE
    }

    /** One queued delete, reduced to the facts the decision needs. */
    data class Candidate(
        /** Absolute path of the file; the caller's identity for the item. */
        val path: String,
        /** True when MediaStore has an image/video row for this path. */
        val isIndexed: Boolean
    ) {
        val normalizedPath: String get() = path.trim()
    }

    /** The split the pipeline executes. */
    data class Plan(
        val kind: RequestKind,
        /** Items the platform request covers; empty when [kind] is [RequestKind.NONE]. */
        val requestPaths: List<String>,
        /**
         * Items no platform request can cover (no MediaStore row, or the API is missing).
         *
         * They are **not** dropped: the caller deletes them at the file level and verifies the
         * result, which is exactly what makes a partly indexed batch behave sensibly instead of
         * failing as a whole.
         */
        val directFilePaths: List<String>
    ) {
        val isEmpty: Boolean get() = requestPaths.isEmpty() && directFilePaths.isEmpty()

        /** True when one platform confirmation dialog has to be shown for this batch. */
        val needsSystemRequest: Boolean get() = kind != RequestKind.NONE && requestPaths.isNotEmpty()

        /** True when part of the batch cannot go through the platform and needs file-level work. */
        val hasDirectFileWork: Boolean get() = directFilePaths.isNotEmpty()

        /** Every path the batch covers, request half first, de-duplicated. */
        val allPaths: List<String> get() = (requestPaths + directFilePaths).distinct()
    }

    /**
     * Builds the plan for [candidates] under [deleteMode].
     *
     * `APP_TRASH` never asks the platform for anything: it is the fast, silent, in-app bin and it
     * stays exactly as it was (it is the API 29 default and an explicit choice on newer releases).
     *
     * @param sdkInt `Build.VERSION.SDK_INT`, injected so the policy is platform-free.
     */
    fun plan(candidates: List<Candidate>, deleteMode: DeleteMode, sdkInt: Int): Plan {
        if (candidates.isEmpty()) return Plan(RequestKind.NONE, emptyList(), emptyList())

        val paths = candidates
            .map { it.normalizedPath }
            .filter { it.isNotEmpty() }
            .distinct()
        if (paths.isEmpty()) return Plan(RequestKind.NONE, emptyList(), emptyList())

        val kind = requestKindFor(deleteMode, sdkInt)
        if (kind == RequestKind.NONE) {
            // No dialog is available (or the mode does not want one): every item takes the file path.
            return Plan(RequestKind.NONE, emptyList(), paths)
        }

        val indexed = candidates
            .filter { it.isIndexed }
            .map { it.normalizedPath }
            .filter { it.isNotEmpty() }
            .distinct()
        val unindexed = paths - indexed.toSet()

        if (indexed.isEmpty()) {
            // Nothing the platform could delete: raising a dialog for an empty URI list would fail,
            // and an unindexed file simply has no row to remove.
            return Plan(RequestKind.NONE, emptyList(), unindexed)
        }

        return Plan(kind = kind, requestPaths = indexed, directFilePaths = unindexed)
    }

    /**
     * Which request builder the mode maps to on this platform.
     *
     * `SYSTEM_TRASH` and `PERMANENT` both need Android 11: `createTrashRequest` and
     * `createDeleteRequest` arrived together in API 30. Below that the pipeline falls back to the
     * mode's own pre-Android-11 behaviour, which the caller decides per mode (app bin, or a verified
     * file-level delete).
     */
    fun requestKindFor(deleteMode: DeleteMode, sdkInt: Int): RequestKind {
        if (sdkInt < DeleteModeCodec.ANDROID_11) return RequestKind.NONE
        return when (deleteMode) {
            DeleteMode.SYSTEM_TRASH -> RequestKind.SYSTEM_TRASH
            DeleteMode.PERMANENT -> RequestKind.PERMANENT_DELETE
            DeleteMode.APP_TRASH -> RequestKind.NONE
        }
    }

    /**
     * The mode the pipeline actually executes on this platform.
     *
     * `SYSTEM_TRASH` degrades to `APP_TRASH` below Android 11 (there is no system bin to hand the
     * batch to), and so does `PERMANENT` only when the caller asks for it - permanent deletion
     * itself works on API 29 through the file system, so it is deliberately **not** rewritten here.
     */
    fun effectiveModeOn(deleteMode: DeleteMode, sdkInt: Int): DeleteMode =
        if (deleteMode == DeleteMode.SYSTEM_TRASH && sdkInt < DeleteModeCodec.ANDROID_11) {
            DeleteMode.APP_TRASH
        } else {
            deleteMode
        }
}
