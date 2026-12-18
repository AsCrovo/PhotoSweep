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

package com.cleansweep.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the mapping between the raw [QueueItemStatus] (pending/applied split) and the coarse
 * [QueueStatusFilter] buckets the jump sheet's status chips filter by.
 */
class QueueStatusFilterTest {

    @Test
    fun `null and explicit unprocessed both map to UNPROCESSED`() {
        assertEquals(QueueStatusFilter.UNPROCESSED, QueueStatusFilter.of(null))
        assertEquals(QueueStatusFilter.UNPROCESSED, QueueStatusFilter.of(QueueItemStatus.Unprocessed))
    }

    @Test
    fun `pending and applied keep both map to KEPT`() {
        assertEquals(QueueStatusFilter.KEPT, QueueStatusFilter.of(QueueItemStatus.PendingKeep))
        assertEquals(QueueStatusFilter.KEPT, QueueStatusFilter.of(QueueItemStatus.AppliedKeep))
    }

    @Test
    fun `pending and applied delete both map to DELETE`() {
        assertEquals(QueueStatusFilter.DELETE, QueueStatusFilter.of(QueueItemStatus.PendingDelete))
        assertEquals(QueueStatusFilter.DELETE, QueueStatusFilter.of(QueueItemStatus.AppliedDelete))
    }

    @Test
    fun `pending and applied move both map to MOVE`() {
        assertEquals(QueueStatusFilter.MOVE, QueueStatusFilter.of(QueueItemStatus.PendingMove("Camera")))
        assertEquals(QueueStatusFilter.MOVE, QueueStatusFilter.of(QueueItemStatus.AppliedMove("Camera")))
    }

    @Test
    fun `skipped maps to SKIPPED`() {
        assertEquals(QueueStatusFilter.SKIPPED, QueueStatusFilter.of(QueueItemStatus.Skipped))
    }

    @Test
    fun `matches accepts every concrete status of its bucket and rejects the others`() {
        val keptStatuses = listOf(QueueItemStatus.PendingKeep, QueueItemStatus.AppliedKeep)
        val deleteStatuses = listOf(QueueItemStatus.PendingDelete, QueueItemStatus.AppliedDelete)
        val moveStatuses = listOf(QueueItemStatus.PendingMove("A"), QueueItemStatus.AppliedMove("B"))

        assertTrue(keptStatuses.all { QueueStatusFilter.KEPT.matches(it) })
        assertTrue(deleteStatuses.all { QueueStatusFilter.DELETE.matches(it) })
        assertTrue(moveStatuses.all { QueueStatusFilter.MOVE.matches(it) })
        assertTrue(QueueStatusFilter.SKIPPED.matches(QueueItemStatus.Skipped))
        assertTrue(QueueStatusFilter.UNPROCESSED.matches(QueueItemStatus.Unprocessed))
        assertTrue(QueueStatusFilter.UNPROCESSED.matches(null))

        assertFalse(QueueStatusFilter.KEPT.matches(QueueItemStatus.PendingDelete))
        assertFalse(QueueStatusFilter.KEPT.matches(null))
        assertFalse(QueueStatusFilter.DELETE.matches(QueueItemStatus.AppliedKeep))
        assertFalse(QueueStatusFilter.MOVE.matches(QueueItemStatus.Skipped))
        assertFalse(QueueStatusFilter.SKIPPED.matches(QueueItemStatus.Unprocessed))
        assertFalse(QueueStatusFilter.UNPROCESSED.matches(QueueItemStatus.Skipped))
    }

    @Test
    fun `the enum covers exactly the five visible buckets`() {
        assertEquals(
            listOf(
                QueueStatusFilter.UNPROCESSED,
                QueueStatusFilter.KEPT,
                QueueStatusFilter.DELETE,
                QueueStatusFilter.MOVE,
                QueueStatusFilter.SKIPPED
            ),
            QueueStatusFilter.entries
        )
    }
}
