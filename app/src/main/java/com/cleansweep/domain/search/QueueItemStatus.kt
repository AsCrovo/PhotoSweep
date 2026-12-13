package com.cleansweep.domain.search

/**
 * What is currently known about a single photo in the queue.
 *
 * The jump sheet lists the whole queue, not just the photo on screen, so every row needs a status.
 * A photo can carry two independent facts:
 *
 *  - a *pending* change that has been queued but not applied yet, and
 *  - a *decided* state that has already been written to the task (applied earlier, restored from a
 *    previous session, or explicitly skipped without queueing anything).
 *
 * Pending wins over decided: if the user queued a delete for a photo that the task already recorded
 * as kept, the queue is about to delete it, and the UI must say so.
 *
 * This type is deliberately plain Kotlin (no Android, no Compose) so the priority rules can be unit
 * tested on the JVM.
 */
sealed class QueueItemStatus {

    /** True when this status represents work that is still waiting in the pending queue. */
    open val isPending: Boolean get() = false

    /** True when the task already holds a final decision for this photo. */
    open val isDecided: Boolean get() = false

    /** True when this photo has been handled at all (decided, applied, or skipped). */
    open val isHandled: Boolean get() = isPending || isDecided

    /** Priority used when two sources disagree; a higher value wins. */
    abstract val priority: Int

    /** Queued to be kept, not applied yet. */
    data object PendingKeep : QueueItemStatus() {
        override val isPending: Boolean get() = true
        override val priority: Int get() = PRIORITY_PENDING
    }

    /** Queued to be deleted, not applied yet. */
    data object PendingDelete : QueueItemStatus() {
        override val isPending: Boolean get() = true
        override val priority: Int get() = PRIORITY_PENDING
    }

    /** Queued to be moved into [targetFolderName], not applied yet. */
    data class PendingMove(val targetFolderName: String) : QueueItemStatus() {
        override val isPending: Boolean get() = true
        override val priority: Int get() = PRIORITY_PENDING
    }

    /** The change for this photo has already been applied. */
    data object AppliedKeep : QueueItemStatus() {
        override val isDecided: Boolean get() = true
        override val priority: Int get() = PRIORITY_APPLIED
    }

    /** The photo was deleted from this album by the app. */
    data object AppliedDelete : QueueItemStatus() {
        override val isDecided: Boolean get() = true
        override val priority: Int get() = PRIORITY_APPLIED
    }

    /** The photo was moved out of this album into [targetFolderName]. */
    data class AppliedMove(val targetFolderName: String) : QueueItemStatus() {
        override val isDecided: Boolean get() = true
        override val priority: Int get() = PRIORITY_APPLIED
    }

    /** The user skipped this photo for the current session without deciding anything. */
    data object Skipped : QueueItemStatus() {
        override val priority: Int get() = PRIORITY_SKIPPED

        // Skipped is not a decision, but the photo waits for nobody: it left the queue for now.
        override val isHandled: Boolean get() = true
    }

    /** Nothing is known about this photo; it is still waiting for the user. */
    data object Unprocessed : QueueItemStatus() {
        override val priority: Int get() = PRIORITY_UNPROCESSED
    }

