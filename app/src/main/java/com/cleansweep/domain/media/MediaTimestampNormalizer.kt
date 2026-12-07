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

/**
 * Turns the timestamp units the Android platform hands out into one, unambiguous millisecond value.
 *
 * This exists because of a real crash-level bug: `MediaStore.DATE_TAKEN` is documented (and on every
 * provider we have seen) to be *milliseconds*, while `DATE_ADDED` / `DATE_MODIFIED` are seconds. The
 * repository used to multiply every one of them by 1000, so captured dates came out around the year
 * 56'529 and date headers, sort keys and the jump/search date buckets all rendered nonsense.
 *
 * The rules are deliberately tolerant instead of strict, because the units of a value coming from a
 * third-party provider or from a file stamp cannot be trusted at the call site:
 *
 *  - `<= 0` means "the provider does not know" -> the caller's fallback wins.
 *  - `< 100_000_000_000` can only be seconds (1e11 seconds is the year 5138, while 1e11 *milliseconds*
 *    is 1973 — no camera produces a 1973 capture date, so seconds are the safe reading).
 *  - `100_000_000_000 ..= 9_999_999_999_999` is already milliseconds (1973 .. 2286).
 *  - Anything larger is microseconds or nanoseconds and is downscaled until it fits.
 *  - A value that still lands outside `1 .. 4_102_444_800_000` (1970-01-01T00:00:00.001Z ..
 *    2100-01-01T00:00:00Z) is rejected, and the fallback is used instead.
 *
 * Pure Kotlin on purpose: the swiper queue, the date buckets and the search sheet all depend on these
 * numbers, and this is the only way to unit test them on a plain JVM.
 */
object MediaTimestampNormalizer {

    /** Anything at or below zero means "unknown", not "1970". */
    const val UNKNOWN_TIMESTAMP = 0L

    /** Values below this are read as seconds. 1e11 s is the year 5138. */
    private const val SECONDS_UPPER_BOUND = 100_000_000_000L

    /** Values above this (in milliseconds) are read as microseconds or nanoseconds. */
    private const val MILLIS_UPPER_BOUND = 9_999_999_999_999L

    /** 2100-01-01T00:00:00Z. Every timestamp we accept has to be at or before this. */
    const val MAX_VALID_MILLIS = 4_102_444_800_000L

    /** The oldest timestamp we accept: one millisecond after the epoch. */
    const val MIN_VALID_MILLIS = 1L

    /**
     * Normalizes [raw] to milliseconds, falling back to [fallbackMillis] when [raw] carries no usable
     * information.
     *
     * The fallback is normalized with the same rules, so a seconds-based `dateModified` fallback is
     * also corrected instead of smuggling the bug back in.
     */
    fun normalizeToMillis(raw: Long, fallbackMillis: Long = UNKNOWN_TIMESTAMP): Long {
        coerceToMillis(raw)?.let { return it }
        coerceToMillis(fallbackMillis)?.let { return it }
        return UNKNOWN_TIMESTAMP
    }

    /**
     * True when [value] is already a plausible millisecond stamp.
     *
     * Used by the queue search helper to decide whether a value has to be repaired at all, so a
     * correctly formatted queue is never touched.
     */
    fun isPlausibleMillis(value: Long): Boolean = value in MIN_VALID_MILLIS..MAX_VALID_MILLIS

    /**
     * Returns [value] when it is a plausible millisecond stamp, otherwise [value] normalized, or
     * [UNKNOWN_TIMESTAMP] when nothing usable is left.
     */
    fun sanitizeMillis(value: Long): Long = coerceToMillis(value) ?: UNKNOWN_TIMESTAMP

    /** Null when the value carries no usable timestamp at all. */
    private fun coerceToMillis(value: Long): Long? {
        if (value <= UNKNOWN_TIMESTAMP) return null

        val millis = when {
            // Seconds: DATE_ADDED / DATE_MODIFIED and most EXIF sources.
            value < SECONDS_UPPER_BOUND -> value * 1000L
            // Already milliseconds (DATE_TAKEN, File.lastModified()).
            value <= MILLIS_UPPER_BOUND -> value
            else -> {
                // Microseconds or nanoseconds: downscale until the value is at most millisecond sized.
                var scaled = value
                while (scaled > MILLIS_UPPER_BOUND) {
                    scaled /= 1000L
                }
                scaled
            }
        }

        return millis.takeIf { isPlausibleMillis(it) }
    }
}
