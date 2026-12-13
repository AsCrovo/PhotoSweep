package com.cleansweep.data.db.entity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan A-1: the state model a swipe is persisted with.
 *
 * These tests pin the distinction the whole fix rests on: a **queued** swipe
 * ([MediaDecision.PENDING_DELETE] / [MediaDecision.PENDING_MOVE]) is not a **finished** one
 * ([MediaDecision.DELETE] / [MediaDecision.MOVE]). Before it existed both wrote the same value, so a
 * task reopened after a process kill could not tell "the user asked for this" from "the photo is
 * gone" - and it filtered the unapplied photos out of the queue.
 */
class MediaDecisionTest {

    // ----- the persisted strings must never move -----

    @Test
    fun `the original decision strings are unchanged`() {
        // Rows written by 1.0.0 - 1.2.0 carry these by name; renaming one would orphan them.
        assertEquals("KEEP", MediaDecision.KEEP)
        assertEquals("DELETE", MediaDecision.DELETE)
        assertEquals("MOVE", MediaDecision.MOVE)
        assertEquals("SKIP", MediaDecision.SKIP)
        assertEquals("PENDING", MediaDecision.PENDING)
    }

    @Test
    fun `the two new pending decisions are added, not substituted`() {
        assertEquals("PENDING_DELETE", MediaDecision.PENDING_DELETE)
        assertEquals("PENDING_MOVE", MediaDecision.PENDING_MOVE)
        assertTrue(MediaDecision.ALL.containsAll(listOf("KEEP", "DELETE", "MOVE", "SKIP", "PENDING")))
        assertTrue(MediaDecision.ALL.contains(MediaDecision.PENDING_DELETE))
        assertTrue(MediaDecision.ALL.contains(MediaDecision.PENDING_MOVE))
        // No accidental collision between the two vocabularies.
        assertEquals(MediaDecision.ALL.size, MediaDecision.ALL.toSet().size)
    }

    // ----- isFinal: only the three genuinely finished decisions -----

    @Test
    fun `isFinal accepts exactly KEEP DELETE and MOVE`() {
        assertTrue(MediaDecision.isFinal(MediaDecision.KEEP))
        assertTrue(MediaDecision.isFinal(MediaDecision.DELETE))
        assertTrue(MediaDecision.isFinal(MediaDecision.MOVE))
    }

    @Test
    fun `isFinal rejects skip pending and the two pending-execution decisions`() {
        assertFalse(MediaDecision.isFinal(MediaDecision.SKIP))
        // PENDING is the absence of a decision (a fresh row / an externally added photo).
        assertFalse(MediaDecision.isFinal(MediaDecision.PENDING))
        // The regression that made unapplied swipes vanish from the queue.
        assertFalse(MediaDecision.isFinal(MediaDecision.PENDING_DELETE))
        assertFalse(MediaDecision.isFinal(MediaDecision.PENDING_MOVE))
    }

    @Test
    fun `isFinal rejects null empty and unknown strings`() {
        assertFalse(MediaDecision.isFinal(null))
        assertFalse(MediaDecision.isFinal(""))
        assertFalse(MediaDecision.isFinal("DELETED"))
        assertFalse(MediaDecision.isFinal("pending_delete"))
    }

    // ----- isPendingExecution: only the two queued swipes -----

    @Test
    fun `isPendingExecution accepts exactly PENDING_DELETE and PENDING_MOVE`() {
        assertTrue(MediaDecision.isPendingExecution(MediaDecision.PENDING_DELETE))
        assertTrue(MediaDecision.isPendingExecution(MediaDecision.PENDING_MOVE))
    }

    @Test
    fun `isPendingExecution rejects final skips and the empty state`() {
        assertFalse(MediaDecision.isPendingExecution(MediaDecision.KEEP))
        assertFalse(MediaDecision.isPendingExecution(MediaDecision.DELETE))
        assertFalse(MediaDecision.isPendingExecution(MediaDecision.MOVE))
        assertFalse(MediaDecision.isPendingExecution(MediaDecision.SKIP))
        assertFalse(MediaDecision.isPendingExecution(MediaDecision.PENDING))
        assertFalse(MediaDecision.isPendingExecution(null))
        assertFalse(MediaDecision.isPendingExecution(""))
    }

    @Test
    fun `no decision is both final and pending`() {
        // The two predicates partition the vocabulary; a value answering both would let a row be
        // counted as processed and re-queued at the same time.
        MediaDecision.ALL.forEach { decision ->
            assertFalse(
                "decision $decision is both final and pending",
                MediaDecision.isFinal(decision) && MediaDecision.isPendingExecution(decision)
            )
        }
    }

    // ----- the derived columns the callers rely on -----

    @Test
    fun `the entity mirrors both predicates`() {
        val pendingDelete = TaskMediaStateEntity(
            taskId = 1L,
            mediaPath = "/photos/a.jpg",
            decision = MediaDecision.PENDING_DELETE
        )
        assertFalse(pendingDelete.isFinalDecision)
        assertTrue(pendingDelete.isPendingExecutionDecision)

        val settledDelete = pendingDelete.copy(decision = MediaDecision.DELETE)
        assertTrue(settledDelete.isFinalDecision)
        assertFalse(settledDelete.isPendingExecutionDecision)
    }

    @Test
    fun `the shipped decision lists match the predicates`() {
        assertEquals(3, MediaDecision.FINAL_DECISIONS.size)
        MediaDecision.FINAL_DECISIONS.forEach { assertTrue(MediaDecision.isFinal(it)) }
        assertEquals(2, MediaDecision.PENDING_EXECUTION_DECISIONS.size)
        MediaDecision.PENDING_EXECUTION_DECISIONS.forEach {
            assertTrue(MediaDecision.isPendingExecution(it))
        }
        // The lists are what the DAO deletes by, so they must not overlap.
        assertTrue(
            MediaDecision.FINAL_DECISIONS.intersect(MediaDecision.PENDING_EXECUTION_DECISIONS.toSet()).isEmpty()
        )
    }

    @Test
    fun `a default row is neither final nor pending`() {
        val fresh = TaskMediaStateEntity(taskId = 1L, mediaPath = "/photos/a.jpg")
        assertEquals(MediaDecision.PENDING, fresh.decision)
        assertFalse(fresh.isFinalDecision)
        assertFalse(fresh.isPendingExecutionDecision)
    }
}
