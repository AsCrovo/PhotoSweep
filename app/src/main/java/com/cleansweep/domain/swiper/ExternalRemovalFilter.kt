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

package com.cleansweep.domain.swiper

/**
 * Splits the paths that vanished from an album into "we did that" and "someone else did that".
 *
 * The queue notices vanishing photos through [TaskQueueSyncEngine]; without this filter every
 * photo the app had just deleted or moved itself came back as a scary "N photos were removed by
 * another app" toast, because MediaStore reports our own change a few hundred milliseconds later.
 *
 * Kept pure so the notification decision is testable without Room, MediaStore or a device.
 */
object ExternalRemovalFilter {

    /**
     * @param vanishedPaths every path [TaskQueueSyncEngine] reported as removed.
     * @param appRemovedPaths paths this app deleted or moved out itself during this session.
     * @param locallyDecidedPaths paths whose Room decision is DELETE or MOVE (still unsaved ones
     *        included, because the photo can be gone before the batch is applied).
     * @param trashedPaths paths that are already sitting in the app's trash.
     */
    fun filterTrulyExternal(
        vanishedPaths: Collection<String>,
        appRemovedPaths: Collection<String>,
        locallyDecidedPaths: Collection<String>,
        trashedPaths: Collection<String>
    ): List<String> {
        if (vanishedPaths.isEmpty()) return emptyList()
        val ours = appRemovedPaths + locallyDecidedPaths + trashedPaths
        if (ours.isEmpty()) return vanishedPaths.toList()
        val oursSet = ours.toHashSet()
        return vanishedPaths.filterNot { it in oursSet }
    }

    /**
     * Paths that should be silently dropped from the queue and from the pending batch.
     *
     * Same inputs as [filterTrulyExternal], inverted - the caller needs both halves, and computing
     * them separately keeps the two call sites from drifting apart.
     */
    fun filterSilentlyDropped(
        vanishedPaths: Collection<String>,
        appRemovedPaths: Collection<String>,
        locallyDecidedPaths: Collection<String>,
        trashedPaths: Collection<String>
    ): List<String> {
        if (vanishedPaths.isEmpty()) return emptyList()
        val ours = appRemovedPaths + locallyDecidedPaths + trashedPaths
        if (ours.isEmpty()) return emptyList()
        val oursSet = ours.toHashSet()
        return vanishedPaths.filter { it in oursSet }
    }

    /**
     * True for a path that the app itself moved into its hidden trash folder.
     *
     * Used as a last-resort guard in the repository layer, where Room is not available: the trash
     * directory name is a hard rule from [com.cleansweep.domain.trash.TrashPathHelper], so a path
     * containing it was moved by us even if the in-memory set lost track of it.
     */
    fun isInAppTrashDirectory(path: String, trashDirectoryName: String): Boolean {
        if (trashDirectoryName.isEmpty()) return false
        return path.contains("/$trashDirectoryName/") || path.contains("\\$trashDirectoryName\\")
    }
}
