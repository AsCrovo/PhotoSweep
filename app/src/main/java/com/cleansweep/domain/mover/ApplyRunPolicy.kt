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

/**
 * Runs one apply pass (a batch apply, a single-row apply, or the continuation after a platform
 * dialog) with the guarantees that keep `isApplyingChanges` from sticking.
 *
 * The bug this closes: when anything inside the pipeline threw, the coroutine died before it could
 * reset `isApplyingChanges`, so the summary sheet's apply button stayed disabled/spinning and
 * every revert action was refused until the screen was recreated. The rules encoded here:
 *
 *  - **Cancellation is not a failure.** A cancelled coroutine rethrows `CancellationException` so
 *    structured concurrency keeps working; `onFailure` is never called for it.
 *  - **Anything else is reported.** [onFailure] turns the throwable into a user-visible message
 *    and drops the dangling batch context so the next tap starts clean.
 *  - **Leaving the pass always clears the flag** - unless the pass is suspended on a platform
 *    confirmation dialog, in which case staying "in flight" is exactly what blocks a second apply
 *    while the system dialog is on screen.
 *
 * Pure Kotlin so the three rules are unit tested on the JVM instead of only being observable on a
 * device as "the apply button does nothing".
 */
object ApplyRunPolicy {

    /**
     * Whether a queue-mutating action (revert, change action, remove) may run right now.
     *
     * While an apply pass is in flight, the pending queue is the input the pipeline is reading;
     * reverting or editing a row mid-apply raced with settlement and could resurrect a photo the
     * batch had just moved or delete a queue entry the pipeline was about to refresh. The ViewModel
     * therefore refuses these mutations until the pass has left.
     */
    fun canMutateQueue(isApplyingChanges: Boolean): Boolean = !isApplyingChanges

    suspend fun run(
        /** True when the pass is waiting for a system dialog and must stay "in flight". */
        isAwaitingPlatformDialog: () -> Boolean,
        /** Called once for any non-cancellation failure; must reset the batch context. */
        onFailure: (Throwable) -> Unit,
        /** Called when the pass leaves without awaiting a platform dialog; must reset the flag. */
        onExit: () -> Unit,
        pipeline: suspend () -> Unit
    ) {
        try {
            pipeline()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure(t)
        } finally {
            if (!isAwaitingPlatformDialog()) {
                onExit()
            }
        }
    }
}
