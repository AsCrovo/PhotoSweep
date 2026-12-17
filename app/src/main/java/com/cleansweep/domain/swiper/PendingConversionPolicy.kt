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
 * Derives whether the photo on screen is waiting for a video-frame conversion.
 *
 * The swiper's "take frame" button has to reflect the queued decision, not a transient flag set
 * when the action was swiped: changing a queued row's action from the summary sheet, restoring the
 * queue from `SavedStateHandle`, or re-applying a single row can all change the answer while the
 * video is in front of the user. The rule is a membership test on the pending queue, so it lives
 * here and is unit tested instead of being re-implemented at each call site.
 */
object PendingConversionPolicy {

    /**
     * @param currentPath path of the photo currently on screen, or `null` when the queue is done.
     * @param pending the queued changes.
     * @param pathOf extracts the media path of a queued change.
     * @param isConversion true for actions that wait for a frame (`Screenshot`, `ScreenshotAndDelete`).
     */
    fun <T> isCurrentItemPendingConversion(
        currentPath: String?,
        pending: List<T>,
        pathOf: (T) -> String,
        isConversion: (T) -> Boolean
    ): Boolean {
        if (currentPath.isNullOrBlank()) return false
        return pending.any { change -> pathOf(change) == currentPath && isConversion(change) }
    }
}
