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

package com.cleansweep.domain.search

/**
 * Coarse, user-facing status bucket used by the jump sheet's status filter chips.
 *
 * [QueueItemStatus] deliberately distinguishes pending from applied changes so the UI can show
 * the right pill; the filter, however, answers a simpler question - "what happened to this photo
 * (or what is about to happen to it)". Pending and applied variants of the same decision therefore
 * land in one bucket, which is what the user expects when they tap "Kept" or "To delete".
 *
 * Pure Kotlin (no Android, no Compose) so the mapping is covered by `QueueStatusFilterTest`.
 */
enum class QueueStatusFilter {
    /** Nothing decided yet: `null` or [QueueItemStatus.Unprocessed]. */
    UNPROCESSED,

    /** Queued or applied keep. */
    KEPT,

    /** Queued or applied delete. */
    DELETE,

    /** Queued or applied move. */
    MOVE,

    /** Skipped for the current session. */
    SKIPPED;

    /** True when [status] belongs to this bucket. */
    fun matches(status: QueueItemStatus?): Boolean = of(status) == this

    companion object {
        /** Maps a raw [QueueItemStatus] (or `null` for unknown paths) to its filter bucket. */
        fun of(status: QueueItemStatus?): QueueStatusFilter = when (status) {
            null, QueueItemStatus.Unprocessed -> UNPROCESSED
            QueueItemStatus.PendingKeep, QueueItemStatus.AppliedKeep -> KEPT
            QueueItemStatus.PendingDelete, QueueItemStatus.AppliedDelete -> DELETE
            is QueueItemStatus.PendingMove, is QueueItemStatus.AppliedMove -> MOVE
            QueueItemStatus.Skipped -> SKIPPED
        }
    }
}
