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

import com.cleansweep.data.db.entity.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules behind "manage organize albums" (source albums / 待整理相册) for an existing project:
 *
 *  - adding skips albums the task already scans and rejects blank / non-directory paths;
 *  - removing refuses the last album, confirms when queued swipes still live in it, and only ever
 *    removes this task's own record;
 *  - adding an album with undecided photos promotes a completed task back to ACTIVE, while
 *    removing one never demotes a completed task (shrinking can only remove photos).
 */
class TaskSourceAlbumPolicyTest {

    private val trips = "/storage/emulated/0/Pictures/Trips"
    private val camera = "/storage/emulated/0/DCIM/Camera"
    private val anime = "/storage/emulated/0/Pictures/Anime"

    // ------------------------------------------------------------ adding

    @Test
    fun `a new album is added when it is not already part of the task`() {
        assertEquals(
            TaskSourceAlbumPolicy.AddOutcome.ADDED,
            TaskSourceAlbumPolicy.canAdd(emptyList(), anime)
        )
    }

    @Test
    fun `adding an album already scanned by the task is rejected as a duplicate`() {
        assertEquals(
            TaskSourceAlbumPolicy.AddOutcome.DUPLICATE,
            TaskSourceAlbumPolicy.canAdd(listOf(trips, camera), trips)
        )
    }

    @Test
    fun `trailing slashes and whitespace do not bypass duplicate detection`() {
        assertEquals(
            TaskSourceAlbumPolicy.AddOutcome.DUPLICATE,
            TaskSourceAlbumPolicy.canAdd(listOf("$trips/"), " $trips ")
        )
    }

    @Test
    fun `a blank path is rejected`() {
        assertEquals(
            TaskSourceAlbumPolicy.AddOutcome.INVALID_PATH,
            TaskSourceAlbumPolicy.canAdd(listOf(trips), "   ")
        )
    }

    @Test
    fun `a path that is not an existing directory is rejected`() {
        assertEquals(
            TaskSourceAlbumPolicy.AddOutcome.NOT_A_DIRECTORY,
            TaskSourceAlbumPolicy.canAdd(emptyList(), anime, isExistingDirectory = false)
        )
    }

    @Test
    fun `mergeAlbum appends only when the normalized album is new`() {
        assertEquals(listOf(trips, anime), TaskSourceAlbumPolicy.mergeAlbum(listOf(trips), anime))
        assertEquals(listOf(trips), TaskSourceAlbumPolicy.mergeAlbum(listOf(trips), "$trips/"))
        assertEquals(listOf(trips), TaskSourceAlbumPolicy.mergeAlbum(listOf(trips), "  "))
    }

    // ------------------------------------------------------------ removing: boundaries

