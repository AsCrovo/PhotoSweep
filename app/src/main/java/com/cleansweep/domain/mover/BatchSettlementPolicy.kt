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

/**
 * Decides, per queued change, whether applying the batch actually finished it.
 *
 * This is the piece of [com.cleansweep.ui.screens.swiper.SwiperViewModel.settleBatch] that used to be
 * a single boolean for the whole batch, and it is extracted here for two reasons: it is the rule that
 * decides whether a photo disappears from the summary sheet, and getting it wrong is only visible on a
 * device as "the queue still lists photos that are gone".
 *
 * The rules, one per action:
 *  - **keep / screenshot** never touch the disk, so they settle unless a conversion failed;
 *  - **move** settles only when the move produced a new item - a move that failed must stay queued so
 *    the user can retry it;
 *  - **delete** settles when the delete did not fail. The trash repository reports counts, so the
 *    caller resolves "did it really go" per item before asking;
 *  - **screenshot + delete** needs both halves: the conversion to have produced an image *and* the
 *    delete not to have failed.
 *
 * A path that no operation reported on at all is treated as settled for a keep (nothing to do) and as
 * failed for a move or delete (something was supposed to happen and did not). That asymmetry is what
 * keeps the queue honest in both directions.
 */
object BatchSettlementPolicy {

    /** The minimum shape of a queued change this policy needs. */
    data class Change(val itemPath: String, val kind: Kind)

    /** What a queued change asks for. */
    enum class Kind {
        KEEP,
        MOVE,
        DELETE,
        CONVERT,
        CONVERT_AND_DELETE
    }

    /** What the batch managed to do. */
    data class Outcome(
        /** Paths whose move produced a new item. */
        val movedPaths: Set<String>,
        /** Paths whose move was attempted and failed. */
        val failedMovePaths: Set<String>,
        /** Paths whose delete failed. */
        val failedDeletePaths: Set<String>,
        /** Paths whose video-to-image conversion failed. */
        val failedConversionPaths: Set<String> = emptySet()
    ) {
        companion object {
            val EMPTY = Outcome(emptySet(), emptySet(), emptySet(), emptySet())
        }
    }

    /** The split between what is done and what has to stay in the queue. */
    data class Split(
        val settled: List<Change>,
        val failed: List<Change>
    ) {
        val settledPaths: Set<String> get() = settled.map { it.itemPath }.toSet()
        val failedPaths: Set<String> get() = failed.map { it.itemPath }.toSet()
        val allFailed: Boolean get() = settled.isEmpty() && failed.isNotEmpty()
        val allSettled: Boolean get() = failed.isEmpty() && settled.isNotEmpty()
    }

    /**
     * Splits [changes] into settled and still-pending, using what the batch managed to do.
     */
    fun split(changes: List<Change>, outcome: Outcome): Split {
        val settled = mutableListOf<Change>()
        val failed = mutableListOf<Change>()

        changes.forEach { change ->
            val done = when (change.kind) {
                Kind.KEEP, Kind.CONVERT ->
                    change.itemPath !in outcome.failedConversionPaths

                Kind.MOVE ->
                    change.itemPath in outcome.movedPaths

                Kind.DELETE ->
                    change.itemPath !in outcome.failedDeletePaths

                Kind.CONVERT_AND_DELETE ->
                    change.itemPath !in outcome.failedDeletePaths &&
                        change.itemPath !in outcome.failedConversionPaths
            }
            if (done) settled += change else failed += change
        }

        return Split(settled = settled, failed = failed)
    }
}
