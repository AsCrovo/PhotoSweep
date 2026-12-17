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

/**
 * Decides what the user is told after one batch settled.
 *
 * Extracted from `SwiperViewModel.settleBatch` because the all-failed branch had a user-visible
 * hole: it only wrote `error`, which the error banner of the screen renders *behind* the summary
 * `ModalBottomSheet`. With the sheet still open the user saw nothing happen, so the failure has to
 * be surfaced through `toastMessage` too. The rule "a batch that settled nothing is a failure and
 * always gets a toast" lives here so it is unit tested.
 */
object SettlementFeedbackPolicy {

    /** The message a settled batch should produce. */
    sealed interface Feedback {
        /** Nothing settled and something failed: the batch stays queued and the user is told. */
        data object AllFailed : Feedback

        /** The caller supplied an explicit message (e.g. "delete cancelled"). */
        data object Override : Feedback

        /** Some items settled, the rest stayed queued. */
        data class Partial(val applied: Int, val failed: Int) : Feedback

        /** A single-row apply succeeded. */
        data object SingleApplied : Feedback

        /** The whole batch settled. */
        data object Applied : Feedback
    }

    /**
     * @param settledCount number of changes that really finished.
     * @param failedCount  number of changes that stay queued.
     * @param isSingle     true for the per-row "apply now" action.
     * @param overrideToast true when the caller passed [SettlementFeedbackPolicy]'s override message.
     */
    fun feedback(
        settledCount: Int,
        failedCount: Int,
        isSingle: Boolean,
        overrideToast: Boolean = false
    ): Feedback = when {
        settledCount == 0 && failedCount > 0 -> Feedback.AllFailed
        overrideToast -> Feedback.Override
        failedCount > 0 -> Feedback.Partial(settledCount, failedCount)
        isSingle -> Feedback.SingleApplied
        else -> Feedback.Applied
    }

    /**
     * True when the batch settled nothing: the message must reach `toastMessage` so it is visible
     * while the summary sheet is still open.
     */
    fun requiresVisibleToast(settledCount: Int, failedCount: Int): Boolean =
        settledCount == 0 && failedCount > 0
}
