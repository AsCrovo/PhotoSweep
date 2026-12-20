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

package com.cleansweep.domain.task

/**
 * Pure rules for a project's "target albums" (the destinations offered by the quick bar).
 *
 * Kept free of Room / Android types so every boundary case can be unit tested on the JVM:
 *
 *  - adding an album must never create a duplicate chip (the picker already hides current
 *    targets, and Room's `(taskId, path)` primary key is the second line of defence);
 *  - removing an album is only safe immediately when no queued `PENDING_MOVE` points at it;
 *    otherwise the user has to confirm because the queued moves are cancelled and the photos
 *    return to the to-be-organized queue;
 *  - the quick bar shown while organizing is derived from the project's target albums, the
 *    starred favorites, folders added during the session and the "hidden" set, in that order.
 */
object TaskTargetAlbumPolicy {

    /** Result of validating an album the user wants to add to a project's target list. */
    enum class AddOutcome {
        /** A new target album can be added. */
        ADDED,

        /** The path is blank or blank after trimming. */
        INVALID_PATH,

        /** The project already offers this folder as a target album. */
        DUPLICATE,

        /** An existing folder was requested but is not a directory on disk. */
        NOT_A_DIRECTORY
    }

    /** Result of attempting to remove a target album. */
    enum class RemoveOutcome {
        /** The album was removed (or the path was not a target album in the first place). */
        REMOVED,

        /** Queued moves point at this album; the user has to confirm before removal. */
        CONFIRM_REQUIRED,

        /** The path is blank; nothing to do. */
        INVALID_PATH
    }

    /** Outcome plus the number of queued moves that make confirmation necessary. */
    data class RemoveDecision(
        val outcome: RemoveOutcome,
        val pendingMoveCount: Int = 0
    )

    /** Canonical form of a folder path used for duplicate checks. */
    fun normalizePath(path: String): String = path.trim().trimEnd('/')

    /** Display name used when the folder name is unknown. */
    fun displayName(path: String, name: String? = null): String {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return trimmed
        return normalizePath(path).substringAfterLast('/').ifBlank { normalizePath(path) }
    }

    /**
     * Checks whether [candidatePath] may be added to a project whose current targets are
     * [existingPaths].
     *
     * @param isExistingDirectory `true` when the folder exists and is a directory, `false` when
     *   the user asked to import a folder that is not there, `null` for "unknown" (a brand new
     *   folder created by the add dialog is allowed because the dialog itself creates it).
     */
    fun canAdd(
        existingPaths: Collection<String>,
        candidatePath: String,
        isExistingDirectory: Boolean? = null
    ): AddOutcome {
        val normalized = normalizePath(candidatePath)
        if (normalized.isEmpty()) return AddOutcome.INVALID_PATH
        if (isExistingDirectory == false) return AddOutcome.NOT_A_DIRECTORY
        val existing = existingPaths.asSequence().map(::normalizePath).toSet()
        if (normalized in existing) return AddOutcome.DUPLICATE
        return AddOutcome.ADDED
    }

    /** Decides whether removing [targetPath] needs an explicit confirmation dialog. */
    fun removalDecision(pendingMoveCount: Int, targetPath: String): RemoveDecision {
        if (normalizePath(targetPath).isEmpty()) {
            return RemoveDecision(RemoveOutcome.INVALID_PATH)
        }
        val count = pendingMoveCount.coerceAtLeast(0)
        return if (count > 0) {
            RemoveDecision(RemoveOutcome.CONFIRM_REQUIRED, count)
        } else {
            RemoveDecision(RemoveOutcome.REMOVED)
        }
    }

    /**
     * Item paths of queued moves that must be dropped when [removedTargetPath] is removed.
     *
     * The in-memory queue is the source of truth for paths that have not reached the database yet;
     * rows that were already persisted as `PENDING_MOVE` are removed by the repository transaction.
     */
    fun inMemoryMovePathsToDrop(
        pendingMoves: List<Pair<String, String>>,
        removedTargetPath: String
    ): List<String> {
        val target = normalizePath(removedTargetPath)
        if (target.isEmpty()) return emptyList()
        return pendingMoves
            .filter { (_, moveTarget) -> normalizePath(moveTarget) == target }
            .map { (itemPath, _) -> itemPath }
            .distinct()
    }

    /**
     * Ordered paths visible in the organizing screen's target-album bar.
     *
     * Task target albums come first in their stored order (so adding/removing keeps the bar
     * predictable), followed by favorites and session-added folders not already present. Hidden
     * folders are always excluded.
     */
    fun quickBarPaths(
        taskTargetPaths: List<String>,
        favoritePaths: Set<String>,
        sessionAddedPaths: Collection<String>,
        hiddenPaths: Set<String>
    ): List<String> {
        val hidden = hiddenPaths.asSequence().map(::normalizePath).toSet()
        val seen = LinkedHashSet<String>()
        val ordered = ArrayList<String>()
        fun append(path: String) {
            val normalized = normalizePath(path)
            if (normalized.isEmpty() || normalized in hidden) return
            if (seen.add(normalized)) ordered.add(normalized)
        }
        taskTargetPaths.forEach(::append)
        favoritePaths.sorted().forEach(::append)
        sessionAddedPaths.forEach(::append)
        return ordered
    }
}
