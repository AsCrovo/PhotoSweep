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

import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.MoveMode

/**
 * The order in which one applied batch of the swiper walks through the platform's confirmation
 * dialogs, and what happens after each of them.
 *
 * Applying a batch can need **two** independent platform confirmations:
 *
 *  1. `MediaStore.createWriteRequest` - Android 11+ requires it before
 *     `ContentResolver.update(RELATIVE_PATH = …)` may move a row (plan A). One dialog per batch.
 *  2. `MediaStore.createTrashRequest` - the system recycle bin, when the delete mode asks for it.
 *
 * A batch that moves some photos *and* deletes others can hit both. The order matters: the move must
 * be granted and executed **before** the trash request is raised, otherwise the trash dialog's result
 * would start a pipeline whose moves are still ungranted. This policy owns that order so the rule can
 * be unit tested instead of being buried in a 3000-line ViewModel.
 *
 * Three invariants it encodes, all of them user-visible promises:
 *
 *  - **Cancelling never degrades.** If the user dismisses the write-request dialog, the batch stops.
 *    It must not quietly fall back to `renameTo`, because that is exactly the bug being fixed (a
 *    file-level move is what makes a cloud-synced album pull a second copy back).
 *  - **`DIRECT_FILE` shows no dialog at all.** The silent mode never calls either request builder.
 *  - **A refused atomic move still moves the photo.** Provider-level refusal is handled *inside* the
 *    execution step (per item), not by aborting the batch, so no photo is ever dropped.
 */
object ApplyPipelinePolicy {

    /** First thing the pipeline has to do for a batch. */
    enum class Step {
        /** Build and launch `MediaStore.createWriteRequest` for the atomic half. */
        REQUEST_MOVE_WRITE,

        /** Build and launch `MediaStore.createTrashRequest` for the delete half. */
        REQUEST_SYSTEM_TRASH,

        /** No dialog left: update rows, move files and delete, then settle the batch. */
        EXECUTE,

        /** The batch carries nothing that needs a file or a row touched. */
        NOTHING_TO_DO
    }

    /** What the batch contains, in the terms the decisions need. */
    data class Input(
        /** The user's move-mode preference. */
        val moveMode: MoveMode,
        /** The delete mode **after** API normalisation (API 29 has no system bin). */
        val deleteMode: DeleteMode,
        /** `Build.VERSION.SDK_INT`, injected so the policy is platform-free. */
        val sdkInt: Int,
        /** Items that can keep their MediaStore `_ID` (plan A). */
        val atomicMoveCount: Int,
        /** Items that must take the file path (unindexed, cross-volume, non-standard directory). */
        val degradedMoveCount: Int,
        /** Items to delete. */
        val deleteCount: Int
    ) {
        val moveCount: Int get() = atomicMoveCount + degradedMoveCount
        val hasMoves: Boolean get() = moveCount > 0
        val hasDeletes: Boolean get() = deleteCount > 0

        /** True when a write request is both needed and possible on this platform. */
        val needsMoveWriteRequest: Boolean
            get() = moveMode == MoveMode.MEDIA_STORE_ATOMIC &&
                atomicMoveCount > 0 &&
                sdkInt >= ANDROID_11

        /** True when the delete half has to go through the system recycle bin. */
        val needsSystemTrashRequest: Boolean
            get() = hasDeletes &&
                deleteMode == DeleteMode.SYSTEM_TRASH &&
                sdkInt >= ANDROID_11
    }

    /** API level of Android 11, the first release with `createWriteRequest`/`createTrashRequest`. */
    const val ANDROID_11: Int = 30

    /**
     * The first step of the pipeline.
     *
     * The move write request always comes before the trash request, so a mixed batch grants its row
     * writes first and its deletes second.
     */
    fun firstStep(input: Input): Step = when {
        !input.hasMoves && !input.hasDeletes -> Step.NOTHING_TO_DO
        input.needsMoveWriteRequest -> Step.REQUEST_MOVE_WRITE
        input.needsSystemTrashRequest -> Step.REQUEST_SYSTEM_TRASH
        else -> Step.EXECUTE
    }

    /**
     * The step that follows a *granted* move write request.
     *
     * Moves are executed first (the caller does that), and only then does the pipeline continue with
     * the delete half - which may still need its own dialog.
     */
    fun stepAfterMoveGrant(input: Input): Step = when {
        input.needsSystemTrashRequest -> Step.REQUEST_SYSTEM_TRASH
        else -> Step.EXECUTE
    }

    /**
     * The step that follows the user *dismissing* the move write request.
     *
     * Always [Step.NOTHING_TO_DO] for the batch: the queue keeps every item, nothing was touched, and
     * the caller shows the "cancelled, nothing moved" message. Never a silent file-level retry.
     */
    fun stepAfterMoveCancelled(): Step = Step.NOTHING_TO_DO

    /**
     * Whether a batch that reached the execution step still has file-level work.
     *
     * `DIRECT_FILE` sends everything down the file path; `MEDIA_STORE_ATOMIC` only sends the items the
     * planner degraded, so a fully-atomic batch never touches the filesystem directly.
     */
    fun usesFileLevelMove(input: Input): Boolean = input.degradedMoveCount > 0

    /**
     * The paths MediaScanner has to refresh once the batch is done.
     *
     * Only photos that really took the file path need it - the old path so the stale row drops, the
     * new one so the album shows the photo - and the list is de-duplicated so one batch means one
     * scan request. Atomic moves are deliberately absent: their row was moved by
     * `ContentResolver.update`, and scanning them again would invite a second provider write (the
     * double-scan this change removes).
     */
    fun scanPathsForFileMoves(fileMovedItems: List<FileMovedItem>): List<String> =
        fileMovedItems
            .asSequence()
            .filter { it.succeeded && it.usedFileLevelMove }
            .flatMap { item ->
                sequenceOf(item.sourcePath, item.resultingPath)
            }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    /** Minimal shape [scanPathsForFileMoves] needs; the caller's result type maps onto this. */
    data class FileMovedItem(
        val sourcePath: String,
        val resultingPath: String,
        val succeeded: Boolean,
        /** True when the item took `renameTo`/copy instead of a MediaStore row update. */
        val usedFileLevelMove: Boolean
    )
}
