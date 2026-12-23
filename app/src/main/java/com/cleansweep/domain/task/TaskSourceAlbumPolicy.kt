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

import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.TaskStatus

/**
 * Pure rules for a project's **organize albums** (source albums / to-do scope).
 *
 * These are the folders a task scans and organizes. They are deliberately kept separate from a
 * project's move target albums ([TaskTargetAlbumPolicy]): organizing albums decide *what the task
 * works on*, move target albums are only destinations offered by the quick move bar.
 *
 * Kept free of Room / Android types so every boundary case can be unit tested on the JVM:
 *
 *  - adding must skip albums already in the task and reject blank / non-directory paths;
 *  - removing must never leave a task without an organize album;
 *  - removing an album clears task records that belong to that album only, and asks for
 *    confirmation when unapplied `PENDING_*` swipes live there;
 *  - adding/removing recomputes total / processed / status from the remaining scope, promoting a
 *    completed task back to `ACTIVE` when a new album brings photos that have no decision yet.
 */
object TaskSourceAlbumPolicy {

    /** Result of validating an album the user wants to add to a project's organize scope. */
    enum class AddOutcome {
        /** The album can be appended to the task. */
        ADDED,

        /** The path is blank after trimming. */
        INVALID_PATH,

        /** The project already scans this album. */
        DUPLICATE,

        /** The folder does not exist / is not a directory. */
        NOT_A_DIRECTORY
    }

    /** Result of checking whether an organize album may be removed. */
    enum class RemoveOutcome {
        /** The album can be removed immediately (no pending work). */
        REMOVED,

        /** Unapplied `PENDING_DELETE` / `PENDING_MOVE` rows live under this album; ask first. */
        CONFIRM_REQUIRED,

        /** The task only has this one organize album left; removal is refused. */
        LAST_ALBUM,

        /** The task does not scan this album (any more). */
        NOT_IN_TASK,

        /** The path is blank. */
        INVALID_PATH
    }

    /** Outcome plus the pending photos that make confirmation necessary. */
    data class RemoveDecision(
        val outcome: RemoveOutcome,
        val pendingCount: Int = 0,
        val affectedPaths: Set<String> = emptySet()
    )

    /** The counters and status a task row should carry after its organize albums changed. */
    data class ProgressUpdate(
        val totalCount: Int,
        val processedCount: Int,
        val status: String
    )

    /** Canonical form of a folder path used for comparisons. */
    fun normalizePath(path: String): String = path.trim().trimEnd('/')

    /** Display name used when the folder's real name is unknown. */
    fun displayName(path: String, name: String? = null): String {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return trimmed
        return normalizePath(path).substringAfterLast('/').ifBlank { normalizePath(path) }
    }

    /**
     * Checks whether [candidatePath] can be added to a task whose current organize albums are
     * [existingPaths].
     *
     * @param isExistingDirectory `true` when the folder is a directory on disk, `false` when it is
     *   not, `null` when the caller has no extra knowledge (the path check itself is enough).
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

    /** Returns [existingPaths] with [path] appended unless it is already present. */
    fun mergeAlbum(existingPaths: List<String>, path: String): List<String> {
        val normalized = normalizePath(path)
        if (normalized.isEmpty()) return existingPaths
        val existing = existingPaths.map(::normalizePath).toSet()
        if (normalized in existing) return existingPaths
        return existingPaths + normalized
    }

    /** Returns [existingPaths] without [path] (normalized comparison), keeping the order. */
    fun removeAlbum(existingPaths: List<String>, path: String): List<String> {
        val normalized = normalizePath(path)
        if (normalized.isEmpty()) return existingPaths
        return existingPaths.filterNot { normalizePath(it) == normalized }
    }

    /**
     * True when [mediaPath] is a direct child of [albumPath].
     *
     * The directory boundary is respected: `/Pictures/Trips2/a.jpg` is **not** inside
     * `/Pictures/Trips`, even though the string prefix matches.
     */
    fun isUnderAlbum(mediaPath: String, albumPath: String): Boolean {
        val album = normalizePath(albumPath)
        if (album.isEmpty()) return false
        val path = mediaPath.trim()
        if (path.isEmpty()) return false
        val slash = path.lastIndexOf('/')
        if (slash <= 0) return false
        return normalizePath(path.substring(0, slash)) == album
    }

