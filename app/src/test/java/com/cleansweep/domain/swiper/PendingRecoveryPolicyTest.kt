package com.cleansweep.domain.swiper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan A-1: rebuilding the unapplied batch from the task's own rows.
 *
 * Every branch here is a scenario the bug report named: a photo swiped and never applied, a photo
 * killed mid-batch, a `SavedStateHandle` copy of the same batch, a photo deleted by another app while
 * the process was dead, and a move whose destination folder was deleted. All of them used to either
 * lose the user's work or resurrect it as a row that could never be applied.
 */
class PendingRecoveryPolicyTest {

    private fun state(
        path: String,
        decision: String,
        target: String? = null,
        updatedAt: Long = 0L
    ) = PendingRecoveryPolicy.StoredState(path, decision, target, updatedAt)

    private fun memory(
        path: String,
        kind: PendingRecoveryPolicy.Kind,
        target: String? = null,
        timestamp: Long = 0L
    ) = PendingRecoveryPolicy.ExistingChange(path, kind, target, timestamp)

    // ----- what counts as recovery material -----

    @Test
    fun `only the two pending-execution decisions are recoverable`() {
        assertTrue(PendingRecoveryPolicy.isRecoverable("PENDING_DELETE"))
        assertTrue(PendingRecoveryPolicy.isRecoverable("PENDING_MOVE"))
    }

    @Test
    fun `final skips and the empty state are not recovery material`() {
        assertFalse(PendingRecoveryPolicy.isRecoverable("KEEP"))
        assertFalse(PendingRecoveryPolicy.isRecoverable("DELETE"))
        assertFalse(PendingRecoveryPolicy.isRecoverable("MOVE"))
        assertFalse(PendingRecoveryPolicy.isRecoverable("SKIP"))
        assertFalse(PendingRecoveryPolicy.isRecoverable("PENDING"))
        assertFalse(PendingRecoveryPolicy.isRecoverable(null))
    }

    @Test
    fun `the policy strings match MediaDecision`() {
        // Duplicated on purpose to keep the domain file free of the Room layer; a drift here would
        // silently stop recovery from ever matching a row.
        assertEquals(
            com.cleansweep.data.db.entity.MediaDecision.PENDING_DELETE,
            PendingRecoveryPolicy.PENDING_DELETE_DECISION
        )
        assertEquals(
            com.cleansweep.data.db.entity.MediaDecision.PENDING_MOVE,
            PendingRecoveryPolicy.PENDING_MOVE_DECISION
        )
    }

    // ----- basic recovery -----

