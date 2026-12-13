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

package com.cleansweep.domain.swiper

/**
 * Rebuilds the "queued but not applied" batch when a task is opened again (plan A-1).
 *
 * The bug this exists for: swiping a photo wrote the *same* `DELETE` / `MOVE` value into
 * `task_media_states` that applying the batch writes. Nothing on disk had happened yet, but the
 * row looked final, so `loadTaskMedia()` filtered the photo out of the queue. Killing the process
 * (or "clear all" from the recents screen) therefore silently dropped every unapplied swipe, and the
 * task even showed up as completed.
 *
 * From 1.2.1 on, a swipe writes `PENDING_DELETE` / `PENDING_MOVE`, and this policy turns those rows
 * back into queue entries. It is deliberately plain Kotlin - no Room, no `MediaItem`, no `File` - so
 * every branch below can be unit tested on a JVM. The caller supplies the two side-effect questions
 * as lambdas ([sourceExists], [moveTargetIsDirectory]) and performs the resulting cleanups itself.
 *
 * The rules, in the order they are applied:
 *
 *  1. only `PENDING_DELETE` / `PENDING_MOVE` rows are recovery material - `KEEP`, `SKIP`, `PENDING`
 *     and the final decisions are ignored here ([isRecoverable]);
 *  2. a row whose photo no longer exists is *not* recovered: it is reported as an orphan so the
 *     caller can delete it, which keeps a swipe on a photo that some other app removed meanwhile
 *     from turning into a row the user can never act on;
 *  3. a `PENDING_MOVE` whose target folder is gone is *not* recovered either. This is the dangerous
 *     one: re-queuing it would let `mkdirs` / `RELATIVE_PATH` recreate a folder the user deleted on
 *     purpose, so the photo goes back to the normal queue instead ([Result.missingMoveTargetPaths]);
 *  4. rows already present in the in-memory batch are merged by path, keeping the in-memory entry -
 *     it carries the complete state (the real `MediaItem`, a `Screenshot` action, the exact
 *     timestamp). A process that was only killed by the low-memory killer comes back through this
 *     branch, and the photo must never be queued twice;
 *  5. survivors are ordered by `updatedAt` ascending, which is the order they were swiped in, so
 *     `revertLastChange()` keeps undoing the newest swipe first.
 */
object PendingRecoveryPolicy {

    /**
     * What a queued swipe asks for, expressed without the UI's `SwiperAction`.
     *
     * Deliberately the same five cases: a recovered change has to be indistinguishable from the one
     * the user just swiped, otherwise the summary sheet would group it differently.
     */
    enum class Kind {
        KEEP,
        DELETE,
        MOVE,
        CONVERT,
        CONVERT_AND_DELETE
    }

    /** One persisted `task_media_states` row, reduced to the fields recovery needs. */
    data class StoredState(
        val mediaPath: String,
        val decision: String,
        val targetBucketPath: String? = null,
        val updatedAt: Long = 0L
    )

    /** One entry of the in-memory batch (`SavedStateHandle["pendingChanges"]`), reduced. */
    data class ExistingChange(
        val mediaPath: String,
        val kind: Kind,
        val targetFolderPath: String? = null,
        val timestamp: Long = 0L
    )

    /** One change that has to go back into the queue. */
    data class Candidate(
        val mediaPath: String,
        val kind: Kind,
        val targetFolderPath: String? = null,
        /** Timestamp to restore, so undo walks the recovered batch in swipe order. */
        val timestamp: Long = 0L,
        /** True when this candidate came from the in-memory batch rather than from Room. */
        val fromMemory: Boolean = false
    )

    /**
     * Everything the caller has to do with one recovery pass.
     *
     * @param recovered the batch, newest last, in the order the user swiped it.
     * @param orphanPaths `PENDING_*` rows whose photo no longer exists; delete these rows.
     * @param missingMoveTargetPaths `PENDING_MOVE` rows whose target album is gone; delete these rows
     *   and leave the photo in the normal queue so the user can pick a new destination.
     * @param missingSourceCount number of photos dropped because their file disappeared.
     * @param missingMoveTargetCount number of photos sent back to the queue because their move
     *   destination disappeared.
     */
    data class Result(
        val recovered: List<Candidate> = emptyList(),
        val orphanPaths: List<String> = emptyList(),
        val missingMoveTargetPaths: List<String> = emptyList(),
        val missingSourceCount: Int = 0,
        val missingMoveTargetCount: Int = 0
    ) {
        /** Paths whose `PENDING_*` row has to be deleted. */
        val pathsToClear: List<String>
            get() = orphanPaths + missingMoveTargetPaths

        /** Number of restored deletes, for the "n pending changes" banner. */
        val pendingDeleteCount: Int
            get() = recovered.count { it.kind == Kind.DELETE || it.kind == Kind.CONVERT_AND_DELETE }

        /** Number of restored moves, for the banner. */
        val pendingMoveCount: Int
            get() = recovered.count { it.kind == Kind.MOVE }

        /** True when there is anything at all worth telling the user about. */
        val hasAnythingToReport: Boolean
            get() = recovered.isNotEmpty() || missingMoveTargetCount > 0 || missingSourceCount > 0
    }

