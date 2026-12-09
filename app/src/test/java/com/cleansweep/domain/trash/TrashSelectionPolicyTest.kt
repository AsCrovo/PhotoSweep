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

package com.cleansweep.domain.trash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the tap / long-press rules of the trash grid.
 *
 * Three things used to go wrong because the grid selected on every tap: looking at a photo ticked
 * it, dropping the last tick left the page stuck in a selection with no rows in it, and a long press
 * on an already selected row removed it. Each case has its own test here.
 */
class TrashSelectionPolicyTest {

    @Test
    fun `selection mode is on exactly when something is selected`() {
        assertFalse(TrashSelectionPolicy.isSelectionMode(emptySet()))
        assertTrue(TrashSelectionPolicy.isSelectionMode(setOf(1L)))
        assertTrue(TrashSelectionPolicy.isSelectionMode(setOf(1L, 2L)))
    }

    @Test
    fun `tap in selection mode adds an unselected row`() {
        assertEquals(
            setOf(1L, 2L),
            TrashSelectionPolicy.toggle(setOf(1L), 2L)
        )
    }

    @Test
    fun `tap in selection mode removes a selected row`() {
        assertEquals(
            setOf(1L),
            TrashSelectionPolicy.toggle(setOf(1L, 2L), 2L)
        )
    }

    @Test
    fun `removing the last selected row leaves selection mode`() {
        val result = TrashSelectionPolicy.toggle(setOf(7L), 7L)
        assertTrue(result.isEmpty())
        assertFalse(TrashSelectionPolicy.isSelectionMode(result))
    }

    @Test
    fun `long press always ends with the row selected`() {
        // Already selected: the user is asking for multi-select, not to drop that photo.
        assertEquals(setOf(3L), TrashSelectionPolicy.enter(setOf(3L), 3L))
        // Not selected yet: it joins whatever is already there.
        assertEquals(setOf(1L, 3L), TrashSelectionPolicy.enter(setOf(1L), 3L))
        // Nothing selected: this is how the mode starts.
        assertEquals(setOf(3L), TrashSelectionPolicy.enter(emptySet(), 3L))
    }

    @Test
    fun `select all fills the set and toggling again clears it`() {
        val all = TrashSelectionPolicy.toggleAll(emptySet(), listOf(1L, 2L, 3L))
        assertEquals(setOf(1L, 2L, 3L), all)

        val cleared = TrashSelectionPolicy.toggleAll(all, listOf(1L, 2L, 3L))
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun `select all from a partial selection completes it`() {
        assertEquals(
            setOf(1L, 2L, 3L),
            TrashSelectionPolicy.toggleAll(setOf(2L), listOf(1L, 2L, 3L))
        )
    }

    @Test
    fun `select all on an empty grid selects nothing`() {
        assertTrue(TrashSelectionPolicy.toggleAll(setOf(1L), emptyList()).isEmpty())
    }

    @Test
    fun `select all ignores duplicate ids`() {
        assertEquals(
            setOf(1L, 2L),
            TrashSelectionPolicy.toggleAll(emptySet(), listOf(1L, 1L, 2L))
        )
    }

    @Test
    fun `stale ids are dropped when the grid shrinks`() {
        assertEquals(
            setOf(2L),
            TrashSelectionPolicy.retainExisting(setOf(1L, 2L), setOf(2L, 3L))
        )
    }

    @Test
    fun `empty grid clears the selection entirely`() {
        assertTrue(
            TrashSelectionPolicy.retainExisting(setOf(1L, 2L), emptySet()).isEmpty()
        )
    }
}
