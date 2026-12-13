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

    // ----- Plan A-1: a queued-but-unapplied swipe is pending, never applied -----

    @Test
    fun pendingExecutionDecisionsMapToPendingPills() {
        // A restored PENDING_DELETE row means "the user asked for this, the file is untouched". Before
        // the split those rows were written as DELETE and the jump sheet claimed the photo was gone.
        assertEquals(QueueItemStatus.PendingDelete, QueueItemStatus.of(null, decision = "PENDING_DELETE"))
        assertEquals(
            QueueItemStatus.PendingMove("Camera"),
            QueueItemStatus.of(null, decision = "PENDING_MOVE", targetFolderName = "Camera")
        )
    }

    @Test
    fun pendingExecutionDecisionsArePendingButNotDecided() {
        listOf(
            QueueItemStatus.of(null, decision = "PENDING_DELETE"),
            QueueItemStatus.of(null, decision = "PENDING_MOVE", targetFolderName = "Camera")
        ).forEach { status ->
            assertTrue(status.isPending)
            assertFalse(status.isDecided)
            assertTrue(status.isHandled)
        }
    }

    @Test
    fun aRestoredPendingRowNeverOverridesAnAppliedDecisionWithALie() {
        // Regression guard for the "credited as Deleted" panel: a pending row outranks an older
        // applied record (it is the newest intent), but it says "pending", not "deleted".
        val restored = QueueItemStatus.of(
            pendingAction = null,
            decision = "PENDING_DELETE",
            targetFolderName = null
        )
        assertEquals(QueueItemStatus.PendingDelete, restored)
        assertTrue(restored.isPending)
        // It is emphatically not the applied state.
        assertFalse(restored == QueueItemStatus.AppliedDelete)
    }

    @Test
    fun aPendingExecutionRowIsDroppedWhenAnInMemoryChangeExists() {
        // The in-memory batch is the more precise source (it still has the action); the restored row
        // must not change the pill it produces.
        val map = QueueItemStatus.buildStatusMap(
            pending = listOf(pending("a.jpg", PendingStatusKind.DELETE)),
            decisions = mapOf("a.jpg" to "PENDING_DELETE")
        )

        assertEquals(QueueItemStatus.PendingDelete, map["a.jpg"])
    }

    @Test
    fun buildStatusMapMapsRestoredPendingRowsWithoutAnInMemoryChange() {
        // The window before recovery has rebuilt the batch: the jump sheet is already open and reads
        // only the decision map, so it still has to say "pending" instead of nothing.
        val map = QueueItemStatus.buildStatusMap(
            pending = emptyList(),
            decisions = mapOf(
                "a.jpg" to "PENDING_DELETE",
                "b.jpg" to "PENDING_MOVE"
            ),
            moveTargets = mapOf("b.jpg" to "Camera")
        )

        assertEquals(QueueItemStatus.PendingDelete, map["a.jpg"])
        assertEquals(QueueItemStatus.PendingMove("Camera"), map["b.jpg"])
        assertEquals(2, map.size)
    }

    @Test
    fun aRestoredPendingRowStillLosesToASkippedMarkerOnlyOnPriorityTies() {
        // Skipped has a lower priority than pending, so a queued swipe wins - the pill has to describe
        // what is about to happen, not the older "later" marker.
        val map = QueueItemStatus.buildStatusMap(
            pending = emptyList(),
            decisions = mapOf("a.jpg" to "PENDING_DELETE"),
            skippedPaths = setOf("a.jpg")
        )
        assertEquals(QueueItemStatus.PendingDelete, map["a.jpg"])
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
