package com.cleansweep.domain.mover

import com.cleansweep.data.db.entity.MediaDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan A-1: the write plan a settled batch produces.
 *
 * The bug this pins down is invisible until a process kill: a successful move changes the photo's
 * path, `task_media_states` is keyed by `(taskId, mediaPath)`, and a `PENDING_MOVE` row left on the
 * **old** path makes the recovery pass believe a file that no longer exists is still waiting to be
 * moved. The tests below assert that the old path is cleared and the final `MOVE` is written on the
 * new one - the "no ghost row" rule.
 */
class SettlementPersistencePolicyTest {

    private fun change(
        oldPath: String,
        kind: SettlementPersistencePolicy.Kind,
        newPath: String? = null,
        target: String? = null
    ) = SettlementPersistencePolicy.SettledChange(oldPath, kind, newPath, target)

    private fun writes(plan: SettlementPersistencePolicy.Plan) =
        plan.writes.associate { it.mediaPath to it.decision }

    // ----- keep -----

    @Test
    fun `a keep writes a final KEEP on the unchanged path`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(change("/p/a.jpg", SettlementPersistencePolicy.Kind.KEEP))
        )

        assertEquals(emptyList<String>(), plan.pathsToClear)
        assertEquals(mapOf("/p/a.jpg" to MediaDecision.KEEP), writes(plan))
    }

    @Test
    fun `a keep is never cleared`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(change("/p/a.jpg", SettlementPersistencePolicy.Kind.KEEP))
        )
        assertFalse("/p/a.jpg" in plan.pathsToClear)
    }

    // ----- delete -----

    @Test
    fun `a delete writes a final DELETE and clears nothing`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(change("/p/a.jpg", SettlementPersistencePolicy.Kind.DELETE))
        )

        assertEquals(emptyList<String>(), plan.pathsToClear)
        assertEquals(mapOf("/p/a.jpg" to MediaDecision.DELETE), writes(plan))
    }

    @Test
    fun `screenshot-and-delete writes a final DELETE on the original`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(change("/p/v.mp4", SettlementPersistencePolicy.Kind.CONVERT_AND_DELETE))
        )
        assertEquals(mapOf("/p/v.mp4" to MediaDecision.DELETE), writes(plan))
    }

    // ----- move: the ghost-row trap -----

    @Test
    fun `a move clears the old path and writes MOVE on the new one`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/Old/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Camera/a.jpg",
                    target = "/p/Camera"
                )
            )
        )

        // The old path must be gone: the file does not live there any more and a PENDING_MOVE row on
        // it is exactly the ghost that would be re-queued on the next launch.
        assertEquals(listOf("/p/Old/a.jpg"), plan.pathsToClear)
        assertEquals(1, plan.writes.size)
        val write = plan.writes.single()
        assertEquals("/p/Camera/a.jpg", write.mediaPath)
        assertEquals(MediaDecision.MOVE, write.decision)
        assertEquals("/p/Camera", write.targetBucketPath)
    }

    @Test
    fun `no pending row can survive on the old path of a settled move`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/Old/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Camera/a.jpg",
                    target = "/p/Camera"
                )
            )
        )

        // Reading the plan the way the ViewModel applies it (clear first, then write):
        val survivingRows = mutableMapOf("/p/Old/a.jpg" to MediaDecision.PENDING_MOVE)
        plan.pathsToClear.forEach { survivingRows.remove(it) }
        plan.writes.forEach { survivingRows[it.mediaPath] = it.decision }

        assertEquals(1, survivingRows.size)
        assertEquals(MediaDecision.MOVE, survivingRows["/p/Camera/a.jpg"])
        assertFalse("/p/Old/a.jpg" in survivingRows)
    }

    @Test
    fun `a move that reported no new path keeps its pending row rather than clearing it`() {
        // A settled move without a new item cannot be booked as done, but clearing the row and
        // writing nothing would erase the user's decision entirely. Leaving it is the honest answer.
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/Old/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = null,
                    target = "/p/Camera"
                )
            )
        )

        assertTrue(plan.pathsToClear.isEmpty())
        assertTrue(plan.writes.isEmpty())
    }

    @Test
    fun `a blank new path is treated as no new path`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/Old/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "   ",
                    target = "/p/Camera"
                )
            )
        )

        assertTrue(plan.pathsToClear.isEmpty())
        assertTrue(plan.writes.isEmpty())
    }

    // ----- screenshot conversion keeps the 1.2.0 degradation -----

    @Test
    fun `a converted video keeps a SKIP row so it comes back for review`() {
        // Deliberately unchanged: no schema field carries the frame timestamp, so a conversion is
        // not claimed final. It stays reviewable, exactly as before plan A-1.
        val plan = SettlementPersistencePolicy.plan(
            listOf(change("/p/v.mp4", SettlementPersistencePolicy.Kind.CONVERT))
        )

        assertEquals(mapOf("/p/v.mp4" to MediaDecision.SKIP), writes(plan))
        assertTrue(plan.pathsToClear.isEmpty())
    }

    // ----- collisions and touched paths -----

    @Test
    fun `a path that is both cleared and written is written, not cleared`() {
        // Defensive: writing after clearing is the contract, and clearing a path the plan also
        // writes would drop the final row and leave the photo unprocessed on the next launch.
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.DELETE
                ),
                change(
                    oldPath = "/p/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.KEEP
                )
            )
        )

        assertFalse("/p/a.jpg" in plan.pathsToClear)
        // Last write wins.
        assertEquals(mapOf("/p/a.jpg" to MediaDecision.KEEP), writes(plan))
    }

    @Test
    fun `touchedPaths covers both the cleared and the written paths`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change(
                    oldPath = "/p/Old/a.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Camera/a.jpg",
                    target = "/p/Camera"
                ),
                change("/p/b.jpg", SettlementPersistencePolicy.Kind.DELETE)
            )
        )

        assertEquals(
            setOf("/p/Old/a.jpg", "/p/Camera/a.jpg", "/p/b.jpg"),
            plan.touchedPaths
        )
    }

    @Test
    fun `an empty batch produces an empty plan`() {
        val plan = SettlementPersistencePolicy.plan(emptyList())
        assertTrue(plan.pathsToClear.isEmpty())
        assertTrue(plan.writes.isEmpty())
        assertTrue(plan.touchedPaths.isEmpty())
    }

    @Test
    fun `a mixed batch keeps one write per photo`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change("/p/1.jpg", SettlementPersistencePolicy.Kind.KEEP),
                change("/p/2.jpg", SettlementPersistencePolicy.Kind.DELETE),
                change(
                    oldPath = "/p/3.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Trips/3.jpg",
                    target = "/p/Trips"
                ),
                change("/p/v.mp4", SettlementPersistencePolicy.Kind.CONVERT)
            )
        )

        assertEquals(
            mapOf(
                "/p/1.jpg" to MediaDecision.KEEP,
                "/p/2.jpg" to MediaDecision.DELETE,
                "/p/Trips/3.jpg" to MediaDecision.MOVE,
                "/p/v.mp4" to MediaDecision.SKIP
            ),
            writes(plan)
        )
        assertEquals(listOf("/p/3.jpg"), plan.pathsToClear)
    }

    @Test
    fun `every written decision is one the state vocabulary knows`() {
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change("/p/1.jpg", SettlementPersistencePolicy.Kind.KEEP),
                change("/p/2.jpg", SettlementPersistencePolicy.Kind.DELETE),
                change(
                    oldPath = "/p/3.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Trips/3.jpg",
                    target = "/p/Trips"
                ),
                change("/p/v.mp4", SettlementPersistencePolicy.Kind.CONVERT)
            )
        )

        plan.writes.forEach { write ->
            assertTrue(
                "unknown decision ${write.decision}",
                write.decision in MediaDecision.ALL
            )
        }
    }

    @Test
    fun `a settled batch never writes a pending decision`() {
        // The whole point of the split: settleBatch is the only writer of *final* values.
        val plan = SettlementPersistencePolicy.plan(
            listOf(
                change("/p/1.jpg", SettlementPersistencePolicy.Kind.KEEP),
                change("/p/2.jpg", SettlementPersistencePolicy.Kind.DELETE),
                change(
                    oldPath = "/p/3.jpg",
                    kind = SettlementPersistencePolicy.Kind.MOVE,
                    newPath = "/p/Trips/3.jpg",
                    target = "/p/Trips"
                )
            )
        )

        plan.writes.forEach { write ->
            assertFalse(
                "${write.decision} must not be written by a settlement",
                MediaDecision.isPendingExecution(write.decision)
            )
        }
    }
}
