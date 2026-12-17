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

package com.cleansweep.domain.trash

/**
 * Decides which in-app trash rows may leave the database after a physical delete pass.
 *
 * The bug this fixes: `TrashRepository.permanentlyDeleteItems` and `emptyTrash` deleted every
 * requested row from Room even when the file itself could not be removed (a locked file, a file
 * held open by another app, a permission error), and `emptyTrash` called `deleteAll()` outright.
 * The failed file was still sitting in the hidden bin, but the list showed the trash as empty, so
 * the user had no way to see it or retry - it was only reclaimed later by the orphan purge.
 *
 * The rule: a row is removed **only** when its file is provably gone - deleted now, or already
 * missing (a missing file is the desired end state, so its row is stale garbage). A row whose file
 * survived the delete stays so the user can try again.
 *
 * Pure Kotlin with injected `exists` / `delete` probes, so partial failures are unit testable on
 * the JVM.
 */
object TrashItemRemovalPolicy {

    /** One row of the trash table, reduced to what the decision needs. */
    data class Row(val id: Long, val trashPath: String)

    /** The split the repository acts on. */
    data class Result(
        /** IDs whose file is gone; these - and only these - may be passed to `deleteByIds`. */
        val succeededIds: List<Long>,
        /** IDs whose file could not be removed; these rows must stay in the database. */
        val failedIds: List<Long>
    ) {
        val succeeded: Int get() = succeededIds.size
        val failed: Int get() = failedIds.size
    }

    /**
     * @param exists returns true when a file is still on disk. An unreadable probe is the
     *   caller's problem (the repository treats a throwing probe as "still there").
     * @param delete attempts to remove a file and returns true when the call reported success.
     */
    fun plan(
        rows: List<Row>,
        exists: (String) -> Boolean,
        delete: (String) -> Boolean
    ): Result {
        val succeeded = mutableListOf<Long>()
        val failed = mutableListOf<Long>()

        rows.forEach { row ->
            val path = row.trashPath
            if (!exists(path)) {
                // Already gone: the end state the user asked for, and the row is stale garbage.
                succeeded += row.id
                return@forEach
            }
            val deletedNow = delete(path)
            val goneAfter = deletedNow || !exists(path)
            if (goneAfter) {
                succeeded += row.id
            } else {
                failed += row.id
            }
        }

        return Result(succeededIds = succeeded, failedIds = failed)
    }
}