    /** Every path of [mediaPaths] that belongs to [albumPath]. */
    fun pathsUnderAlbum(mediaPaths: Collection<String>, albumPath: String): Set<String> =
        mediaPaths.asSequence()
            .filter { isUnderAlbum(it, albumPath) }
            .toSet()

    /**
     * Decides whether [targetPath] may be removed from a task that currently scans
     * [currentAlbumPaths].
     *
     * @param pendingMediaPaths paths of photos whose swipe is queued but unapplied
     *   (`PENDING_DELETE` / `PENDING_MOVE`), gathered from Room and the open swiper's memory.
     */
    fun removalDecision(
        currentAlbumPaths: List<String>,
        targetPath: String,
        pendingMediaPaths: Collection<String> = emptyList()
    ): RemoveDecision {
        val target = normalizePath(targetPath)
        if (target.isEmpty()) return RemoveDecision(RemoveOutcome.INVALID_PATH)
        val albums = currentAlbumPaths.map(::normalizePath).filter { it.isNotEmpty() }
        if (target !in albums) return RemoveDecision(RemoveOutcome.NOT_IN_TASK)
        if (albums.size <= 1) return RemoveDecision(RemoveOutcome.LAST_ALBUM)
        val affected = pendingMediaPaths.asSequence()
            .filter { isUnderAlbum(it, target) }
            .toSet()
        return if (affected.isNotEmpty()) {
            RemoveDecision(
                outcome = RemoveOutcome.CONFIRM_REQUIRED,
                pendingCount = affected.size,
                affectedPaths = affected
            )
        } else {
            RemoveDecision(RemoveOutcome.REMOVED)
        }
    }

    /**
     * Recomputes the task's counters and status from the albums that remain in scope.
     *
     * The media snapshot is the authority for both numbers: a state row whose photo was deleted
     * from disk (or moved out of the album) must never inflate "processed" past the real total.
     *
     * @param previousStatus stored status before the change; `ARCHIVED` is a user choice and is
     *   never overwritten.
     * @param albumMediaPaths photo paths currently present in every remaining organize album.
     * @param finalDecidedPaths paths with a final `KEEP` / `DELETE` / `MOVE` row.
     * @param pendingMediaPaths paths with an unapplied `PENDING_*` row or in-memory pending action.
     * @param preserveCompletedOnShrink `true` when an album was **removed** from the scope: a task
     *   that was already completed stays completed, because dropping an album can never introduce
     *   new photos to review. Adding an album passes `false`, so its undecided photos honestly
     *   pull the task back to `ACTIVE`.
     */
    fun computeProgress(
        previousStatus: String,
        albumMediaPaths: Collection<Collection<String>>,
        finalDecidedPaths: Collection<String>,
        pendingMediaPaths: Collection<String> = emptyList(),
        preserveCompletedOnShrink: Boolean = false
    ): ProgressUpdate {
        val allPaths = albumMediaPaths.flatten().distinct()
        val total = allPaths.size
        val decided = finalDecidedPaths.toSet()
        val pending = pendingMediaPaths.distinct().filter { it.isNotBlank() }
        val shrinkKeepsCompletion = preserveCompletedOnShrink &&
            previousStatus == TaskStatus.COMPLETED &&
            pending.isEmpty() &&
            total > 0
        val processed = when {
            shrinkKeepsCompletion -> total
            total == 0 -> 0
            else -> allPaths.count { it in decided }.coerceIn(0, total)
        }
        val status = when {
            previousStatus == TaskStatus.ARCHIVED -> TaskStatus.ARCHIVED
            pending.isNotEmpty() -> TaskStatus.ACTIVE
            total <= 0 -> previousStatus
            processed >= total -> TaskStatus.COMPLETED
            else -> TaskStatus.ACTIVE
        }
        return ProgressUpdate(totalCount = total, processedCount = processed, status = status)
    }

    /** True when [decision] is a queued-but-not-applied swipe that removal has to confirm. */
    fun isPendingExecution(decision: String): Boolean = MediaDecision.isPendingExecution(decision)
}