    companion object {
        const val PRIORITY_UNPROCESSED = 0
        const val PRIORITY_SKIPPED = 1
        const val PRIORITY_APPLIED = 2
        const val PRIORITY_PENDING = 3

        // The persisted decision vocabulary, as plain strings: this file is pure domain and must not
        // depend on the Room entity module. The values are identical to `MediaDecision`'s.
        private const val DECISION_KEEP = "KEEP"
        private const val DECISION_DELETE = "DELETE"
        private const val DECISION_MOVE = "MOVE"

        /** Plan A-1: a swipe queued but not executed. Shows as "pending", never as "applied". */
        private const val DECISION_PENDING_DELETE = "PENDING_DELETE"
        private const val DECISION_PENDING_MOVE = "PENDING_MOVE"

        /**
         * Picks the status that should be shown when several sources describe the same photo.
         * Ties keep [candidate] only when it strictly outranks [current].
         */
        fun pick(current: QueueItemStatus?, candidate: QueueItemStatus?): QueueItemStatus? = when {
            candidate == null -> current
            current == null -> candidate
            candidate.priority > current.priority -> candidate
            else -> current
        }

        /**
         * The status to show for a photo that is on screen but not otherwise known.
         *
         * Plan A-1: the two `PENDING_*` decision strings are queued-but-unapplied swipes and map to
         * the *pending* pill, never to "applied". Before they existed, a task opened after a process
         * kill either hid the photo (it looked final) or - on the jump sheet - would have claimed it
         * was already deleted. Both were wrong: the file is still in the album.
         */
        fun of(
            pendingAction: PendingStatusKind?,
            targetFolderName: String? = null,
            decision: String? = null,
            skipped: Boolean = false,
        ): QueueItemStatus {
            val fromPending = when (pendingAction) {
                null -> null
                PendingStatusKind.KEEP -> PendingKeep
                PendingStatusKind.DELETE -> PendingDelete
                PendingStatusKind.MOVE -> PendingMove(targetFolderName.orEmpty())
            }
            val fromDecision = when (decision) {
                DECISION_KEEP -> AppliedKeep
                DECISION_DELETE -> AppliedDelete
                DECISION_MOVE -> AppliedMove(targetFolderName.orEmpty())
                // A queued swipe restored from Room: it is still waiting, so it is pending.
                DECISION_PENDING_DELETE -> PendingDelete
                DECISION_PENDING_MOVE -> PendingMove(targetFolderName.orEmpty())
                else -> null
            }
            val base = pick(fromDecision, fromPending)
            if (base != null) return base
            return if (skipped) Skipped else Unprocessed
        }

        /**
         * Builds the status of every photo the sheet needs to paint.
         *
         * Sources are merged by priority (pending > applied > skipped > unprocessed), so a photo the
         * user just re-queued shows the new intent instead of the decision stored by an earlier
         * session. Paths that are only present in this map's inputs are the ones carrying status;
         * the sheet treats a missing path as [Unprocessed].
         */
        fun buildStatusMap(
            pending: List<PendingStatus>,
            decisions: Map<String, String> = emptyMap(),
            skippedPaths: Set<String> = emptySet(),
            moveTargets: Map<String, String> = emptyMap(),
        ): Map<String, QueueItemStatus> {
            if (pending.isEmpty() && decisions.isEmpty() && skippedPaths.isEmpty()) return emptyMap()
            val result = HashMap<String, QueueItemStatus>(pending.size + decisions.size + skippedPaths.size)
            decisions.forEach { (path, decision) ->
                if (path.isEmpty()) return@forEach
                val status = of(
                    pendingAction = null,
                    targetFolderName = moveTargets[path],
                    decision = decision,
                )
                if (status != Unprocessed) result[path] = status
            }
            skippedPaths.forEach { path ->
                if (path.isEmpty()) return@forEach
                result[path] = pick(result[path], Skipped) ?: Skipped
            }
            pending.forEach { entry ->
                if (entry.path.isEmpty()) return@forEach
                val status = of(
                    pendingAction = entry.kind,
                    targetFolderName = entry.targetFolderName,
                )
                result[entry.path] = pick(result[entry.path], status) ?: status
            }
            return result
        }
    }
}

/** A queued-but-not-applied change, flattened so the domain layer never sees the UI's action type. */
data class PendingStatus(
    val path: String,
    val kind: PendingStatusKind,
    val targetFolderName: String = "",
)

/**
 * The pending part of [QueueItemStatus], resolved from a `PendingChange` without depending on the
 * UI layer's `SwiperAction` type.
 */
enum class PendingStatusKind { KEEP, DELETE, MOVE }
