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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTimestampNormalizerTest {

    // ----- Values already in milliseconds are left alone -----

    @Test
    fun `milliseconds pass through unchanged`() {
        // 2024-06-01T12:00:00Z
        val millis = 1_717_243_200_000L
        assertEquals(millis, MediaTimestampNormalizer.normalizeToMillis(millis))
    }

    @Test
    fun `date taken from mediastore is not multiplied again`() {
        // Regression: a millisecond DATE_TAKEN used to be multiplied by 1000, producing year ~56529.
        val dateTakenMillis = 1_694_000_000_000L
        val normalized = MediaTimestampNormalizer.normalizeToMillis(dateTakenMillis)
        assertEquals(dateTakenMillis, normalized)
        assertTrue(normalized in 1_600_000_000_000L..1_800_000_000_000L)
    }

    // ----- Seconds are scaled up -----

    @Test
    fun `seconds are scaled to milliseconds`() {
        // 2024-06-01T12:00:00Z expressed in seconds
        val seconds = 1_717_243_200L
        assertEquals(seconds * 1000L, MediaTimestampNormalizer.normalizeToMillis(seconds))
    }

    @Test
    fun `date added in seconds becomes milliseconds`() {
        val dateAddedSeconds = 1_700_000_000L
        assertEquals(1_700_000_000_000L, MediaTimestampNormalizer.normalizeToMillis(dateAddedSeconds))
    }

    @Test
    fun `one second is scaled`() {
        assertEquals(1000L, MediaTimestampNormalizer.normalizeToMillis(1L))
    }

    // ----- Microseconds and nanoseconds are scaled down -----

    @Test
    fun `microseconds are scaled down to milliseconds`() {
        val micros = 1_717_243_200_000_000L
        assertEquals(1_717_243_200_000L, MediaTimestampNormalizer.normalizeToMillis(micros))
    }

    @Test
    fun `nanoseconds are scaled down to milliseconds`() {
        val nanos = 1_717_243_200_000_000_000L
        assertEquals(1_717_243_200_000L, MediaTimestampNormalizer.normalizeToMillis(nanos))
    }

    // ----- Missing values fall back -----

    @Test
    fun `zero falls back to the fallback`() {
        assertEquals(1_700_000_000_000L, MediaTimestampNormalizer.normalizeToMillis(0L, 1_700_000_000_000L))
    }

    @Test
    fun `negative falls back to the fallback`() {
        assertEquals(1_700_000_000_000L, MediaTimestampNormalizer.normalizeToMillis(-42L, 1_700_000_000_000L))
    }

    @Test
    fun `zero without fallback is unknown`() {
        assertEquals(0L, MediaTimestampNormalizer.normalizeToMillis(0L))
    }

    @Test
    fun `fallback is normalized too`() {
        // A seconds-based dateModified fallback must not smuggle the old bug back in.
        assertEquals(1_700_000_000_000L, MediaTimestampNormalizer.normalizeToMillis(0L, 1_700_000_000L))
    }

    @Test
    fun `fallback chain prefers the primary value`() {
        assertEquals(
            1_717_243_200_000L,
            MediaTimestampNormalizer.normalizeToMillis(1_717_243_200L, 1_600_000_000_000L)
        )
    }

    // ----- Out of range values are rejected -----

    @Test
    fun `value that stays in the future after downscaling is rejected in favour of the fallback`() {
        // 5e15 downscales to 5e12 ms, which is the year 2128: still impossible, so the fallback wins.
        assertEquals(
            1_717_243_200_000L,
            MediaTimestampNormalizer.normalizeToMillis(5_000_000_000_000_000L, 1_717_243_200_000L)
        )
    }

    @Test
    fun `value that stays in the future after downscaling is unknown without a fallback`() {
        assertEquals(0L, MediaTimestampNormalizer.normalizeToMillis(5_000_000_000_000_000L, 0L))
    }

    @Test
    fun `the old double scaling bug can never reach the ui`() {
        // A millisecond DATE_TAKEN multiplied by 1000 lands near the year 56529; every path out of the
        // normalizer has to keep the result inside the accepted window instead.
        val doubleScaled = 1_717_243_200_000L * 1000L
        val normalized = MediaTimestampNormalizer.normalizeToMillis(doubleScaled, 1_717_243_200_000L)
        assertTrue(MediaTimestampNormalizer.isPlausibleMillis(normalized))
    }

    @Test
    fun `value beyond 2100 is rejected`() {
        assertEquals(0L, MediaTimestampNormalizer.normalizeToMillis(MediaTimestampNormalizer.MAX_VALID_MILLIS + 1, 0L))
    }

    @Test
    fun `value at the 2100 boundary is accepted`() {
        assertEquals(
            MediaTimestampNormalizer.MAX_VALID_MILLIS,
            MediaTimestampNormalizer.normalizeToMillis(MediaTimestampNormalizer.MAX_VALID_MILLIS)
        )
    }

    // ----- Helpers -----

    @Test
    fun `isPlausibleMillis rejects non-positive and out-of-range values`() {
        assertFalse(MediaTimestampNormalizer.isPlausibleMillis(0L))
        assertFalse(MediaTimestampNormalizer.isPlausibleMillis(-1L))
        assertTrue(MediaTimestampNormalizer.isPlausibleMillis(1_717_243_200_000L))
        assertFalse(MediaTimestampNormalizer.isPlausibleMillis(MediaTimestampNormalizer.MAX_VALID_MILLIS + 1))
    }

    @Test
    fun `sanitizeMillis repairs seconds but keeps milliseconds`() {
        assertEquals(1_717_243_200_000L, MediaTimestampNormalizer.sanitizeMillis(1_717_243_200L))
        assertEquals(1_717_243_200_000L, MediaTimestampNormalizer.sanitizeMillis(1_717_243_200_000L))
        assertEquals(0L, MediaTimestampNormalizer.sanitizeMillis(0L))
    }
}
