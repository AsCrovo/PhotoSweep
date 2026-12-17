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
 * Turns the queued changes of one batch, plus the frame extractions that actually succeeded, into
 * the exact move / delete lists the apply pipeline executes.
 *
 * The safety rule this type exists for: a `ScreenshotAndDelete` change may only delete its video
 * when the frame extraction produced an image. The old pipeline added the original video to the
 * delete half unconditionally, so a failed conversion deleted the one file the user could not get
 * back. The planner therefore keeps a failed conversion in [Plan.failedConversionPaths] and never
 * in [Plan.deletePaths], which is also what leaves the item queued for a retry or a manual change
 * of mind.
 *
 * Pure Kotlin on purpose: the failure branch is exactly the kind of rule that is only observable on
 * a device as "my video is gone", so it is pinned down by unit tests here instead.
 */
object ApplyBatchPlanner {

    /** What a queued change asks for. */
    enum class Kind {
        KEEP,
        MOVE,
        DELETE,
        SCREENSHOT,
        SCREENSHOT_AND_DELETE
    }

    /** One queued change reduced to the facts the plan needs. */
    data class RequestedChange(
        /** Absolute path of the queued item (the queue's identity for it). */
        val itemPath: String,
        val kind: Kind,
        /** Target folder a move asks for, when the action carries one. */
        val targetFolderPath: String? = null,
        /**
         * Absolute path of the image a conversion produced, or `null` when it produced none.
         *
         * Only [Kind.SCREENSHOT] and [Kind.SCREENSHOT_AND_DELETE] read this; for every other kind
         * it is ignored.
         */
        val convertedImagePath: String? = null
    )

    /** What the pipeline has to move and delete for this batch. */
    data class Plan(
        /** Item path -> target folder. The key is the original path, or the new image for a conversion. */
        val moveTargets: Map<String, String>,
        /** Original paths the pipeline may delete (plain deletes and *successful* conversions only). */
        val deletePaths: List<String>,
        /** Conversion items whose frame extraction produced no image. Never deleted. */
        val failedConversionPaths: Set<String>,
        /** Conversion items that did produce an image. */
        val succeededConversionPaths: Set<String>
    ) {
        val conversionCount: Int
            get() = failedConversionPaths.size + succeededConversionPaths.size

        /**
         * Safety invariant: nothing whose conversion failed is ever part of the delete half.
         *
         * True by construction in [plan]; exposed so a regression is caught by a test even if the
         * branch that fills the lists is edited.
         */
        val deletesOnlySucceededConversions: Boolean
            get() = deletePaths.none { it in failedConversionPaths }
    }

    /** Builds the move / delete lists for [changes]. */
    fun plan(changes: List<RequestedChange>): Plan {
        val moveTargets = LinkedHashMap<String, String>()
        val deletePaths = LinkedHashSet<String>()
        val failedConversions = LinkedHashSet<String>()
        val succeededConversions = LinkedHashSet<String>()

        changes.forEach { change ->
            when (change.kind) {
                Kind.KEEP -> Unit

                Kind.MOVE -> {
                    val target = change.targetFolderPath
                    if (!target.isNullOrBlank()) {
                        moveTargets[change.itemPath] = target
                    }
                }

                Kind.DELETE -> deletePaths += change.itemPath

                Kind.SCREENSHOT -> {
                    val imagePath = change.convertedImagePath
                    if (imagePath != null) {
                        succeededConversions += change.itemPath
                        change.targetFolderPath?.takeIf { it.isNotBlank() }?.let { target ->
                            moveTargets[imagePath] = target
                        }
                    } else {
                        // Pure conversion: nothing to delete, the video stays and the row is kept
                        // queued so the failure is visible in the summary sheet.
                        failedConversions += change.itemPath
                    }
                }

                Kind.SCREENSHOT_AND_DELETE -> {
                    val imagePath = change.convertedImagePath
                    if (imagePath != null) {
                        succeededConversions += change.itemPath
                        // The frame is safely on disk: only now may the original video go.
                        deletePaths += change.itemPath
                        change.targetFolderPath?.takeIf { it.isNotBlank() }?.let { target ->
                            moveTargets[imagePath] = target
                        }
                    } else {
                        failedConversions += change.itemPath
                        // Deliberately NOT added to `deletePaths`: a failed conversion must never
                        // take the original video with it.
                    }
                }
            }
        }

        // Defence in depth: whatever happened above, a failed conversion is never deleted.
        deletePaths.removeAll(failedConversions)

        return Plan(
            moveTargets = moveTargets,
            deletePaths = deletePaths.toList(),
            failedConversionPaths = failedConversions,
            succeededConversionPaths = succeededConversions
        )
    }
}
