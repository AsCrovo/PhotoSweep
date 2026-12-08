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

class SkipMergePolicyTest {

    @Test
    fun `merged mode turns every skip into a keep`() {
        assertTrue(SkipMergePolicy.skipActsAsKeep(mergeKeepAndSkip = true))
        assertFalse(SkipMergePolicy.skipActsAsKeep(mergeKeepAndSkip = false))
    }

    @Test
    fun `skip button shows only when neither switch asks for it gone`() {
        assertTrue(SkipMergePolicy.isSkipButtonVisible(hideSkipButton = false, mergeKeepAndSkip = false))
    }

    @Test
    fun `hide switch alone removes the button`() {
        assertFalse(SkipMergePolicy.isSkipButtonVisible(hideSkipButton = true, mergeKeepAndSkip = false))
    }

    @Test
    fun `merged mode removes the button even with the hide switch off`() {
        assertFalse(SkipMergePolicy.isSkipButtonVisible(hideSkipButton = false, mergeKeepAndSkip = true))
    }

    @Test
    fun `both switches off return to the original behaviour`() {
        // Turning merged mode back off has to restore the button, otherwise the user is stuck.
        assertFalse(SkipMergePolicy.skipActsAsKeep(mergeKeepAndSkip = false))
        assertTrue(SkipMergePolicy.isSkipButtonVisible(hideSkipButton = false, mergeKeepAndSkip = false))
    }

    @Test
    fun `both switches on stay coherent`() {
        assertTrue(SkipMergePolicy.skipActsAsKeep(mergeKeepAndSkip = true))
        assertFalse(SkipMergePolicy.isSkipButtonVisible(hideSkipButton = true, mergeKeepAndSkip = true))
    }
}
