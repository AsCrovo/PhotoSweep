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

import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bounds how long the app waits for `MediaScannerConnection` callbacks.
 *
 * `MediaScannerConnection.scanFile` is fire-and-forget: a ROM that does not deliver a callback for
 * one path (or a scan request that MediaProvider drops silently) left `scanPathsAndWait` suspended
 * forever, which hung the whole apply pipeline and locked the apply button. A timeout turns that
 * into a safe "not confirmed" answer the caller already knows how to handle.
 */
object ScanWaitPolicy {

    /** How long to wait for the scanner callbacks before giving up. */
    const val DEFAULT_TIMEOUT_MS: Long = 12_000L

    /**
     * Awaits [await] but reports `false` when it does not finish within [timeoutMs].
     *
     * A `false` answer means "not confirmed in time"; it never claims the scan failed on disk.
     */
    suspend fun awaitCompletion(timeoutMs: Long, await: suspend () -> Boolean): Boolean =
        if (timeoutMs <= 0L) {
            await()
        } else {
            withTimeoutOrNull(timeoutMs) { await() } ?: false
        }
}
