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

package com.cleansweep.domain.sync

import com.cleansweep.data.repository.ExternalNewMediaStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the reconciliation rules of [TaskQueueSyncEngine].
 *
 * Every case here is a scenario the swiper can actually hit while the user is mid-swipe and another
 * app writes to the same albums, so the queue, the pointer and the counters are asserted together.
 */
class TaskQueueSyncEngineTest {

    /** Minimal stand-in for MediaItem: the engine only needs the path. */
    private data class FakeMedia(override val mediaPath: String) : SyncedMedia

    private fun media(vararg names: String): List<FakeMedia> = names.map { FakeMedia(it) }

    private fun paths(vararg names: String): List<String> = names.toList()

    private fun queueOf(queue: List<FakeMedia>): List<String> = queue.map { it.mediaPath }

    // ----- External removals -----

    @Test
    fun `photo removed before the pointer keeps the current photo`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c", "d"),
                currentIndex = 2,
                anchorMediaPath = "c",
                latestMedia = media("b", "c", "d")
            )
        )

        assertEquals(paths("b", "c", "d"), queueOf(result.queue))
        assertEquals(1, result.currentIndex)
        assertEquals("c", result.currentItem?.mediaPath)
        assertEquals(paths("a"), result.removedPaths)
        assertEquals(3, result.totalCount)
        assertTrue(result.hasQueueChanges)
    }

    @Test
    fun `photo removed at the pointer advances to the next one`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c", "d"),
                currentIndex = 1,
                anchorMediaPath = "b",
                latestMedia = media("a", "c", "d")
            )
        )

        assertEquals(paths("a", "c", "d"), queueOf(result.queue))
        assertEquals(1, result.currentIndex)
        assertEquals("c", result.currentItem?.mediaPath)
        assertEquals(paths("b"), result.removedPaths)
    }

    @Test
    fun `photo removed at the tail falls back to the previous one`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c"),
                currentIndex = 2,
                anchorMediaPath = "c",
                latestMedia = media("a", "b")
            )
        )

        assertEquals(paths("a", "b"), queueOf(result.queue))
        assertEquals(1, result.currentIndex)
        assertEquals("b", result.currentItem?.mediaPath)
        assertEquals(paths("c"), result.removedPaths)
    }

    @Test
    fun `photo removed after the pointer never moves it`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c", "d"),
                currentIndex = 1,
                anchorMediaPath = "b",
                latestMedia = media("a", "b", "c")
            )
        )

        assertEquals(paths("a", "b", "c"), queueOf(result.queue))
        assertEquals(1, result.currentIndex)
        assertEquals("b", result.currentItem?.mediaPath)
        assertEquals(paths("d"), result.removedPaths)
    }

    @Test
    fun `external removal also drops the pending decision on that photo`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c"),
                currentIndex = 0,
                anchorMediaPath = "a",
                // The user already swiped "b" away before another app deleted it.
                pendingChangePaths = paths("b"),
                knownMediaPaths = paths("b"),
                latestMedia = media("a", "c")
            )
        )

        assertEquals(paths("a", "c"), queueOf(result.queue))
        assertEquals(paths("b"), result.removedPaths)
        // Only photos still in the queue can be counted, so the deleted one no longer contributes.
        assertEquals(0, result.processedCount)
    }

    @Test
    fun `emptying the album completes the queue`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 0,
                anchorMediaPath = "a",
                latestMedia = emptyList()
            )
        )

        assertTrue(result.queue.isEmpty())
        assertTrue(result.isQueueEmpty)
        assertNull(result.currentItem)
        assertEquals(0, result.currentIndex)
        assertEquals(paths("a", "b"), result.removedPaths)
        assertEquals(0, result.totalCount)
    }

    @Test
    fun `nothing changes when the album matches the queue`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 1,
                anchorMediaPath = "b",
                latestMedia = media("a", "b")
            )
        )

        assertFalse(result.hasQueueChanges)
        assertFalse(result.hasStagedNewMedia)
        assertEquals(1, result.currentIndex)
    }

    // ----- External additions: AUTO_APPEND -----

    @Test
    fun `auto append puts the new photos at the tail and keeps the pointer`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 1,
                anchorMediaPath = "b",
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "b", "fresh1", "fresh2")
            )
        )

        assertEquals(paths("a", "b", "fresh1", "fresh2"), queueOf(result.queue))
        assertEquals(1, result.currentIndex)
        assertEquals("b", result.currentItem?.mediaPath)
        assertEquals(paths("fresh1", "fresh2"), result.appendedPaths)
        assertTrue(result.pendingExternalNewMedia.isEmpty())
        assertEquals(4, result.totalCount)
    }

    @Test
    fun `auto append ignores photos this task already handled`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a"),
                currentIndex = 0,
                anchorMediaPath = "a",
                knownMediaPaths = paths("handled"),
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "handled")
            )
        )

        assertTrue(result.appendedPaths.isEmpty())
        assertEquals(paths("a"), queueOf(result.queue))
    }

    @Test
    fun `auto append counts handled photos as processed`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 1,
                anchorMediaPath = "b",
                pendingChangePaths = paths("a"),
                knownMediaPaths = paths("a"),
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "b", "fresh")
            )
        )

        assertEquals(paths("a", "b", "fresh"), queueOf(result.queue))
        assertEquals(1, result.processedCount)
    }

    // ----- External additions: PROMPT_MANUAL -----

    @Test
    fun `manual strategy stages the new photos without touching the queue`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 0,
                anchorMediaPath = "a",
                strategy = ExternalNewMediaStrategy.PROMPT_MANUAL,
                latestMedia = media("a", "b", "fresh")
            )
        )

        assertEquals(paths("a", "b"), queueOf(result.queue))
        assertEquals(0, result.currentIndex)
        assertEquals(listOf("fresh"), result.pendingExternalNewMedia.map { it.mediaPath })
        assertTrue(result.hasStagedNewMedia)
        assertFalse(result.hasQueueChanges)
    }

    @Test
    fun `accepting the staged photos appends them and clears the banner`() {
        val input = QueueSyncInput(
            currentQueue = media("a", "b"),
            currentIndex = 0,
            anchorMediaPath = "a",
            strategy = ExternalNewMediaStrategy.PROMPT_MANUAL,
            latestMedia = media("a", "b", "fresh")
        )

        val staged = TaskQueueSyncEngine.sync(input)
        val accepted = TaskQueueSyncEngine.sync(
            input.copy(acceptedExternalPaths = staged.pendingExternalNewMedia.map { it.mediaPath })
        )

        assertEquals(paths("a", "b", "fresh"), queueOf(accepted.queue))
        assertEquals(paths("fresh"), accepted.appendedPaths)
        assertTrue(accepted.pendingExternalNewMedia.isEmpty())
        assertEquals(0, accepted.currentIndex)
        assertEquals("a", accepted.currentItem?.mediaPath)
    }

    // ----- Combination -----

    @Test
    fun `a deletion and an addition in the same pass both apply`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b", "c"),
                currentIndex = 1,
                anchorMediaPath = "b",
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "c", "fresh")
            )
        )

        assertEquals(paths("a", "c", "fresh"), queueOf(result.queue))
        assertEquals(paths("b"), result.removedPaths)
        assertEquals(paths("fresh"), result.appendedPaths)
        assertEquals(1, result.currentIndex)
        assertEquals("c", result.currentItem?.mediaPath)
    }

    @Test
    fun `an empty queue adopts the whole album from the head`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = emptyList(),
                currentIndex = 0,
                anchorMediaPath = null,
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "b")
            )
        )

        assertEquals(paths("a", "b"), queueOf(result.queue))
        assertEquals(0, result.currentIndex)
        assertEquals("a", result.currentItem?.mediaPath)
        assertEquals(2, result.totalCount)
    }

    // ----- NEW-flag bookkeeping -----

    @Test
    fun `new flags accumulate across passes and survive re-entry`() {
        val firstPass = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a"),
                currentIndex = 0,
                anchorMediaPath = "a",
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "fresh1")
            )
        )
        val persisted = TaskQueueSyncEngine.newExternalPathsToPersist(
            alreadyPersisted = emptySet(),
            appendedPaths = firstPass.appendedPaths
        )
        assertEquals(setOf("fresh1"), persisted)

        // Re-entering the task rebuilds the queue from the album and restores the stored flags.
        val secondPass = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "fresh1"),
                currentIndex = 0,
                anchorMediaPath = "a",
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "fresh1", "fresh2")
            )
        )
        val restored = TaskQueueSyncEngine.newExternalPathsToPersist(
            alreadyPersisted = persisted,
            appendedPaths = secondPass.appendedPaths
        )

        assertEquals(setOf("fresh1", "fresh2"), restored)
    }

    @Test
    fun `new flags are dropped once the photo leaves the queue`() {
        val retained = TaskQueueSyncEngine.retainNewExternalFlags(
            persistedPaths = paths("fresh1", "gone"),
            queuePaths = paths("a", "fresh1")
        )

        assertEquals(setOf("fresh1"), retained)
    }

    @Test
    fun `the badge stays while a decision on a new photo is still pending`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "fresh"),
                currentIndex = 1,
                anchorMediaPath = "fresh",
                // Swiped but not committed yet: the photo is not processed until the batch lands.
                pendingChangePaths = paths("fresh"),
                knownMediaPaths = paths("fresh"),
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a", "fresh")
            )
        )
        val flags = TaskQueueSyncEngine.retainNewExternalFlags(
            persistedPaths = paths("fresh"),
            queuePaths = result.queue.map { it.mediaPath }
        )

        assertEquals(setOf("fresh"), flags)
        assertEquals(1, result.processedCount)
    }

    @Test
    fun `the badge is gone once the new photo left the queue`() {
        // Committing the batch removes the photo from the album, so it disappears from the queue.
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "fresh"),
                currentIndex = 0,
                anchorMediaPath = "a",
                knownMediaPaths = paths("fresh"),
                strategy = ExternalNewMediaStrategy.AUTO_APPEND,
                latestMedia = media("a")
            )
        )
        val flags = TaskQueueSyncEngine.retainNewExternalFlags(
            persistedPaths = paths("fresh"),
            queuePaths = result.queue.map { it.mediaPath }
        )

        assertTrue(flags.isEmpty())
        assertEquals(paths("fresh"), result.removedPaths)
    }

    @Test
    fun `index is clamped when the stored pointer is out of range`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a", "b"),
                currentIndex = 99,
                anchorMediaPath = "b",
                latestMedia = media("a", "b")
            )
        )

        assertEquals(1, result.currentIndex)
        assertEquals("b", result.currentItem?.mediaPath)
    }

    @Test
    fun `anchor falls back to the last surviving photo when nothing is showing`() {
        val result = TaskQueueSyncEngine.sync(
            QueueSyncInput(
                currentQueue = media("a"),
                currentIndex = 0,
                anchorMediaPath = "a",
                latestMedia = emptyList()
            )
        )

        assertEquals("a", result.anchorMediaPath)
    }
}