    /** True for the only two decisions that describe an unexecuted swipe. */
    fun isRecoverable(decision: String?): Boolean =
        decision == PENDING_DELETE_DECISION || decision == PENDING_MOVE_DECISION

    /**
     * The decision string a queued swipe has to be stored as.
     *
     * Kept here (next to [isRecoverable]) so the writer and the reader of these rows can never drift
     * apart; the strings are repeated rather than imported to keep this file free of the Room layer.
     */
    const val PENDING_DELETE_DECISION = "PENDING_DELETE"
    const val PENDING_MOVE_DECISION = "PENDING_MOVE"

    /**
     * Runs one recovery pass.
     *
     * @param states every `task_media_states` row of the task.
     * @param existing the batch currently in memory, in the order it was swiped.
     * @param sourceExists whether the photo behind a path is still on disk / in the queue.
     * @param moveTargetIsDirectory whether a move destination is still a usable directory. Receives
     *   the raw stored path, which may be `null` for a malformed row.
     * @param fallbackTimestampBase first timestamp handed to rows that carry no `updatedAt` at all
     *   (rows written by an older version). Successor rows get `base + 1`, `base + 2`, ... so undo
     *   still has a strict order; the caller normally passes `System.currentTimeMillis()`.
     */
    fun recover(
        states: List<StoredState>,
        existing: List<ExistingChange> = emptyList(),
        sourceExists: (String) -> Boolean = { true },
        moveTargetIsDirectory: (String?) -> Boolean = { true },
        fallbackTimestampBase: Long = 0L
    ): Result {
        val inMemoryPaths = existing.mapTo(LinkedHashSet(existing.size)) { it.mediaPath }

        // Room order is arbitrary: sort by the swipe order, newest last.
        val roomCandidates = states
            .filter { isRecoverable(it.decision) }
            .sortedWith(compareBy({ it.updatedAt.takeIf { ts -> ts > 0L } ?: 0L }, { it.mediaPath }))

        val orphans = ArrayList<String>()
        val missingMoveTargets = ArrayList<String>()
        val roomOnly = ArrayList<Candidate>(roomCandidates.size)

        // Timestamps of rows that carry a real `updatedAt` are honoured. A row with none comes from a
        // build that never wrote one; such rows sort to the front (they are the oldest swipes), so
        // their synthetic timestamps are chosen *below* every real one to keep undo ordering equal to
        // swipe ordering. They are still strictly increasing, so undo stays deterministic.
        val missingTimestampCount = roomCandidates.count { it.updatedAt <= 0L }
        val earliestRealTimestamp = roomCandidates
            .map { it.updatedAt }
            .filter { it > 0L }
            .minOrNull()
        var syntheticTimestamp = earliestRealTimestamp
            ?.let { earliest -> minOf(fallbackTimestampBase, earliest - missingTimestampCount - 1L) }
            ?: fallbackTimestampBase

        roomCandidates.forEach { state ->
            val kind = when (state.decision) {
                PENDING_MOVE_DECISION -> Kind.MOVE
                else -> Kind.DELETE
            }
            val target = state.targetBucketPath

            // Rule 2: the photo vanished while the process was dead - never bring back a row the
            // user cannot act on.
            if (!sourceExists(state.mediaPath)) {
                orphans += state.mediaPath
                return@forEach
            }
            // Rule 3: the destination album is gone. Re-queuing this would recreate it on apply.
            if (kind == Kind.MOVE && (target.isNullOrBlank() || !moveTargetIsDirectory(target))) {
                missingMoveTargets += state.mediaPath
                return@forEach
            }
            // Rule 4: the in-memory batch already holds this photo in full detail.
            if (state.mediaPath in inMemoryPaths) return@forEach

            val timestamp = if (state.updatedAt > 0L) {
                state.updatedAt
            } else {
                syntheticTimestamp += 1L
                syntheticTimestamp
            }
            roomOnly += Candidate(
                mediaPath = state.mediaPath,
                kind = kind,
                targetFolderPath = target,
                timestamp = timestamp,
                fromMemory = false
            )
        }

        // The in-memory entries keep their own order and their complete payload; the recovered rows
        // are appended after them, which is where they were swiped relative to each other.
        val merged = existing.map { change ->
            Candidate(
                mediaPath = change.mediaPath,
                kind = change.kind,
                targetFolderPath = change.targetFolderPath,
                timestamp = change.timestamp,
                fromMemory = true
            )
        } + roomOnly

        return Result(
            recovered = merged,
            orphanPaths = orphans,
            missingMoveTargetPaths = missingMoveTargets,
            missingSourceCount = orphans.size,
            missingMoveTargetCount = missingMoveTargets.size
        )
    }

    /**
     * True when the recovered batch still needs the user's confirmation before anything is executed.
     *
     * A batch of pure keeps / conversions needs no banner: nothing is waiting to be written to disk.
     */
    fun needsConfirmation(result: Result): Boolean =
        result.recovered.any { it.kind == Kind.DELETE || it.kind == Kind.MOVE || it.kind == Kind.CONVERT_AND_DELETE }
}
