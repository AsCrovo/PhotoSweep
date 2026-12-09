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

/**
 * The selection rules of the trash grid, kept free of Android and of the view model.
 *
 * The bin used to select on a single tap, which is not how a gallery behaves: a tap means "show me
 * that photo" and only a long press starts a selection. Moving the resulting set arithmetic here
 * means the two cases that actually break - deselecting the last item must leave selection mode,
 * and a long press on an already selected item must not clear it - are covered by JVM unit tests.
 */
object TrashSelectionPolicy {

    /** True while at least one row is selected, i.e. the page is in multi-select mode. */
    fun isSelectionMode(selected: Set<Long>): Boolean = selected.isNotEmpty()

    /**
     * Plain tap inside selection mode: flips one row.
     *
     * Removing the last selected row returns an empty set on purpose - that is how the page leaves
     * multi-select mode without any extra flag to keep in sync.
     */
    fun toggle(selected: Set<Long>, id: Long): Set<Long> =
        if (selected.contains(id)) selected - id else selected + id

    /**
     * Long press: always ends up with [id] selected.
     *
     * Adding rather than toggling matters when the row is already part of the current selection -
     * the user is asking for multi-select mode, not to drop that photo.
     */
    fun enter(selected: Set<Long>, id: Long): Set<Long> = selected + id

    /**
     * The header toggle: select everything, or nothing when everything already is.
     *
     * [allIds] comes from the grid, so a stale selection can never leave the counter above the
     * number of visible rows.
     */
    fun toggleAll(selected: Set<Long>, allIds: List<Long>): Set<Long> {
        if (allIds.isEmpty()) return emptySet()
        val distinct = allIds.toSet()
        return if (selected.containsAll(distinct)) emptySet() else distinct
    }

    /**
     * Drops selected rows that no longer exist.
     *
     * The trash purges itself (30 days, orphaned files, another device restoring an item), so a
     * selection can outlive its rows; keeping it would show "3 selected" over an empty grid.
     */
    fun retainExisting(selected: Set<Long>, existingIds: Set<Long>): Set<Long> =
        selected.intersect(existingIds)
}
