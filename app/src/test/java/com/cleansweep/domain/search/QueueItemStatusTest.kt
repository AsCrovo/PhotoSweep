package com.cleansweep.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the jump-sheet status pills.
 *
 * The pills are the only place that tells the user "this photo is already queued for deletion"
 * while they scroll, so the mapping from persisted decisions and pending rows has to be
 * deterministic: pending always wins over an older applied record, and an applied record always
 * wins over "skipped".
 */
class QueueItemStatusTest {

    private fun pending(path: String, kind: PendingStatusKind, target: String = "") =
        PendingStatus(path, kind, target)

    // ----- flag semantics -----

    @Test
    fun pendingStatesAreFlaggedAsPendingButNotDecided() {
        val pendingStates = listOf(
            QueueItemStatus.PendingKeep,
            QueueItemStatus.PendingDelete,
            QueueItemStatus.PendingMove("Camera")
        )
        pendingStates.forEach { status ->
            assertTrue(status.isPending)
            assertFalse(status.isDecided)
            assertTrue(status.isHandled)
        }
    }

    @Test
    fun appliedStatesAreDecidedAndHandled() {
        val appliedStates = listOf(
            QueueItemStatus.AppliedKeep,
            QueueItemStatus.AppliedDelete,
            QueueItemStatus.AppliedMove("Camera")
        )
        appliedStates.forEach { status ->
            assertFalse(status.isPending)
            assertTrue(status.isDecided)
            assertTrue(status.isHandled)
        }
    }

    @Test
    fun skippedIsHandledButNeitherPendingNorDecided() {
        assertFalse(QueueItemStatus.Skipped.isPending)
        assertFalse(QueueItemStatus.Skipped.isDecided)
        assertTrue(QueueItemStatus.Skipped.isHandled)
    }

    @Test
    fun unprocessedIsNotHandledAtAll() {
        assertFalse(QueueItemStatus.Unprocessed.isPending)
        assertFalse(QueueItemStatus.Unprocessed.isDecided)
        assertFalse(QueueItemStatus.Unprocessed.isHandled)
    }

    // ----- priority: pending > applied > skipped > unprocessed -----

    @Test
    fun pendingAlwaysBeatsAppliedRecord() {
        assertSame(
            QueueItemStatus.PendingDelete,
            QueueItemStatus.pick(QueueItemStatus.AppliedKeep, QueueItemStatus.PendingDelete)
        )
        // ... and the older applied record never wins, no matter the order.
        assertSame(
            QueueItemStatus.PendingKeep,
            QueueItemStatus.pick(QueueItemStatus.PendingKeep, QueueItemStatus.AppliedDelete)
        )
    }

    @Test
    fun appliedBeatsSkipped() {
        assertSame(
            QueueItemStatus.AppliedDelete,
            QueueItemStatus.pick(QueueItemStatus.Skipped, QueueItemStatus.AppliedDelete)
        )
    }

    @Test
    fun skippedBeatsUnprocessed() {
        assertSame(
            QueueItemStatus.Skipped,
            QueueItemStatus.pick(QueueItemStatus.Unprocessed, QueueItemStatus.Skipped)
        )
    }

    @Test
    fun equalPriorityKeepsTheEarlierState() {
        // Two pending-move rows for the same photo cannot happen any more, but if they ever do the
        // first one is stable rather than flapping between the two target names.
        val first = QueueItemStatus.PendingMove("Camera")
        val second = QueueItemStatus.PendingMove("Downloads")
        assertSame(first, QueueItemStatus.pick(first, second))
    }

    // ----- of(): single row mapping -----

    @Test
    fun ofMapsPendingKinds() {
        assertEquals(QueueItemStatus.PendingKeep, QueueItemStatus.of(PendingStatusKind.KEEP))
        assertEquals(QueueItemStatus.PendingDelete, QueueItemStatus.of(PendingStatusKind.DELETE))
        assertEquals(
            QueueItemStatus.PendingMove("Camera"),
            QueueItemStatus.of(PendingStatusKind.MOVE, targetFolderName = "Camera")
        )
    }

    @Test
    fun ofFallsBackToUnprocessedWhenNothingIsKnown() {
        assertEquals(QueueItemStatus.Unprocessed, QueueItemStatus.of(null))
    }

