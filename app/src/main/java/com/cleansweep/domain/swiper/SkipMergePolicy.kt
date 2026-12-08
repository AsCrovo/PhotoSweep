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
 * Resolves the interaction between the two "skip" switches.
 *
 * There are two independent preferences that both want to get rid of the skip button:
 * `hideSkipButtonFlow` (the older switch, which only hides the affordance) and
 * `mergeKeepAndSkipFlow` (the newer one, which also redefines what a skip *means*).
 *
 * Keeping the rules in one pure place means the bar and the gesture handler cannot drift apart -
 * a real regression risk, because the button and the swipe-down gesture are wired separately.
 */
object SkipMergePolicy {

    /**
     * True when a skip request has to be recorded as a keep instead.
     *
     * The merged mode does not merely hide the button: the queue's "later" action, the skip button
     * (if it somehow survives) and the swipe-down gesture all count toward the task progress.
     */
    fun skipActsAsKeep(mergeKeepAndSkip: Boolean): Boolean = mergeKeepAndSkip

    /**
     * Whether the standalone skip button should be on screen.
     *
     * The merged mode always wins: offering a "later" button that actually keeps the photo would be
     * a lie, so the button is removed even when the older switch is off.
     */
    fun isSkipButtonVisible(hideSkipButton: Boolean, mergeKeepAndSkip: Boolean): Boolean =
        !hideSkipButton && !mergeKeepAndSkip
}
