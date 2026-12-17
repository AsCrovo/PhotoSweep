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

import org.junit.Assert.assertEquals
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

    // ------------------------------------------- v1.2.2 settings toggle regression

    @Test
    fun `turning merged mode on writes no hide flag`() {
        // The old code persisted `hideSkipButton = true` when merged mode was enabled. That flag
        // outlived the merged mode and removed the skip button for good.
        assertEquals(null, SkipMergePolicy.hideSkipButtonWriteOnToggle(enabled = true))
    }

    @Test
    fun `turning merged mode off resets the hide flag`() {
        // Disabling writes `false`, which also heals an install whose flag an older build set.
        assertEquals(false, SkipMergePolicy.hideSkipButtonWriteOnToggle(enabled = false))
    }

    @Test
    fun `toggling merged mode on and then off restores the skip button`() {
        // Simulates the stored preferences exactly the way `SettingsViewModel.setMergeKeepAndSkip`
        // drives them: start from the default visible button, enable, then disable.
        var hideSkipButton = false
        var mergeKeepAndSkip = false

        // Before anything is toggled the button is visible.
        assertTrue(SkipMergePolicy.isSkipButtonVisible(hideSkipButton, mergeKeepAndSkip))

        // Enable merged mode: the policy writes nothing to the hide flag.
        mergeKeepAndSkip = true
        SkipMergePolicy.hideSkipButtonWriteOnToggle(true)?.let { hideSkipButton = it }
        assertFalse(SkipMergePolicy.isSkipButtonVisible(hideSkipButton, mergeKeepAndSkip))
        assertFalse("enabling merge must not persist a hide flag", hideSkipButton)

        // Disable merged mode: the policy resets the hide flag, so the button comes back.
        mergeKeepAndSkip = false
        SkipMergePolicy.hideSkipButtonWriteOnToggle(false)?.let { hideSkipButton = it }
        assertTrue(SkipMergePolicy.isSkipButtonVisible(hideSkipButton, mergeKeepAndSkip))
    }

    @Test
    fun `an old install with the stuck hide flag gets its skip button back on disable`() {
        // Upgrade case: a previous build left `hideSkipButton = true` behind after the user had
        // once enabled merged mode. Switching merged mode off must clear it.
        var hideSkipButton = true
        var mergeKeepAndSkip = true
        assertFalse(SkipMergePolicy.isSkipButtonVisible(hideSkipButton, mergeKeepAndSkip))

        mergeKeepAndSkip = false
        SkipMergePolicy.hideSkipButtonWriteOnToggle(false)?.let { hideSkipButton = it }

        assertFalse(hideSkipButton)
        assertTrue(SkipMergePolicy.isSkipButtonVisible(hideSkipButton, mergeKeepAndSkip))
    }
}
