package com.cleansweep.domain.swiper

import com.cleansweep.data.db.entity.MediaDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan A-1: the decision a swipe is stored with.
 *
 * The regression, stated once: swiping a photo wrote the same `DELETE` / `MOVE` value that applying
 * the batch writes, so after a process kill the app could not tell "queued" from "done" and dropped
 * every unapplied photo. The table below is the fix, branch by branch.
 */
class SwipePersistencePolicyTest {

    private fun decision(action: SwipePersistencePolicy.Action, executed: Boolean = false) =
        SwipePersistencePolicy.decisionFor(action, executed)

    // ----- a swipe only queues an operation -----

    @Test
    fun `a queued delete is stored as PENDING_DELETE`() {
        assertEquals(
            MediaDecision.PENDING_DELETE,
            decision(SwipePersistencePolicy.Action.DELETE, executed = false)
        )
    }

    @Test
    fun `a queued move is stored as PENDING_MOVE`() {
        assertEquals(
            MediaDecision.PENDING_MOVE,
            decision(SwipePersistencePolicy.Action.MOVE, executed = false)
        )
    }

    @Test
    fun `a queued screenshot-and-delete is stored as PENDING_DELETE`() {
        // The destructive half is the part that must survive a kill.
        assertEquals(
            MediaDecision.PENDING_DELETE,
            decision(SwipePersistencePolicy.Action.SCREENSHOT_AND_DELETE, executed = false)
        )
    }

    @Test
    fun `no queued swipe is ever stored as a final decision`() {
        listOf(
            SwipePersistencePolicy.Action.DELETE,
            SwipePersistencePolicy.Action.MOVE,
            SwipePersistencePolicy.Action.SCREENSHOT,
            SwipePersistencePolicy.Action.SCREENSHOT_AND_DELETE
        ).forEach { action ->
            val stored = decision(action, executed = false)
            assertFalse(
                "$action was stored as final ($stored) while only queued",
                MediaDecision.isFinal(stored)
            )
        }
    }

    // ----- keep has no disk side effect, so it is final at once -----

    @Test
    fun `a keep is stored as a final KEEP whether queued or executed`() {
        assertEquals(MediaDecision.KEEP, decision(SwipePersistencePolicy.Action.KEEP, executed = false))
        assertEquals(MediaDecision.KEEP, decision(SwipePersistencePolicy.Action.KEEP, executed = true))
        assertTrue(MediaDecision.isFinal(decision(SwipePersistencePolicy.Action.KEEP, executed = false)))
    }

    // ----- settling the batch writes the real value -----

    @Test
    fun `an executed delete is stored as a final DELETE`() {
        assertEquals(MediaDecision.DELETE, decision(SwipePersistencePolicy.Action.DELETE, executed = true))
        assertTrue(MediaDecision.isFinal(decision(SwipePersistencePolicy.Action.DELETE, executed = true)))
    }

    @Test
    fun `an executed move is stored as a final MOVE`() {
        assertEquals(MediaDecision.MOVE, decision(SwipePersistencePolicy.Action.MOVE, executed = true))
        assertTrue(MediaDecision.isFinal(decision(SwipePersistencePolicy.Action.MOVE, executed = true)))
    }

    @Test
    fun `an executed screenshot-and-delete is stored as a final DELETE`() {
        assertEquals(
            MediaDecision.DELETE,
            decision(SwipePersistencePolicy.Action.SCREENSHOT_AND_DELETE, executed = true)
        )
    }

    // ----- the screenshot degradation is kept on purpose -----

    @Test
    fun `a screenshot is stored as SKIP so it comes back for review`() {
        // No schema field carries the frame timestamp, so a conversion must not be claimed done.
        assertEquals(MediaDecision.SKIP, decision(SwipePersistencePolicy.Action.SCREENSHOT, executed = false))
        assertEquals(MediaDecision.SKIP, decision(SwipePersistencePolicy.Action.SCREENSHOT, executed = true))
        assertFalse(MediaDecision.isFinal(decision(SwipePersistencePolicy.Action.SCREENSHOT, executed = true)))
        assertFalse(
            MediaDecision.isPendingExecution(decision(SwipePersistencePolicy.Action.SCREENSHOT))
        )
    }

    // ----- what may enter the "already final" mirror -----

    @Test
    fun `only final decisions count as final`() {
        assertTrue(SwipePersistencePolicy.countsAsFinal(MediaDecision.KEEP))
        assertTrue(SwipePersistencePolicy.countsAsFinal(MediaDecision.DELETE))
        assertTrue(SwipePersistencePolicy.countsAsFinal(MediaDecision.MOVE))
        assertFalse(SwipePersistencePolicy.countsAsFinal(MediaDecision.PENDING_DELETE))
        assertFalse(SwipePersistencePolicy.countsAsFinal(MediaDecision.PENDING_MOVE))
        assertFalse(SwipePersistencePolicy.countsAsFinal(MediaDecision.SKIP))
    }

    @Test
    fun `a queued delete never enters the final mirror`() {
        val stored = decision(SwipePersistencePolicy.Action.DELETE, executed = false)
        assertFalse(SwipePersistencePolicy.countsAsFinal(stored))
    }

    // ----- the whole table, in one place -----

    @Test
    fun `every queued action maps onto a decision the state vocabulary knows`() {
        SwipePersistencePolicy.Action.entries.forEach { action ->
            listOf(false, true).forEach { executed ->
                val stored = decision(action, executed)
                assertTrue(
                    "$action(executed=$executed) produced an unknown decision $stored",
                    stored in MediaDecision.ALL
                )
            }
        }
    }

    @Test
    fun `a final decision is only ever produced by an executed operation or a keep`() {
        SwipePersistencePolicy.Action.entries.forEach { action ->
            val queued = decision(action, executed = false)
            if (MediaDecision.isFinal(queued)) {
                // The only legal "final while queued" case is a keep: it has no disk side effect.
                assertEquals(SwipePersistencePolicy.Action.KEEP, action)
            }
        }
    }
}
