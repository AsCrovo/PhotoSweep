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

class ProgressSourcePolicyTest {

    private val queue = listOf("/a/1.jpg", "/a/2.jpg", "/a/3.jpg", "/a/4.jpg")

    @Test
    fun `legacy paths speak in a taskless session`() {
        assertEquals(
            setOf("/a/1.jpg", "/a/2.jpg"),
            ProgressSourcePolicy.legacyPathsForMode(
                taskId = 0L,
                rememberProcessedMediaEnabled = true,
                legacyProcessedPaths = setOf("/a/1.jpg", "/a/2.jpg")
            )
        )
    }

    @Test
    fun `legacy paths are silent inside a task`() {
        assertTrue(
            ProgressSourcePolicy.legacyPathsForMode(
                taskId = 7L,
                rememberProcessedMediaEnabled = true,
                legacyProcessedPaths = setOf("/a/1.jpg", "/a/2.jpg")
            ).isEmpty()
        )
    }

    @Test
    fun `legacy paths are silent when remembering is off`() {
        assertTrue(
            ProgressSourcePolicy.legacyPathsForMode(
                taskId = 0L,
                rememberProcessedMediaEnabled = false,
                legacyProcessedPaths = setOf("/a/1.jpg")
            ).isEmpty()
        )
    }

    @Test
    fun `task mode never writes the legacy store`() {
        assertFalse(ProgressSourcePolicy.shouldWriteLegacyStore(7L, rememberProcessedMediaEnabled = true))
        assertTrue(ProgressSourcePolicy.shouldWriteLegacyStore(0L, rememberProcessedMediaEnabled = true))
        assertFalse(ProgressSourcePolicy.shouldWriteLegacyStore(0L, rememberProcessedMediaEnabled = false))
    }

    @Test
    fun `reset task starts at the first photo even when the global set still remembers everything`() {
        // The bug: task_media_state was cleared by the reset, but every path was still in the legacy
        // global set, so the swiper skipped the whole album and jumped to the pre-reset position.
        val index = ProgressSourcePolicy.firstUnprocessedIndex(
            mediaIds = queue,
            taskDecidedPaths = emptySet(),
            sessionProcessedPaths = emptySet(),
            pendingPaths = emptySet(),
            sessionSkippedPaths = emptySet(),
            legacyProcessedPaths = ProgressSourcePolicy.legacyPathsForMode(
                taskId = 7L,
                rememberProcessedMediaEnabled = true,
                legacyProcessedPaths = queue.toSet()
            )
        )

        assertEquals(0, index)
    }

    @Test
    fun `a task that really decided photos resumes after them`() {
        val index = ProgressSourcePolicy.firstUnprocessedIndex(
            mediaIds = queue,
            taskDecidedPaths = setOf("/a/1.jpg", "/a/2.jpg"),
            sessionProcessedPaths = emptySet(),
            pendingPaths = emptySet(),
            sessionSkippedPaths = emptySet(),
            legacyProcessedPaths = emptySet()
        )

        assertEquals(2, index)
    }

    @Test
    fun `pending changes and skipped photos are not shown again`() {
        val index = ProgressSourcePolicy.firstUnprocessedIndex(
            mediaIds = queue,
            taskDecidedPaths = setOf("/a/1.jpg"),
            sessionProcessedPaths = emptySet(),
            pendingPaths = setOf("/a/2.jpg"),
            sessionSkippedPaths = setOf("/a/3.jpg"),
            legacyProcessedPaths = emptySet()
        )

        assertEquals(3, index)
    }

    @Test
    fun `an exhausted queue reports minus one`() {
        assertEquals(
            -1,
            ProgressSourcePolicy.firstUnprocessedIndex(
                mediaIds = queue,
                taskDecidedPaths = queue.toSet(),
                sessionProcessedPaths = emptySet(),
                pendingPaths = emptySet(),
                sessionSkippedPaths = emptySet(),
                legacyProcessedPaths = emptySet()
            )
        )
    }
}
