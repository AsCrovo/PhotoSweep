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

package com.cleansweep.domain.mover

import com.cleansweep.data.db.entity.MediaDecision

/**
 * Turns a settled batch into the exact writes and deletes `task_media_states` needs (plan A-1).
 *
 * Two things make this its own type instead of a few lines inside `settleBatch`:
 *
 *  1. it is the step that must never leave a `PENDING_MOVE` **ghost row** behind, and
 *  2. the ghost is invisible until a process kill, which is exactly the kind of bug that has to be
 *     pinned down by a unit test rather than by a device run.
 *
 * The ghost, precisely: `task_media_states` is keyed by `(taskId, mediaPath)`, and a successful move
 * changes the photo's physical path from `oldPath` to `newPath`. Writing the final `MOVE` onto
 * `newPath` without deleting the `PENDING_MOVE` row of `oldPath` leaves a row that says "this file is
 * still waiting to be moved"; because `oldPath` no longer exists, the recovery pass sees an orphan at
 * best and - if the row is what the queue trusts - re-queues a move of a file that is gone.
 *
 * The rules, one per action:
 *  - **delete**: the old path keeps a final `DELETE` row (it is the only record that the photo was
 *    dealt with, and the file itself is gone);
 *  - **move**: the old path is cleared and the final `MOVE` is written on the **new** path;
 *  - **keep**: a final `KEEP` on the path the photo still has;
 *  - **screenshot**: unchanged from 1.2.0 - the original stays, so it keeps its `SKIP` row and the
 *    photo comes back for review (no schema field carries the frame timestamp);
 *  - **screenshot + delete**: a final `DELETE` on the original.
 */
object SettlementPersistencePolicy {

    /** One change the batch really executed. */
    data class SettledChange(
        /** The path the photo had when it was queued. */
        val oldPath: String,
        val kind: Kind,
        /** The path the photo ends up on, for a move that produced a new item. */
        val newPath: String? = null,
        /** Album the photo was moved into, for the "moved to ..." pill. */
        val targetBucketPath: String? = null
    )

    enum class Kind {
        KEEP,
        DELETE,
        MOVE,
        CONVERT,
        CONVERT_AND_DELETE
    }

    /** One row to write. */
    data class Write(
        val mediaPath: String,
        val decision: String,
        val targetBucketPath: String? = null
    )

    /** What the caller has to do, in this order: clear first, then write. */
    data class Plan(
        val pathsToClear: List<String> = emptyList(),
        val writes: List<Write> = emptyList()
    ) {
        /** Every path this plan touches, for the in-memory mirrors. */
        val touchedPaths: Set<String>
            get() = pathsToClear.toSet() + writes.map { it.mediaPath }
    }

    /**
     * Builds the plan for [changes].
     *
     * Duplicate writes for the same path are collapsed (last one wins), and a path that is both
     * cleared and written is written **after** the clear - the caller performs [Plan.pathsToClear]
     * first, which is what makes "clear the old path, then write the new one" atomic in effect.
     */
    fun plan(changes: List<SettledChange>): Plan {
        val toClear = LinkedHashSet<String>(changes.size)
        val writes = LinkedHashMap<String, Write>(changes.size)

        changes.forEach { change ->
            when (change.kind) {
                Kind.KEEP ->
                    writes[change.oldPath] = Write(change.oldPath, MediaDecision.KEEP)

                Kind.DELETE ->
                    writes[change.oldPath] = Write(change.oldPath, MediaDecision.DELETE)

                Kind.MOVE -> {
                    // The old path must not keep a PENDING_MOVE row: the file is not there any more.
                    toClear += change.oldPath
                    val destination = change.newPath
                    if (destination.isNullOrBlank()) {
                        // A move that reported a settled outcome without a new item cannot be booked
                        // as done; leaving the pending row is the honest answer. It makes no sense to
                        // clear a row and write nothing for the same path.
                        toClear.remove(change.oldPath)
                    } else {
                        writes[destination] = Write(destination, MediaDecision.MOVE, change.targetBucketPath)
                    }
                }

                Kind.CONVERT ->
                    // Pre-existing degradation, kept on purpose: no schema field stores the frame
                    // timestamp, so a converted video stays reviewable instead of being claimed done.
                    writes[change.oldPath] = Write(change.oldPath, MediaDecision.SKIP)

                Kind.CONVERT_AND_DELETE ->
                    writes[change.oldPath] = Write(change.oldPath, MediaDecision.DELETE)
            }
        }

        // A path that is about to be written must not also be cleared: the write is the newer fact.
        val clearedOnly = toClear.filterNot { it in writes }
        return Plan(pathsToClear = clearedOnly, writes = writes.values.toList())
    }
}