    @Test
    fun `removing one of several albums without pending work is immediate`() {
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = listOf(trips, anime),
            targetPath = anime
        )
        assertEquals(TaskSourceAlbumPolicy.RemoveOutcome.REMOVED, decision.outcome)
        assertEquals(0, decision.pendingCount)
        assertTrue(decision.affectedPaths.isEmpty())
    }

    @Test
    fun `the last remaining album can never be removed`() {
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = listOf(trips),
            targetPath = trips,
            pendingMediaPaths = listOf("$trips/a.jpg")
        )
        assertEquals(TaskSourceAlbumPolicy.RemoveOutcome.LAST_ALBUM, decision.outcome)
        assertTrue(decision.affectedPaths.isEmpty())
    }

    @Test
    fun `the last album check also applies when paths differ only by trailing slash`() {
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = listOf("$trips/"),
            targetPath = trips
        )
        assertEquals(TaskSourceAlbumPolicy.RemoveOutcome.LAST_ALBUM, decision.outcome)
    }

    @Test
    fun `removing an album the task does not scan is rejected`() {
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = listOf(trips, camera),
            targetPath = anime
        )
        assertEquals(TaskSourceAlbumPolicy.RemoveOutcome.NOT_IN_TASK, decision.outcome)
    }

    @Test
    fun `a blank path removal is rejected`() {
        assertEquals(
            TaskSourceAlbumPolicy.RemoveOutcome.INVALID_PATH,
            TaskSourceAlbumPolicy.removalDecision(listOf(trips, camera), "  ").outcome
        )
    }

    @Test
    fun `removing an album with queued swipes asks for confirmation with the affected count`() {
        val decision = TaskSourceAlbumPolicy.removalDecision(
            currentAlbumPaths = listOf(trips, anime),
            targetPath = anime,
            pendingMediaPaths = listOf(
                "$anime/1.jpg",
                "$anime/2.jpg",
                "$trips/other.jpg"
            )
        )
        assertEquals(TaskSourceAlbumPolicy.RemoveOutcome.CONFIRM_REQUIRED, decision.outcome)
        assertEquals(2, decision.pendingCount)
        assertEquals(setOf("$anime/1.jpg", "$anime/2.jpg"), decision.affectedPaths)
    }

    @Test
    fun `an album never matches a sibling folder with the same prefix`() {
        // `/Pictures/Anime2026/...` is not inside `/Pictures/Anime`.
        assertFalse(TaskSourceAlbumPolicy.isUnderAlbum("/Pictures/Anime2026/1.jpg", "/Pictures/Anime"))
        assertTrue(TaskSourceAlbumPolicy.isUnderAlbum("$anime/1.jpg", "$anime/"))
    }

    @Test
    fun `pathsUnderAlbum keeps only direct children of the album`() {
        val paths = listOf("$anime/1.jpg", "$anime/nested/2.jpg", "/other/3.jpg")
        // Only the direct child is under the album; nested subfolders belong to their own bucket.
        assertEquals(setOf("$anime/1.jpg"), TaskSourceAlbumPolicy.pathsUnderAlbum(paths, anime))
    }

    @Test
    fun `removeAlbum drops the normalized album and keeps the others in order`() {
        assertEquals(
            listOf(trips, camera),
            TaskSourceAlbumPolicy.removeAlbum(listOf(trips, anime, camera), "$anime/")
        )
        assertEquals(
            listOf(trips, anime),
            TaskSourceAlbumPolicy.removeAlbum(listOf(trips, anime), "/not/there")
        )
    }

    // ------------------------------------------------------------ progress recompute

    @Test
    fun `adding an album with undecided photos promotes a completed task back to active`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg"), listOf("$anime/3.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg", "$trips/2.jpg"),
            pendingMediaPaths = emptyList()
        )
        assertEquals(TaskStatus.ACTIVE, update.status)
        assertEquals(3, update.totalCount)
        assertEquals(2, update.processedCount)
    }

    @Test
    fun `adding an album whose photos are all decided keeps the task completed`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg"), listOf("$anime/2.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg", "$anime/2.jpg")
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(2, update.processedCount)
        assertEquals(2, update.totalCount)
    }

    @Test
    fun `adding an empty album keeps a completed task completed and records the new total`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg"), emptyList()),
            finalDecidedPaths = listOf("$trips/1.jpg")
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(1, update.totalCount)
        assertEquals(1, update.processedCount)
    }

    @Test
    fun `an active task becomes completed once every photo in its scope is decided`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.ACTIVE,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg", "$trips/2.jpg")
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(2, update.processedCount)
    }

    @Test
    fun `pending swipes keep a task active and never get counted as processed`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg"),
            pendingMediaPaths = listOf("$trips/2.jpg")
        )
        assertEquals(TaskStatus.ACTIVE, update.status)
        assertEquals(1, update.processedCount)
        assertEquals(2, update.totalCount)
    }

    @Test
    fun `removing an album from a completed task keeps it completed`() {
        // The removed album contained the only undecided/extra photos, the rest are all decided.
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg"),
            preserveCompletedOnShrink = true
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(2, update.totalCount)
        assertEquals(2, update.processedCount)
    }

    @Test
    fun `removing an album shrinks the total and clamps a stale processed count`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.ACTIVE,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg", "$trips/2.jpg", "$anime/removed.jpg"),
            preserveCompletedOnShrink = true
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(2, update.totalCount)
        assertEquals(2, update.processedCount)
    }

    @Test
    fun `an archived task is never demoted or promoted by a scope change`() {
        val promoted = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.ARCHIVED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg", "$trips/2.jpg")),
            finalDecidedPaths = emptyList()
        )
        assertEquals(TaskStatus.ARCHIVED, promoted.status)

        val kept = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.ARCHIVED,
            albumMediaPaths = listOf(listOf("$trips/1.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg")
        )
        assertEquals(TaskStatus.ARCHIVED, kept.status)
    }

    @Test
    fun `an emptied scope keeps the stored status instead of inventing completion`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.COMPLETED,
            albumMediaPaths = emptyList(),
            finalDecidedPaths = emptyList()
        )
        assertEquals(TaskStatus.COMPLETED, update.status)
        assertEquals(0, update.totalCount)
        assertEquals(0, update.processedCount)
    }

    @Test
    fun `duplicate photo paths across albums are counted once`() {
        val update = TaskSourceAlbumPolicy.computeProgress(
            previousStatus = TaskStatus.ACTIVE,
            albumMediaPaths = listOf(listOf("$trips/1.jpg"), listOf("$trips/1.jpg")),
            finalDecidedPaths = listOf("$trips/1.jpg")
        )
        assertEquals(1, update.totalCount)
        assertEquals(1, update.processedCount)
        assertEquals(TaskStatus.COMPLETED, update.status)
    }

    @Test
    fun `pending decision strings are recognized as unapplied swipes`() {
        assertTrue(TaskSourceAlbumPolicy.isPendingExecution("PENDING_DELETE"))
        assertTrue(TaskSourceAlbumPolicy.isPendingExecution("PENDING_MOVE"))
        assertFalse(TaskSourceAlbumPolicy.isPendingExecution("DELETE"))
        assertFalse(TaskSourceAlbumPolicy.isPendingExecution("KEEP"))
    }
}