    @Test
    fun `a pending delete is restored as a delete`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_DELETE", updatedAt = 100L))
        )

        assertEquals(1, result.recovered.size)
        val candidate = result.recovered.single()
        assertEquals("/p/a.jpg", candidate.mediaPath)
        assertEquals(PendingRecoveryPolicy.Kind.DELETE, candidate.kind)
        assertEquals(100L, candidate.timestamp)
        assertFalse(candidate.fromMemory)
        assertEquals(1, result.pendingDeleteCount)
        assertEquals(0, result.pendingMoveCount)
        assertTrue(result.pathsToClear.isEmpty())
    }

    @Test
    fun `a pending move is restored with its target album`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "/p/Camera", updatedAt = 100L)),
            moveTargetIsDirectory = { it == "/p/Camera" }
        )

        val candidate = result.recovered.single()
        assertEquals(PendingRecoveryPolicy.Kind.MOVE, candidate.kind)
        assertEquals("/p/Camera", candidate.targetFolderPath)
        assertEquals(1, result.pendingMoveCount)
        assertTrue(result.pathsToClear.isEmpty())
    }

    @Test
    fun `keep skip pending and final rows are never recovered`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/keep.jpg", "KEEP", updatedAt = 1L),
                state("/p/skip.jpg", "SKIP", updatedAt = 2L),
                state("/p/pending.jpg", "PENDING", updatedAt = 3L),
                state("/p/deleted.jpg", "DELETE", updatedAt = 4L),
                state("/p/moved.jpg", "MOVE", target = "/p/Camera", updatedAt = 5L)
            )
        )

        assertTrue(result.recovered.isEmpty())
        assertTrue(result.orphanPaths.isEmpty())
        assertTrue(result.missingMoveTargetPaths.isEmpty())
    }

    // ----- ordering -----

    @Test
    fun `recovered rows are ordered by updatedAt ascending like the swipes were made`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/c.jpg", "PENDING_DELETE", updatedAt = 300L),
                state("/p/a.jpg", "PENDING_DELETE", updatedAt = 100L),
                state("/p/b.jpg", "PENDING_DELETE", updatedAt = 200L)
            )
        )

        assertEquals(
            listOf("/p/a.jpg", "/p/b.jpg", "/p/c.jpg"),
            result.recovered.map { it.mediaPath }
        )
        // Undo (maxByOrNull { timestamp }) therefore walks the newest swipe first.
        assertEquals("/p/c.jpg", result.recovered.maxByOrNull { it.timestamp }?.mediaPath)
    }

    @Test
    fun `rows without an updatedAt get strictly increasing synthetic timestamps`() {
        // Rows written by a build that never set `updatedAt` all carry 0. Restoring them with the
        // same timestamp would make "undo last" pick an arbitrary one of them.
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/a.jpg", "PENDING_DELETE", updatedAt = 0L),
                state("/p/b.jpg", "PENDING_DELETE", updatedAt = 0L),
                state("/p/c.jpg", "PENDING_DELETE", updatedAt = 0L)
            ),
            fallbackTimestampBase = 1_000L
        )

        val timestamps = result.recovered.map { it.timestamp }
        assertEquals(listOf(1_001L, 1_002L, 1_003L), timestamps)
        assertEquals(timestamps.size, timestamps.toSet().size)
    }

    @Test
    fun `a real updatedAt survives and timestampless rows sort below it`() {
        // Rows with no `updatedAt` sort to the front of the swipe order (they are the oldest), so
        // their synthetic timestamps have to sit *below* every real one - otherwise "undo last" would
        // undo an ancient row instead of the newest swipe.
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/a.jpg", "PENDING_DELETE", updatedAt = 0L),
                state("/p/b.jpg", "PENDING_DELETE", updatedAt = 5_000L),
                state("/p/c.jpg", "PENDING_DELETE", updatedAt = 0L)
            ),
            fallbackTimestampBase = 1_000L
        )

        val byPath = result.recovered.associateBy { it.mediaPath }
        assertEquals(5_000L, byPath.getValue("/p/b.jpg").timestamp)
        assertTrue(byPath.getValue("/p/a.jpg").timestamp < 5_000L)
        assertTrue(byPath.getValue("/p/c.jpg").timestamp < 5_000L)
        // No two rows share a timestamp, so undo always has a strict order.
        assertEquals(3, result.recovered.map { it.timestamp }.toSet().size)
        // The newest swipe is the one with a real updatedAt here.
        assertEquals("/p/b.jpg", result.recovered.maxByOrNull { it.timestamp }?.mediaPath)
    }

    // ----- merging with the in-memory batch -----

    @Test
    fun `a path already in memory is not queued twice`() {
        // A process killed by the low-memory killer: `SavedStateHandle` survived *and* the rows are
        // still there. The photo must appear exactly once.
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_DELETE", updatedAt = 100L)),
            existing = listOf(
                memory("/p/a.jpg", PendingRecoveryPolicy.Kind.DELETE, timestamp = 42L)
            )
        )

        assertEquals(1, result.recovered.size)
        val candidate = result.recovered.single()
        assertTrue(candidate.fromMemory)
        // The memory entry wins: it keeps the precise timestamp the user actually swiped at.
        assertEquals(42L, candidate.timestamp)
    }

    @Test
    fun `the in-memory entry wins because it carries the richer payload`() {
        // A screenshot conversion cannot be rebuilt from a decision string (no stored frame
        // timestamp), so the memory copy has to survive verbatim.
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/v.mp4", "PENDING_DELETE", updatedAt = 100L)),
            existing = listOf(
                memory("/p/v.mp4", PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE, timestamp = 7L)
            )
        )

        assertEquals(PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE, result.recovered.single().kind)
    }

    @Test
    fun `memory entries keep their order and recovered rows follow them`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/room1.jpg", "PENDING_DELETE", updatedAt = 10L),
                state("/p/room2.jpg", "PENDING_MOVE", target = "/p/Camera", updatedAt = 20L)
            ),
            existing = listOf(
                memory("/p/mem1.jpg", PendingRecoveryPolicy.Kind.KEEP, timestamp = 1L),
                memory("/p/mem2.jpg", PendingRecoveryPolicy.Kind.DELETE, timestamp = 2L)
            ),
            moveTargetIsDirectory = { true }
        )

        assertEquals(
            listOf("/p/mem1.jpg", "/p/mem2.jpg", "/p/room1.jpg", "/p/room2.jpg"),
            result.recovered.map { it.mediaPath }
        )
        assertEquals(listOf(true, true, false, false), result.recovered.map { it.fromMemory })
    }

    @Test
    fun `an empty state list keeps the in-memory batch untouched`() {
        val result = PendingRecoveryPolicy.recover(
            states = emptyList(),
            existing = listOf(memory("/p/a.jpg", PendingRecoveryPolicy.Kind.DELETE, timestamp = 5L))
        )

        assertEquals(1, result.recovered.size)
        assertEquals(5L, result.recovered.single().timestamp)
    }

    // ----- a photo that disappeared while the process was dead -----

    @Test
    fun `a pending delete whose photo is gone becomes an orphan to clean up`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/gone.jpg", "PENDING_DELETE", updatedAt = 1L),
                state("/p/alive.jpg", "PENDING_DELETE", updatedAt = 2L)
            ),
            sourceExists = { it == "/p/alive.jpg" }
        )

        assertEquals(listOf("/p/alive.jpg"), result.recovered.map { it.mediaPath })
        assertEquals(listOf("/p/gone.jpg"), result.orphanPaths)
        assertEquals(1, result.missingSourceCount)
        // The row has to be deleted, otherwise recovery would trip over it on every launch.
        assertEquals(listOf("/p/gone.jpg"), result.pathsToClear)
    }

    @Test
    fun `a pending move whose photo is gone is an orphan, not a move`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/gone.jpg", "PENDING_MOVE", target = "/p/Camera", updatedAt = 1L)),
            sourceExists = { false },
            moveTargetIsDirectory = { true }
        )

        assertTrue(result.recovered.isEmpty())
        assertEquals(listOf("/p/gone.jpg"), result.orphanPaths)
        assertTrue(result.missingMoveTargetPaths.isEmpty())
    }

    @Test
    fun `a photo deleted by another app is never re-queued as a phantom row`() {
        // The exact "row the user can never act on" the fix has to avoid: the pending batch would
        // show a card whose file cannot be applied.
        val result = PendingRecoveryPolicy.recover(
            states = (1..4).map { state("/p/$it.jpg", "PENDING_DELETE", updatedAt = it.toLong()) },
            sourceExists = { false }
        )

        assertTrue(result.recovered.isEmpty())
        assertEquals(4, result.orphanPaths.size)
        assertEquals(4, result.missingSourceCount)
    }

    // ----- a move destination that disappeared -----

    @Test
    fun `a pending move whose target album is gone is sent back to the queue`() {
        // Re-queuing this would let the apply pipeline recreate, via mkdirs / RELATIVE_PATH, a folder
        // the user deleted on purpose. That is the silent-resurrection bug being prevented here.
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "/p/Deleted", updatedAt = 1L)),
            moveTargetIsDirectory = { false }
        )

        assertTrue(result.recovered.isEmpty())
        assertEquals(listOf("/p/a.jpg"), result.missingMoveTargetPaths)
        assertEquals(1, result.missingMoveTargetCount)
        assertEquals(listOf("/p/a.jpg"), result.pathsToClear)
        assertTrue(result.orphanPaths.isEmpty())
    }

    @Test
    fun `a pending move with no target at all is treated as a missing target`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = null, updatedAt = 1L)),
            moveTargetIsDirectory = { true }
        )

        assertEquals(1, result.missingMoveTargetCount)
    }

    @Test
    fun `a pending move with a blank target is treated as a missing target`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "   ", updatedAt = 1L)),
            moveTargetIsDirectory = { true }
        )

        assertEquals(1, result.missingMoveTargetCount)
    }

    @Test
    fun `a valid target album is preserved`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "/p/Camera", updatedAt = 1L)),
            moveTargetIsDirectory = { it == "/p/Camera" }
        )

        assertEquals(PendingRecoveryPolicy.Kind.MOVE, result.recovered.single().kind)
        assertEquals("/p/Camera", result.recovered.single().targetFolderPath)
        assertEquals(0, result.missingMoveTargetCount)
    }

    @Test
    fun `a delete is never checked against a move target`() {
        // The move-target predicate must not be consulted for deletes: a delete has no destination.
        var asked = false
        val result = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_DELETE", target = "/p/Irrelevant", updatedAt = 1L)),
            moveTargetIsDirectory = { asked = true; false }
        )

        assertFalse(asked)
        assertEquals(1, result.recovered.size)
    }

    @Test
    fun `missing sources and missing move targets are counted separately`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/alive.jpg", "PENDING_DELETE", updatedAt = 1L),
                state("/p/gone.jpg", "PENDING_DELETE", updatedAt = 2L),
                state("/p/moved.jpg", "PENDING_MOVE", target = "/p/Nope", updatedAt = 3L)
            ),
            sourceExists = { it != "/p/gone.jpg" },
            moveTargetIsDirectory = { false }
        )

        assertEquals(listOf("/p/alive.jpg"), result.recovered.map { it.mediaPath })
        assertEquals(1, result.missingSourceCount)
        assertEquals(1, result.missingMoveTargetCount)
        assertEquals(listOf("/p/gone.jpg"), result.orphanPaths)
        assertEquals(listOf("/p/moved.jpg"), result.missingMoveTargetPaths)
        assertEquals(2, result.pathsToClear.size)
    }

    // ----- banner decision -----

    @Test
    fun `the banner is raised for deletes and moves`() {
        val withDelete = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_DELETE", updatedAt = 1L))
        )
        assertTrue(PendingRecoveryPolicy.needsConfirmation(withDelete))

        val withMove = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "/p/C", updatedAt = 1L))
        )
        assertTrue(PendingRecoveryPolicy.needsConfirmation(withMove))
    }

    @Test
    fun `nothing to report when the state table holds no queued swipe`() {
        val empty = PendingRecoveryPolicy.recover(states = emptyList())
        assertFalse(empty.hasAnythingToReport)
        assertFalse(PendingRecoveryPolicy.needsConfirmation(empty))
        assertEquals(0, empty.pendingDeleteCount)
        assertEquals(0, empty.pendingMoveCount)
    }

    @Test
    fun `a discarded move target alone still counts as something to report`() {
        val onlyMissingTarget = PendingRecoveryPolicy.recover(
            states = listOf(state("/p/a.jpg", "PENDING_MOVE", target = "/p/Gone", updatedAt = 1L)),
            moveTargetIsDirectory = { false }
        )
        assertTrue(onlyMissingTarget.hasAnythingToReport)
        // Nothing is left to confirm - only the explanation remains, and the strip shows it alone.
        assertFalse(PendingRecoveryPolicy.needsConfirmation(onlyMissingTarget))
    }

    // ----- the counts the banner shows -----

    @Test
    fun `the delete and move counts match the restored batch`() {
        val result = PendingRecoveryPolicy.recover(
            states = listOf(
                state("/p/1.jpg", "PENDING_DELETE", updatedAt = 1L),
                state("/p/2.jpg", "PENDING_DELETE", updatedAt = 2L),
                state("/p/3.jpg", "PENDING_MOVE", target = "/p/Camera", updatedAt = 3L)
            ),
            existing = listOf(
                memory("/p/4.jpg", PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE, timestamp = 4L)
            ),
            moveTargetIsDirectory = { true }
        )

        assertEquals(4, result.recovered.size)
        assertEquals(3, result.pendingDeleteCount)
        assertEquals(1, result.pendingMoveCount)
    }

    @Test
    fun `a restored screenshot-only entry is not counted as a delete`() {
        val result = PendingRecoveryPolicy.recover(
            states = emptyList(),
            existing = listOf(memory("/p/v.mp4", PendingRecoveryPolicy.Kind.CONVERT, timestamp = 1L))
        )

        assertEquals(0, result.pendingDeleteCount)
        assertEquals(0, result.pendingMoveCount)
        assertFalse(PendingRecoveryPolicy.needsConfirmation(result))
    }
}
