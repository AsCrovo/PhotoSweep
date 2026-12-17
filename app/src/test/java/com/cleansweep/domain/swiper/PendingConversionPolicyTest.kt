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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the derived "video is waiting for a frame conversion" flag.
 *
 * The flag drives the take-frame button of the swiper. Setting it once when the decision was made
 * left it wrong whenever the queue changed under the video (a summary-sheet action change, a
 * restored `SavedStateHandle` batch, a settled single row), so it is now derived from the pending
 * list and tested here.
 */
class PendingConversionPolicyTest {

    private data class Entry(val path: String, val conversion: Boolean)

    private fun isCurrent(path: String?, pending: List<Entry>): Boolean =
        PendingConversionPolicy.isCurrentItemPendingConversion(
            currentPath = path,
            pending = pending,
            pathOf = { it.path },
            isConversion = { it.conversion }
        )

    @Test
    fun `the current video with a queued conversion is flagged`() {
        assertTrue(isCurrent("/a/v1.mp4", listOf(Entry("/a/v1.mp4", conversion = true))))
    }

    @Test
    fun `the current video with a queued keep or delete is not flagged`() {
        assertFalse(isCurrent("/a/v1.mp4", listOf(Entry("/a/v1.mp4", conversion = false))))
    }

    @Test
    fun `the current video with no queued change is not flagged`() {
        assertFalse(isCurrent("/a/v1.mp4", emptyList()))
    }

    @Test
    fun `a conversion queued for another photo does not flag the current one`() {
        assertFalse(isCurrent("/a/v1.mp4", listOf(Entry("/a/v2.mp4", conversion = true))))
    }

    @Test
    fun `changing the action away from convert clears the flag`() {
        val before = listOf(Entry("/a/v1.mp4", conversion = true))
        val after = listOf(Entry("/a/v1.mp4", conversion = false))
        assertTrue(isCurrent("/a/v1.mp4", before))
        assertFalse(isCurrent("/a/v1.mp4", after))
    }

    @Test
    fun `an empty queue current path is never flagged`() {
        assertFalse(isCurrent(null, listOf(Entry("/a/v1.mp4", conversion = true))))
        assertFalse(isCurrent("", listOf(Entry("", conversion = true))))
    }

    @Test
    fun `several queued conversions leave an unrelated current photo unflagged`() {
        val pending = listOf(
            Entry("/a/one.mp4", conversion = true),
            Entry("/a/two.mp4", conversion = false),
            Entry("/a/three.mp4", conversion = true)
        )
        assertTrue(isCurrent("/a/three.mp4", pending))
        assertFalse(isCurrent("/a/two.mp4", pending))
        assertFalse(isCurrent("/a/other.mp4", pending))
    }
}
