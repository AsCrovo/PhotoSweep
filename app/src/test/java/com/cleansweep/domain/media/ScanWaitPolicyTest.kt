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

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the bounded wait around `MediaScannerConnection`.
 *
 * `scanPathsAndWait` used to suspend until every path had reported back. A ROM that dropped one
 * callback hung the apply pipeline forever and locked the apply button; the wait is now capped and
 * a timeout is reported as "not confirmed" instead.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanWaitPolicyTest {

    @Test
    fun `the default wait is long enough for a large batch but bounded`() {
        assertTrue(ScanWaitPolicy.DEFAULT_TIMEOUT_MS in 1_000L..60_000L)
        // The old code had no bound at all - this is the regression guard.
        assertTrue(ScanWaitPolicy.DEFAULT_TIMEOUT_MS <= 15_000L)
    }

    @Test
    fun `a scanner that confirms in time reports true`() = runTest {
        val result = ScanWaitPolicy.awaitCompletion(timeoutMs = 1_000L) {
            delay(200L)
            true
        }
        assertTrue(result)
    }

    @Test
    fun `a scanner that never calls back times out and reports false`() = runTest {
        val result = ScanWaitPolicy.awaitCompletion(timeoutMs = ScanWaitPolicy.DEFAULT_TIMEOUT_MS) {
            delay(Long.MAX_VALUE)
            true
        }
        assertFalse(result)
        assertTrue("the wait must be bounded, not the full delay", currentTime < Long.MAX_VALUE / 2)
        assertTrue(currentTime >= ScanWaitPolicy.DEFAULT_TIMEOUT_MS)
    }

    @Test
    fun `a scanner that reports a failure result returns false`() = runTest {
        val result = ScanWaitPolicy.awaitCompletion(timeoutMs = 1_000L) { false }
        assertFalse(result)
    }

    @Test
    fun `a completed scan is not delayed by the timeout`() = runTest {
        val start = currentTime
        val result = ScanWaitPolicy.awaitCompletion(timeoutMs = 12_000L) { true }
        assertTrue(result)
        assertTrue("must return as soon as the callback arrives", currentTime - start < 12_000L)
    }

    @Test
    fun `a non-positive timeout means no extra bound`() = runTest {
        val result = ScanWaitPolicy.awaitCompletion(timeoutMs = 0L) { true }
        assertTrue(result)
    }
}
