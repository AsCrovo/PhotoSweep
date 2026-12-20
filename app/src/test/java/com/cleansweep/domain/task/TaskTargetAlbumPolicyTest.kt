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

package com.cleansweep.domain.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules behind "manage target albums" for an already created project:
 *
 *  - adding the same album twice never creates a duplicate quick-bar chip;
 *  - removing a target album that queued `PENDING_MOVE` photos still point at has to be confirmed,
 *    because the queued moves are cancelled and the photos return to the to-do queue;
 *  - the organizing screen's quick bar follows the project's target list and drops hidden entries.
 */
class TaskTargetAlbumPolicyTest {

    // ------------------------------------------------------------ adding

    @Test
    fun `a new album is added when it is not already a target`() {
        assertEquals(
            TaskTargetAlbumPolicy.AddOutcome.ADDED,
            TaskTargetAlbumPolicy.canAdd(
                existingPaths = listOf("/storage/emulated/0/Pictures/Trips"),
                candidatePath = "/storage/emulated/0/Pictures/Anime"
            )
        )
    }

    @Test
    fun `adding the same album twice is rejected as a duplicate`() {
        assertEquals(
            TaskTargetAlbumPolicy.AddOutcome.DUPLICATE,
            TaskTargetAlbumPolicy.canAdd(
                existingPaths = listOf("/storage/emulated/0/Pictures/Trips"),
                candidatePath = "/storage/emulated/0/Pictures/Trips"
            )
        )
    }

    @Test
    fun `trailing slashes and whitespace do not bypass duplicate detection`() {
        assertEquals(
            TaskTargetAlbumPolicy.AddOutcome.DUPLICATE,
            TaskTargetAlbumPolicy.canAdd(
                existingPaths = listOf("/storage/emulated/0/Pictures/Trips/"),
                candidatePath = " /storage/emulated/0/Pictures/Trips "
            )
        )
    }

    @Test
    fun `a blank path is rejected`() {
        assertEquals(
            TaskTargetAlbumPolicy.AddOutcome.INVALID_PATH,
            TaskTargetAlbumPolicy.canAdd(emptyList(), "   ")
        )
    }

    @Test
    fun `a path that is not an existing directory is rejected`() {
        assertEquals(
            TaskTargetAlbumPolicy.AddOutcome.NOT_A_DIRECTORY,
            TaskTargetAlbumPolicy.canAdd(
                existingPaths = emptyList(),
                candidatePath = "/storage/emulated/0/Pictures/Ghost",
                isExistingDirectory = false
            )
        )
    }

    // ------------------------------------------------------------ removing

    @Test
    fun `removing without queued moves needs no confirmation`() {
        val decision = TaskTargetAlbumPolicy.removalDecision(0, "/p/Anime")
        assertEquals(TaskTargetAlbumPolicy.RemoveOutcome.REMOVED, decision.outcome)
        assertEquals(0, decision.pendingMoveCount)
    }

    @Test
    fun `removing with queued pending moves requires confirmation and reports the count`() {
        val decision = TaskTargetAlbumPolicy.removalDecision(3, "/p/Anime")
        assertEquals(TaskTargetAlbumPolicy.RemoveOutcome.CONFIRM_REQUIRED, decision.outcome)
        assertEquals(3, decision.pendingMoveCount)
    }

    @Test
    fun `removing a blank path is ignored`() {
        assertEquals(
            TaskTargetAlbumPolicy.RemoveOutcome.INVALID_PATH,
            TaskTargetAlbumPolicy.removalDecision(2, "  ").outcome
        )
    }

    @Test
    fun `in-memory moves targeting the removed album are returned for dropping`() {
        val pendingMoves = listOf(
            "/p/a.jpg" to "/p/Anime",
            "/p/b.jpg" to "/p/Trips",
            "/p/c.jpg" to "/p/Anime/",
            "/p/d.jpg" to "/p/Anime"
        )
        val dropped = TaskTargetAlbumPolicy.inMemoryMovePathsToDrop(pendingMoves, "/p/Anime")
        assertEquals(listOf("/p/a.jpg", "/p/c.jpg", "/p/d.jpg"), dropped)
    }

    @Test
    fun `in-memory moves for other albums are never dropped`() {
        val pendingMoves = listOf("/p/a.jpg" to "/p/Trips")
        assertTrue(TaskTargetAlbumPolicy.inMemoryMovePathsToDrop(pendingMoves, "/p/Anime").isEmpty())
        assertTrue(TaskTargetAlbumPolicy.inMemoryMovePathsToDrop(pendingMoves, "").isEmpty())
    }

    // ------------------------------------------------------------ quick bar

    @Test
    fun `task target albums keep their stored order first in the quick bar`() {
        val ordered = TaskTargetAlbumPolicy.quickBarPaths(
            taskTargetPaths = listOf("/p/Anime", "/p/Trips", "/p/Wallpapers"),
            favoritePaths = setOf("/p/Fav"),
            sessionAddedPaths = listOf("/p/SessionAdd"),
            hiddenPaths = emptySet()
        )
        assertEquals(
            listOf("/p/Anime", "/p/Trips", "/p/Wallpapers", "/p/Fav", "/p/SessionAdd"),
            ordered
        )
    }

    @Test
    fun `a hidden task target album is removed from the quick bar`() {
        val ordered = TaskTargetAlbumPolicy.quickBarPaths(
            taskTargetPaths = listOf("/p/Anime", "/p/Trips"),
            favoritePaths = emptySet(),
            sessionAddedPaths = emptyList(),
            hiddenPaths = setOf("/p/Trips")
        )
        assertEquals(listOf("/p/Anime"), ordered)
    }

    @Test
    fun `favorites are not duplicated after the project targets`() {
        val ordered = TaskTargetAlbumPolicy.quickBarPaths(
            taskTargetPaths = listOf("/p/Anime"),
            favoritePaths = setOf("/p/Anime", "/p/Other"),
            sessionAddedPaths = listOf("/p/Other", "/p/Third"),
            hiddenPaths = emptySet()
        )
        assertEquals(listOf("/p/Anime", "/p/Other", "/p/Third"), ordered)
    }

    @Test
    fun `an empty project target list leaves only favorites and session additions`() {
        val ordered = TaskTargetAlbumPolicy.quickBarPaths(
            taskTargetPaths = emptyList(),
            favoritePaths = setOf("/p/Fav"),
            sessionAddedPaths = listOf("/p/New"),
            hiddenPaths = emptySet()
        )
        assertEquals(listOf("/p/Fav", "/p/New"), ordered)
    }

    @Test
    fun `display names fall back to the last path segment`() {
        assertEquals("Trips", TaskTargetAlbumPolicy.displayName("/storage/emulated/0/Pictures/Trips", null))
        assertEquals("Trips", TaskTargetAlbumPolicy.displayName("/storage/emulated/0/Pictures/Trips", "  "))
        assertEquals("Custom", TaskTargetAlbumPolicy.displayName("/storage/emulated/0/Pictures/Trips", "Custom"))
    }

    @Test
    fun `a target album path is normalized before comparison`() {
        assertEquals("/p/Anime", TaskTargetAlbumPolicy.normalizePath(" /p/Anime/ "))
        assertFalse(TaskTargetAlbumPolicy.normalizePath("/p/Anime/").endsWith("/"))
    }
}
