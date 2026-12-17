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

import com.cleansweep.domain.mover.SettlementFeedbackPolicy.Feedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the toast a settled batch produces, especially the all-failed branch.
 *
 * The bug: when every item failed, `settleBatch` only wrote `error`. The error banner lives
 * behind the summary `ModalBottomSheet`, so with the sheet still open the user saw the sheet sit
 * there and nothing happen. The batch now writes `toastMessage` too, and the rule is pinned here.
 */
class SettlementFeedbackPolicyTest {

    @Test
    fun `a total failure is reported as a visible failure`() {
        val feedback = SettlementFeedbackPolicy.feedback(settledCount = 0, failedCount = 3, isSingle = false)
        assertEquals(Feedback.AllFailed, feedback)
        assertTrue(SettlementFeedbackPolicy.requiresVisibleToast(settledCount = 0, failedCount = 3))
    }

    @Test
    fun `a total failure of a single-row apply is also reported as a failure`() {
        val feedback = SettlementFeedbackPolicy.feedback(settledCount = 0, failedCount = 1, isSingle = true)
        assertEquals(Feedback.AllFailed, feedback)
        assertTrue(SettlementFeedbackPolicy.requiresVisibleToast(settledCount = 0, failedCount = 1))
    }

    @Test
    fun `an explicit override message wins when something settled`() {
        val feedback = SettlementFeedbackPolicy.feedback(
            settledCount = 2,
            failedCount = 1,
            isSingle = false,
            overrideToast = true
        )
        assertEquals(Feedback.Override, feedback)
    }

    @Test
    fun `a partial failure reports both counts`() {
        val feedback = SettlementFeedbackPolicy.feedback(settledCount = 2, failedCount = 1, isSingle = false)
        assertEquals(Feedback.Partial(2, 1), feedback)
        assertFalse(SettlementFeedbackPolicy.requiresVisibleToast(settledCount = 2, failedCount = 1))
    }

    @Test
    fun `a successful single-row apply uses the single wording`() {
        assertEquals(
            Feedback.SingleApplied,
            SettlementFeedbackPolicy.feedback(settledCount = 1, failedCount = 0, isSingle = true)
        )
    }

    @Test
    fun `a successful batch apply uses the batch wording`() {
        assertEquals(
            Feedback.Applied,
            SettlementFeedbackPolicy.feedback(settledCount = 3, failedCount = 0, isSingle = false)
        )
    }

    @Test
    fun `an empty settlement is not reported as a failure`() {
        // No change was attempted (e.g. validated list empty) - nothing to toast as failed.
        assertFalse(SettlementFeedbackPolicy.requiresVisibleToast(settledCount = 0, failedCount = 0))
        assertEquals(
            Feedback.Applied,
            SettlementFeedbackPolicy.feedback(settledCount = 0, failedCount = 0, isSingle = false)
        )
    }
}
