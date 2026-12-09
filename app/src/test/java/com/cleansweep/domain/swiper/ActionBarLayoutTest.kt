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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionBarLayoutTest {

    @Test
    fun `default layout covers every action exactly once`() {
        val config = ActionBarLayout.DEFAULT_CONFIG

        assertEquals(
            SwiperBarAction.entries.size,
            config.allActions.size
        )
        assertEquals(
            SwiperBarAction.entries.toSet(),
            config.allActions.toSet()
        )
    }

    @Test
    fun `reordering inside the primary row moves the button to the target slot`() {
        val moved = ActionBarLayout.moveAction(
            ActionBarLayout.DEFAULT_CONFIG,
            SwiperBarAction.DELETE,
            SwiperBarAction.KEEP
        )

        assertEquals(
            listOf(SwiperBarAction.UNDO, SwiperBarAction.KEEP, SwiperBarAction.DELETE, SwiperBarAction.SKIP, SwiperBarAction.SUMMARY),
            moved.primaryRow
        )
        // Nothing may be lost while dragging around.
        assertEquals(SwiperBarAction.entries.toSet(), moved.allActions.toSet())
    }

    @Test
    fun `dragging across rows moves the action and keeps both rows sane`() {
        val moved = ActionBarLayout.moveAction(
            ActionBarLayout.DEFAULT_CONFIG,
            SwiperBarAction.ADD_FOLDER,
            SwiperBarAction.KEEP
        )

        assertFalse(SwiperBarAction.ADD_FOLDER in moved.toolRow)
        assertTrue(SwiperBarAction.ADD_FOLDER in moved.primaryRow)
        assertEquals(SwiperBarAction.entries.toSet(), moved.allActions.toSet())
    }

    @Test
    fun `moving onto itself is a no-op`() {
        val config = ActionBarLayout.DEFAULT_CONFIG

        assertEquals(
            config,
            ActionBarLayout.moveAction(config, SwiperBarAction.KEEP, SwiperBarAction.KEEP)
        )
    }

    @Test
    fun `encode decode round trips a custom layout`() {
        // A layout has to mention every action the current build knows: decode() re-inserts any
        // action the stored string forgot (that is the upgrade path), so a round-trip fixture
        // that omitted one would legitimately come back with it appended.
        val custom = ActionBarConfig(
            primaryRow = listOf(SwiperBarAction.UNDO, SwiperBarAction.DELETE, SwiperBarAction.KEEP, SwiperBarAction.SKIP, SwiperBarAction.SUMMARY),
            toolRow = listOf(SwiperBarAction.ADD_FOLDER, SwiperBarAction.SHARE, SwiperBarAction.OPEN, SwiperBarAction.MOVE_TO_EDIT, SwiperBarAction.SCREENSHOT, SwiperBarAction.TRACE_SOURCE)
        )

        assertEquals(custom, ActionBarLayout.decode(ActionBarLayout.encode(custom)))
    }

    @Test
    fun `blank or null storage falls back to the default layout`() {
        assertEquals(ActionBarLayout.DEFAULT_CONFIG, ActionBarLayout.decode(null))
        assertEquals(ActionBarLayout.DEFAULT_CONFIG, ActionBarLayout.decode(""))
        assertEquals(ActionBarLayout.DEFAULT_CONFIG, ActionBarLayout.decode("   "))
    }

    @Test
    fun `a stored layout from an older build never loses a button`() {
        // Only two actions survived the write; every other button must come back in its default row.
        val repaired = ActionBarLayout.decode("DELETE,KEEP|SHARE")

        assertEquals(SwiperBarAction.entries.toSet(), repaired.allActions.toSet())
        assertTrue(SwiperBarAction.SKIP in repaired.primaryRow)
        assertTrue(SwiperBarAction.OPEN in repaired.toolRow)
    }

    @Test
    fun `garbage names and duplicates are dropped`() {
        val repaired = ActionBarLayout.decode("DELETE,NOPE,DELETE,KEEP|ALSO_NOPE,SHARE")

        assertEquals(SwiperBarAction.entries.toSet(), repaired.allActions.toSet())
        assertEquals(1, repaired.primaryRow.count { it == SwiperBarAction.DELETE })
        assertFalse("NOPE" in repaired.primaryRow.map { it.name })
    }

    @Test
    fun `hidden actions keep their stored slot`() {
        val config = ActionBarLayout.DEFAULT_CONFIG

        assertFalse(
            SwiperBarAction.SKIP in
                ActionBarLayout.visiblePrimaryRow(config, hideSkipButton = true, isVideo = false)
        )
        assertTrue(SwiperBarAction.SKIP in config.primaryRow)
        assertTrue(SwiperBarAction.SKIP in ActionBarLayout.visiblePrimaryRow(config, hideSkipButton = false, isVideo = false))
    }

    @Test
    fun `screenshot only shows for videos`() {
        assertTrue(ActionBarLayout.isActionVisible(SwiperBarAction.SCREENSHOT, hideSkipButton = false, isVideo = true))
        assertFalse(ActionBarLayout.isActionVisible(SwiperBarAction.SCREENSHOT, hideSkipButton = false, isVideo = false))
    }

    @Test
    fun `trace source only shows for still images`() {
        assertTrue(ActionBarLayout.isActionVisible(SwiperBarAction.TRACE_SOURCE, hideSkipButton = false, isVideo = false))
        assertFalse(ActionBarLayout.isActionVisible(SwiperBarAction.TRACE_SOURCE, hideSkipButton = false, isVideo = true))
        // Hidden, but its slot survives: the button comes back on the next photo.
        assertTrue(SwiperBarAction.TRACE_SOURCE in ActionBarLayout.DEFAULT_CONFIG.toolRow)
    }

    @Test
    fun `trace source is appended last so an existing layout keeps its order`() {
        // A user who never touched the bar gets the new tool at the end of the tool row.
        assertEquals(SwiperBarAction.TRACE_SOURCE, ActionBarLayout.DEFAULT_TOOL_ROW.last())
        assertFalse(SwiperBarAction.TRACE_SOURCE in ActionBarLayout.DEFAULT_PRIMARY_ROW)
        assertEquals(SwiperBarAction.TRACE_SOURCE, SwiperBarAction.entries.last())
    }

    @Test
    fun `a layout stored before trace source existed gains the button`() {
        val legacy = ActionBarLayout.decode("DELETE,UNDO,KEEP,SKIP,SUMMARY|SHARE,OPEN,MOVE_TO_EDIT,SCREENSHOT,ADD_FOLDER")

        assertTrue(SwiperBarAction.TRACE_SOURCE in legacy.toolRow)
        assertEquals(SwiperBarAction.entries.size, legacy.allActions.size)
    }

    @Test
    fun `a custom layout differs from the default one it came from`() {
        val moved = ActionBarLayout.moveAction(
            ActionBarLayout.DEFAULT_CONFIG,
            SwiperBarAction.UNDO,
            SwiperBarAction.DELETE
        )

        assertNotEquals(ActionBarLayout.DEFAULT_CONFIG, moved)
    }
}
