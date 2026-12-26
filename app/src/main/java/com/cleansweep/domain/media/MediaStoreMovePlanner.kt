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
 * Decides, per requested move, whether it can be executed as a MediaStore *atomic move* (plan A) or
 * has to fall back to the hardened file-level move (plan C-1's `DIRECT_FILE`, or a degraded item).
 *
 * The decision is pure: the caller supplies the facts it already knows from the file system and from
 * MediaStore, and gets back a plan that says exactly which items become one
 * `ContentResolver.update(RELATIVE_PATH = …, DISPLAY_NAME = …)` and which items still need
 * `File.renameTo` / copy-and-verify.
 *
 * Degrading is never an error. An unindexed file, a target on the SD card, or an album under a
 * non-standard top-level directory must still be moved - the user asked for it - it just cannot
 * keep the row intact, so it takes the file path and the UI is told why.
 */
object MediaStoreMovePlanner {

    /** Why a move cannot use the MediaStore path. */
    enum class DegradeReason {
        /** There is no row to update: the file is not indexed by MediaStore. */
        NOT_INDEXED,

        /** The target folder is outside the primary external volume (SD card, USB OTG). */
        CROSS_VOLUME,

        /** The target is not under a top-level directory MediaProvider accepts. */
        NOT_ALLOWED_DIRECTORY,

        /** The source path or target folder is unusable (blank, malformed). */
        INVALID_PATH,

        /** The running Android version cannot do it (below the platform's scoped-storage era). */
        UNSUPPORTED_PLATFORM,

        /** The user chose the silent file-level move (`DIRECT_FILE`), so no row is touched by design. */
        DIRECT_FILE_MODE,

        /** MediaProvider rejected the update at runtime (0 rows, unsupported column, security). */
        REJECTED_BY_PROVIDER
    }

    /** One requested move, with every fact the decision needs. */
    data class MoveRequest(
        /** Absolute path of the file right now; the caller's identity for the item. */
        val sourcePath: String,
        /** Absolute target *folder*. */
        val targetFolderPath: String,
        /** `MediaStore.MediaColumns.DISPLAY_NAME` of the item as it is today. */
        val displayName: String,
        val isVideo: Boolean,
        /** Row id when the item is indexed, `null` when it is not. */
        val mediaStoreRowId: Long? = null
    ) {
        /** The folder the item currently sits in, without a trailing separator. */
        val sourceFolderPath: String
            get() = sourcePath.substringBeforeLast('/', "").trimEnd('/')

        /** Target folder without a trailing separator, for comparisons and path building. */
        val normalizedTargetFolder: String
            get() = targetFolderPath.trim().trimEnd('/')
    }

    /** A move that will be executed as a MediaStore row update. */
    data class AtomicMove(
        val request: MoveRequest,
        /** `RELATIVE_PATH` value, always normalised with a trailing `/`. */
        val relativePath: String,
        /** Collision-free `DISPLAY_NAME` to write. */
        val displayName: String,
        /** Absolute path the file is expected to occupy afterwards. */
        val expectedPath: String
    )

    /** A move that has to touch the disk directly. */
    data class DegradedMove(
        val request: MoveRequest,
        val reason: DegradeReason
    )

    /** The result of planning one batch. */
    data class Plan(
        val atomicMoves: List<AtomicMove> = emptyList(),
        val degradedMoves: List<DegradedMove> = emptyList(),
        /** Paths that make no sense at all (source == target folder); silently dropped. */
        val noOps: List<MoveRequest> = emptyList()
    ) {
        /** True when at least one item cannot be handled atomically. */
        val hasDegradedMoves: Boolean get() = degradedMoves.isNotEmpty()

        /** True when the whole batch keeps its MediaStore rows intact. */
        val isFullyAtomic: Boolean get() = degradedMoves.isEmpty() && atomicMoves.isNotEmpty()

        /** True when nothing is left to do. */
        val isEmpty: Boolean get() = atomicMoves.isEmpty() && degradedMoves.isEmpty() && noOps.isEmpty()
    }

    /**
     * Plans [requests] as atomic moves where possible.
     *
     * @param storageRoots the absolute roots of the primary external volume (the real path and the
     *   `/sdcard` alias); see [MediaStorePathHelper.toRelativePath].
     * @param platformSupportsAtomicMove `false` on API levels without `MediaStore.createWriteRequest`
     *   and without a working `RELATIVE_PATH` update; every request degrades in that case.
     * @param atomicRequested `false` when the user picked the silent `DIRECT_FILE` mode, which reports
     *   [DegradeReason.DIRECT_FILE_MODE] instead of a platform problem. The item is still moved, just
     *   by the hardened file path.
     * @param takenNamesIn returns the file names already present in a target folder, so a
     *   `DISPLAY_NAME` that would collide can be bumped to `name (1).ext` before the update. Returning
     *   `null` means "I cannot tell", which degrades the item rather than risking an overwrite.
     */
    fun plan(
        requests: List<MoveRequest>,
        storageRoots: List<String>,
        platformSupportsAtomicMove: Boolean,
        takenNamesIn: (String) -> Set<String>?,
        atomicRequested: Boolean = true
    ): Plan {
        if (requests.isEmpty()) return Plan()

        val atomic = mutableListOf<AtomicMove>()
        val degraded = mutableListOf<DegradedMove>()
        val noOps = mutableListOf<MoveRequest>()
        // Names already claimed in this same batch, per target folder: two photos called the same
        // thing must not both claim one destination inside a single atomic batch.
        val reservedNames = mutableMapOf<String, MutableSet<String>>()

        requests.forEach { request ->
            val source = request.sourcePath.trim()
            val target = request.normalizedTargetFolder

            if (source.isEmpty() || target.isEmpty() || !source.startsWith('/') || !target.startsWith('/')) {
                degraded += DegradedMove(request, DegradeReason.INVALID_PATH)
                return@forEach
            }
            if (MediaStorePathHelper.areSameFolder(target, request.sourceFolderPath, storageRoots)) {
                // Moving a photo into the album it already lives in changes nothing (including when
                // one spelling uses /sdcard and the other uses /storage/emulated/0).
                noOps += request
                return@forEach
            }
            if (MediaStorePathHelper.rootFor(source, storageRoots) == null ||
                !MediaStorePathHelper.isSameVolume(source, target, storageRoots)
            ) {
                degraded += DegradedMove(request, DegradeReason.CROSS_VOLUME)
                return@forEach
            }
            if (!atomicRequested) {
                // The user asked for the silent move on purpose; this is not a platform limitation.
                degraded += DegradedMove(request, DegradeReason.DIRECT_FILE_MODE)
                return@forEach
            }
            if (!platformSupportsAtomicMove) {
                degraded += DegradedMove(request, DegradeReason.UNSUPPORTED_PLATFORM)
                return@forEach
            }
            if (request.mediaStoreRowId == null) {
                degraded += DegradedMove(request, DegradeReason.NOT_INDEXED)
                return@forEach
            }

            val relativePath = MediaStorePathHelper.toRelativePath(target, storageRoots)
            if (relativePath == null) {
                degraded += DegradedMove(request, DegradeReason.INVALID_PATH)
                return@forEach
            }
            if (!MediaStorePathHelper.isAllowedRelativePath(relativePath, request.isVideo)) {
                degraded += DegradedMove(request, DegradeReason.NOT_ALLOWED_DIRECTORY)
                return@forEach
            }

            val baseName = MediaStorePathHelper.sanitizeDisplayName(request.displayName)
            val onDisk = takenNamesIn(target)
            if (baseName == null || onDisk == null) {
                degraded += DegradedMove(request, DegradeReason.INVALID_PATH)
                return@forEach
            }
            val claimed = reservedNames.getOrPut(target) { onDisk.toMutableSet() }
            val uniqueName = UniqueFileNamePolicy.resolveUniqueName(
                displayName = baseName,
                takenNames = claimed,
                blankFallback = baseName,
                // Saturated destination: the timestamp suffix is a last-resort name, so the move can
                // still happen without ever overwriting what is already there.
                exhaustedFallback = withTimestampSuffix(baseName, System.currentTimeMillis())
            )
            claimed += uniqueName

            atomic += AtomicMove(
                request = request,
                relativePath = relativePath,
                displayName = uniqueName,
                expectedPath = "$target/$uniqueName"
            )
        }

        return Plan(atomicMoves = atomic, degradedMoves = degraded, noOps = noOps)
    }

    /** `IMG_001.jpg` -> `IMG_001 (1730000000000).jpg`, used when every short suffix is taken. */
    fun withTimestampSuffix(displayName: String, timestamp: Long): String {
        val (base, extension) = UniqueFileNamePolicy.splitNameAndExtension(displayName)
        return "$base ($timestamp)$extension"
    }

    /**
     * One-line summary of why a batch degraded, for the log and for the toast shown when a batch was
     * only partly atomic.
     */
    fun describeDegradeReasons(moves: List<DegradedMove>): String {
        if (moves.isEmpty()) return ""
        return moves
            .groupingBy { it.reason }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .joinToString(", ") { (reason, count) -> "${reason.name.lowercase(Locale.ROOT)}=$count" }
    }
}
