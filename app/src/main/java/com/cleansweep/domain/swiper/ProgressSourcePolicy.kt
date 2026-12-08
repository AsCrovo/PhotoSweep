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
 * Decides which "already organized" list may speak for the current session.
 *
 * The app has two overlapping records: a task's own per-photo state in Room, and the older global
 * `processed_media_paths` preference from the taskless workflow. A task must be driven by its own
 * state alone - mixing in the global list made a reset task skip straight back to the position it
 * had before the reset, because every photo still sat in the global set even though the task's own
 * states had just been cleared.
 *
 * Kept pure so this rule is testable on the JVM without Room, DataStore or a device.
 */
object ProgressSourcePolicy {

    /**
     * The legacy global set, filtered down to the cases where it is still meaningful.
     *
     * @param taskId id of the task this session belongs to; `<= 0` means a taskless session.
     * @param rememberProcessedMediaEnabled the "remember organized media" setting.
     * @param legacyProcessedPaths the paths stored in the global preference.
     */
    fun legacyPathsForMode(
        taskId: Long,
        rememberProcessedMediaEnabled: Boolean,
        legacyProcessedPaths: Set<String>
    ): Set<String> = if (taskId > 0L || !rememberProcessedMediaEnabled) emptySet() else legacyProcessedPaths

    /** Task mode keeps its record in Room only; writing the global set would poison a later reset. */
    fun shouldWriteLegacyStore(taskId: Long, rememberProcessedMediaEnabled: Boolean): Boolean =
        taskId <= 0L && rememberProcessedMediaEnabled

    /**
     * Index of the first photo the user still has to look at, or `-1` when nothing is left.
     *
     * @param mediaIds the queue in display order.
     * @param taskDecidedPaths paths already decided for this task (Room), `SKIP` excluded.
     * @param sessionProcessedPaths paths swiped during this session.
     * @param pendingPaths paths sitting in the pending-changes batch.
     * @param sessionSkippedPaths paths deliberately skipped for later review.
     * @param legacyProcessedPaths already gated through [legacyPathsForMode] by the caller.
     */
    fun firstUnprocessedIndex(
        mediaIds: List<String>,
        taskDecidedPaths: Set<String>,
        sessionProcessedPaths: Set<String>,
        pendingPaths: Set<String>,
        sessionSkippedPaths: Set<String>,
        legacyProcessedPaths: Set<String> = emptySet()
    ): Int {
        val settled = taskDecidedPaths + sessionProcessedPaths + pendingPaths +
            sessionSkippedPaths + legacyProcessedPaths
        return mediaIds.indexOfFirst { it !in settled }
    }
}