    @Test
    fun ofMapsPersistedDecisionStrings() {
        assertEquals(QueueItemStatus.AppliedKeep, QueueItemStatus.of(null, decision = "KEEP"))
        assertEquals(QueueItemStatus.AppliedDelete, QueueItemStatus.of(null, decision = "DELETE"))
        assertEquals(
            QueueItemStatus.AppliedMove("Camera"),
            QueueItemStatus.of(null, decision = "MOVE", targetFolderName = "Camera")
        )
        // PENDING / SKIP rows are not "applied" decisions.
        assertEquals(QueueItemStatus.Unprocessed, QueueItemStatus.of(null, decision = "PENDING"))
    }

    @Test
    fun ofPrefersPendingOverDecision() {
        assertEquals(
            QueueItemStatus.PendingDelete,
            QueueItemStatus.of(PendingStatusKind.DELETE, decision = "KEEP")
        )
    }

    @Test
    fun ofHonoursSkippedFlagOverDecision() {
        assertEquals(QueueItemStatus.Skipped, QueueItemStatus.of(null, decision = "SKIP", skipped = true))
    }

    // ----- buildStatusMap(): the whole queue at once -----

    @Test
    fun buildStatusMapReturnsEmptyForAnEmptyQueue() {
        assertTrue(QueueItemStatus.buildStatusMap(emptyList()).isEmpty())
    }

    @Test
    fun buildStatusMapMergesAllThreeSources() {
        val map = QueueItemStatus.buildStatusMap(
            pending = listOf(
                pending("a.jpg", PendingStatusKind.DELETE),
                pending("b.jpg", PendingStatusKind.KEEP),
                pending("c.jpg", PendingStatusKind.MOVE, "Camera")
            ),
            decisions = mapOf(
                "d.jpg" to "DELETE",
                "e.jpg" to "MOVE",
                // A queued photo that was already applied once: the pending row must win.
                "a.jpg" to "KEEP"
            ),
            skippedPaths = setOf("f.jpg"),
            moveTargets = mapOf("e.jpg" to "Screenshots")
        )

        assertEquals(6, map.size)
        assertEquals(QueueItemStatus.PendingDelete, map["a.jpg"])
        assertEquals(QueueItemStatus.PendingKeep, map["b.jpg"])
        assertEquals(QueueItemStatus.PendingMove("Camera"), map["c.jpg"])
        assertEquals(QueueItemStatus.AppliedDelete, map["d.jpg"])
        assertEquals(QueueItemStatus.AppliedMove("Screenshots"), map["e.jpg"])
        assertEquals(QueueItemStatus.Skipped, map["f.jpg"])
        // Photos nobody has touched are simply absent: the pill renderer treats absence as pending.
        assertEquals(null, map["g.jpg"])
    }

    @Test
    fun buildStatusMapSkipsUnresolvableDecisionStrings() {
        val map = QueueItemStatus.buildStatusMap(
            pending = emptyList(),
            decisions = mapOf("a.jpg" to "PENDING", "b.jpg" to "", "c.jpg" to "KEEP")
        )

        // PENDING is the absence of a decision, it must not produce a pill.
        assertEquals(1, map.size)
        assertEquals(QueueItemStatus.AppliedKeep, map["c.jpg"])
    }

    @Test
    fun buildStatusMapAppliesMoveTargetsFromThePendingRow() {
        // The target name is carried by the pending row itself, so a move queued in this session
        // shows its destination even when no persisted row exists yet.
        val map = QueueItemStatus.buildStatusMap(
            pending = listOf(pending("a.jpg", PendingStatusKind.MOVE, "Trips"))
        )

        val status = map.getValue("a.jpg") as QueueItemStatus.PendingMove
        assertEquals("Trips", status.targetFolderName)
        assertTrue(status.isPending)
    }

    @Test
    fun buildStatusMapKeepsTheHighestPriorityStateForEachPath() {
        val map = QueueItemStatus.buildStatusMap(
            pending = listOf(pending("a.jpg", PendingStatusKind.KEEP)),
            decisions = mapOf("a.jpg" to "MOVE"),
            skippedPaths = setOf("a.jpg"),
            moveTargets = mapOf("a.jpg" to "Camera")
        )

        assertEquals(QueueItemStatus.PendingKeep, map["a.jpg"])
    }
}
