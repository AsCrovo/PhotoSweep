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

class TaskProgressReconcilerTest {

    @Test
    fun `stored counters pass through when they are already truthful`() {
        val counts = TaskProgressReconciler.reconcile(storedProcessed = 12, storedTotal = 40, decidedCount = 12)
        assertEquals(12, counts.processed)
        assertEquals(40, counts.total)
        assertEquals(0.3f, counts.fraction, 0.0001f)
    }

    @Test
    fun `progress lost after a kill is recovered from the state table`() {
        // The swipe happened but the row was never written: 7 photos are decided, the row still says 4.
        val counts = TaskProgressReconciler.reconcile(storedProcessed = 4, storedTotal = 40, decidedCount = 7)
        assertEquals(7, counts.processed)
    }

    @Test
    fun `photos organized before the task existed keep the bar from moving backwards`() {
        // 30 photos were organized before the task was created, so only 2 have a state row.
        val counts = TaskProgressReconciler.reconcile(storedProcessed = 30, storedTotal = 40, decidedCount = 2)
        assertEquals(30, counts.processed)
    }

    @Test
    fun `a shrinking album clamps the processed count to the new total`() {
        val counts = TaskProgressReconciler.reconcile(
            storedProcessed = 40,
            storedTotal = 40,
            decidedCount = 40,
            liveTotal = 25
        )
        assertEquals(25, counts.processed)
        assertEquals(25, counts.total)
        assertEquals(1f, counts.fraction, 0.0001f)
    }

    @Test
    fun `an empty album reports zero of zero without dividing by zero`() {
        val counts = TaskProgressReconciler.reconcile(storedProcessed = 8, storedTotal = 8, decidedCount = 8, liveTotal = 0)
        assertEquals(0, counts.processed)
        assertEquals(0, counts.total)
        assertEquals(0f, counts.fraction, 0.0001f)
    }

    @Test
    fun `liveTotal wins over the stored total`() {
        val counts = TaskProgressReconciler.reconcile(storedProcessed = 3, storedTotal = 10, decidedCount = 3, liveTotal = 12)
        assertEquals(12, counts.total)
        assertEquals(3, counts.processed)
    }

    @Test
    fun `negative garbage in the database is treated as zero`() {
        val counts = TaskProgressReconciler.reconcile(storedProcessed = -5, storedTotal = 10, decidedCount = -1)
        assertEquals(0, counts.processed)
        assertEquals(10, counts.total)
    }

    @Test
    fun `a write is only requested when the numbers actually moved`() {
        val same = TaskProgressReconciler.reconcile(storedProcessed = 5, storedTotal = 10, decidedCount = 5)
        assertFalse(TaskProgressReconciler.needsWrite(same, storedProcessed = 5, storedTotal = 10))

        val grown = TaskProgressReconciler.reconcile(storedProcessed = 5, storedTotal = 10, decidedCount = 8)
        assertTrue(TaskProgressReconciler.needsWrite(grown, storedProcessed = 5, storedTotal = 10))

        val shrunk = TaskProgressReconciler.reconcile(
            storedProcessed = 10,
            storedTotal = 10,
            decidedCount = 10,
            liveTotal = 7
        )
        assertTrue(TaskProgressReconciler.needsWrite(shrunk, storedProcessed = 10, storedTotal = 10))
    }
}
