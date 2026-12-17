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
 *  2. A delete request - `createTrashRequest` for the system recycle bin, or `createDeleteRequest`
 *     for a permanent delete that a cloud-synced album will not undo.
 *
 * A batch that moves some photos *and* deletes others can hit both. The order matters: the move must
 * be granted and executed **before** the delete request is raised, otherwise the delete dialog's
 * result would start a pipeline whose moves are still ungranted. This policy owns that order so the
 * rule can be unit tested instead of being buried in a 3000-line ViewModel.
 *
 * Three invariants it encodes, all of them user-visible promises:
 *
 *  - **Cancelling never degrades.** If the user dismisses a platform dialog, the batch stops. It must
 *    not quietly fall back to `renameTo` / `File.delete()`, because that is exactly the bug being
 *    fixed (a file-level operation is what makes a cloud-synced album restore the photo).
 *  - **`DIRECT_FILE` / `APP_TRASH` show no dialog at all.** The silent modes never call a request
 *    builder.
 *  - **A refused atomic move still moves the photo.** Provider-level refusal is handled *inside* the
 *    execution step (per item), not by aborting the batch, so no photo is ever dropped.
 */
object ApplyPipelinePolicy {

    /** First thing the pipeline has to do for a batch. */
    enum class Step {
        /** Build and launch `MediaStore.createWriteRequest` for the atomic half. */
        REQUEST_MOVE_WRITE,

        /** Build and launch the platform delete dialog for the delete half. */
        REQUEST_DELETE,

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
        /**
         * Moves whose source already is the target folder.
         *
         * They change nothing on disk or in MediaStore, so they must never raise a platform write
         * request, but they *are* a user decision that has to be settled and removed from the queue.
         * Before this counter existed a pure same-folder move looked like an empty batch and the
         * apply button silently did nothing.
         */
        val noOpMoveCount: Int = 0,
        /** Items to delete. */
        val deleteCount: Int,
        /**
         * How many of [deleteCount] items MediaStore can delete for us.
         *
         * Defaults to [deleteCount] so the pre-existing call sites keep their meaning ("everything
         * can be requested"), but the plan is explicit about it because a batch of purely unindexed
         * files must **not** raise a dialog: both request builders reject a batch with no media item
         * in it, and a dialog that can only fail would look like a bug to the user.
         */
        val requestableDeleteCount: Int = deleteCount,
        /** Queued "keep" decisions; they touch neither disk nor MediaStore but still settle. */
        val keepCount: Int = 0,
        /** Queued video-to-image conversions (`Screenshot` / `ScreenshotAndDelete`). */
        val conversionCount: Int = 0
    ) {
        val moveCount: Int get() = atomicMoveCount + degradedMoveCount + noOpMoveCount
        val hasMoves: Boolean get() = moveCount > 0
        val hasDeletes: Boolean get() = deleteCount > 0
        val hasConversions: Boolean get() = conversionCount > 0
        val hasKeeps: Boolean get() = keepCount > 0

        /** True when at least one item of the batch can go through a platform delete request. */
        val hasRequestableDeletes: Boolean get() = deleteCount > 0 && requestableDeleteCount > 0

        /** True when a write request is both needed and possible on this platform. */
        val needsMoveWriteRequest: Boolean
            get() = moveMode == MoveMode.MEDIA_STORE_ATOMIC &&
                atomicMoveCount > 0 &&
                sdkInt >= ANDROID_11

        /**
         * True when the delete half has to go through a platform request.
         *
         * `SYSTEM_TRASH` and `PERMANENT` both do on Android 11+: one `createTrashRequest` or
         * `createDeleteRequest` per batch. `APP_TRASH` never does - it is the silent in-app bin.
         */
        val needsDeleteRequest: Boolean
            get() = hasRequestableDeletes &&
                (deleteMode == DeleteMode.SYSTEM_TRASH || deleteMode == DeleteMode.PERMANENT) &&
                sdkInt >= ANDROID_11

        /** Only the system recycle bin is requested for `SYSTEM_TRASH`; kept for readability. */
        val needsSystemTrashRequest: Boolean
            get() = needsDeleteRequest && deleteMode == DeleteMode.SYSTEM_TRASH

        /** Only a permanent delete is requested for `PERMANENT`. */
        val needsPermanentDeleteRequest: Boolean
            get() = needsDeleteRequest && deleteMode == DeleteMode.PERMANENT
    }

    /** API level of Android 11, the first release with `createWriteRequest`/`createTrashRequest`. */
    const val ANDROID_11: Int = 30

    /**
     * The first step of the pipeline.
     *
     * The move write request always comes before the delete request, so a mixed batch grants its row
     * writes first and its deletes second.
     */
    fun firstStep(input: Input): Step = when {
        // Only a truly empty batch has nothing to do. Keeps, conversions and same-folder moves
        // still have to reach EXECUTE so the batch settles, the queue empties and the UI refreshes.
        !input.hasMoves && !input.hasDeletes && !input.hasConversions && !input.hasKeeps ->
            Step.NOTHING_TO_DO
        input.needsMoveWriteRequest -> Step.REQUEST_MOVE_WRITE
        input.needsDeleteRequest -> Step.REQUEST_DELETE
        else -> Step.EXECUTE
    }

    /**
     * The step that follows a *granted* move write request.
     *
     * Moves are executed first (the caller does that), and only then does the pipeline continue with
     * the delete half - which may still need its own dialog.
     */
    fun stepAfterMoveGrant(input: Input): Step = when {
        input.needsDeleteRequest -> Step.REQUEST_DELETE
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
     * The step that follows the user *dismissing* a delete request.
     *
     * Always [Step.NOTHING_TO_DO]: the delete half is never re-run as `File.delete()` or as an
     * `APP_TRASH` move, because that file-level operation is precisely what a cloud-synced album
     * treats as data loss and repairs by restoring the photo.
     */
    fun stepAfterDeleteCancelled(): Step = Step.NOTHING_TO_DO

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
