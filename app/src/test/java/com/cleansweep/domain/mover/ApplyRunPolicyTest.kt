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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the guards that stop `isApplyingChanges` from sticking.
 *
 * The user-visible bugs these pin down:
 *  - any exception inside the apply pass used to leave the flag `true` forever, so the summary
 *    sheet button kept spinning and reverts were silently ignored;
 *  - a cancelled coroutine must rethrow (structured concurrency), not be reported as a failure;
 *  - leaving the pass normally or through a failure always resets the flag, while a pass that is
 *    suspended on a platform dialog stays "in flight".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ApplyRunPolicyTest {

    @Test
    fun `a successful pass leaves the flag cleared`() = runTest {
        var isApplying = true
        var failures = 0

        ApplyRunPolicy.run(
            isAwaitingPlatformDialog = { false },
            onFailure = { failures++ },
            onExit = { isApplying = false }
        ) {
            // nothing
        }

        assertFalse(isApplying)
        assertEquals(0, failures)
    }

    @Test
    fun `a thrown exception is reported and the flag is cleared`() = runTest {
        var isApplying = true
        var reported: Throwable? = null

        ApplyRunPolicy.run(
            isAwaitingPlatformDialog = { false },
            onFailure = {
                reported = it
                isApplying = false
            },
            onExit = { isApplying = false }
        ) {
            throw IllegalStateException("boom")
        }

        assertEquals("boom", reported?.message)
        assertFalse(isApplying)
    }

    @Test
    fun `the flag is cleared even when onFailure does not touch it`() = runTest {
        var isApplying = true
        var failureHandled = false

        ApplyRunPolicy.run(
            isAwaitingPlatformDialog = { false },
            onFailure = { failureHandled = true },
            onExit = { isApplying = false }
        ) {
            throw RuntimeException("kaboom")
        }

        assertTrue(failureHandled)
        assertFalse("onExit must still clear the flag", isApplying)
    }

    @Test
    fun `cancellation is rethrown and never reported as a failure`() = runTest {
        var reported: Throwable? = null

        val job = launch {
            ApplyRunPolicy.run(
                isAwaitingPlatformDialog = { false },
                onFailure = { reported = it },
                onExit = {}
            ) {
                throw CancellationException("cancelled mid-pass")
            }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertNull("cancellation must not be reported through onFailure", reported)
    }

    @Test
    fun `a pass suspended on a platform dialog keeps the flag set`() = runTest {
        var isApplying = false
        var awaiting = true

        ApplyRunPolicy.run(
            isAwaitingPlatformDialog = { awaiting },
            onFailure = {},
            onExit = { isApplying = true }
        ) {
            // hand-off to the dialog: flag remains true until the callback resumes the pass
        }

        assertFalse("onExit must not run while a platform dialog awaits", isApplying)
    }

    @Test
    fun `a real suspension that hands off to a dialog keeps the flag set and resumes cleanly`() = runTest {
        var isApplying = false
        val dialogAnswer = CompletableDeferred<Boolean>()

        val job = launch {
            ApplyRunPolicy.run(
                isAwaitingPlatformDialog = { !dialogAnswer.isCompleted },
                onFailure = {},
                onExit = { isApplying = true }
            ) {
                // Hand-off: the coroutine suspends awaiting the dialog result.
                dialogAnswer.await()
            }
        }
        // Let the launched pass reach the dialog hand-off and suspend there.
        testScheduler.advanceUntilIdle()

        assertFalse("still awaiting the dialog, so the flag stays set", isApplying)
        assertTrue(job.isActive)

        dialogAnswer.complete(true)
        job.join()

        // Once the dialog answered and the pass left, the flag is cleared.
        assertTrue("the pass left after the dialog answered", isApplying)
    }

    @Test
    fun `the queue cannot be mutated while an apply pass is in flight`() {
        assertFalse(ApplyRunPolicy.canMutateQueue(isApplyingChanges = true))
        assertTrue(ApplyRunPolicy.canMutateQueue(isApplyingChanges = false))
    }
}
