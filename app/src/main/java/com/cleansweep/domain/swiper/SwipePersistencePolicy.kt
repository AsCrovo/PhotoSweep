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

import com.cleansweep.data.db.entity.MediaDecision

/**
 * The decision string a swipe is stored with (plan A-1).
 *
 * This is the single most consequential mapping in the app, and it used to be wrong: a swipe wrote
 * the final `DELETE` / `MOVE` that only applying the batch should write, so a task reopened after a
 * process kill could not tell "queued" from "done" and dropped every unapplied photo.
 *
 * The rules:
 *  - **delete / move → `PENDING_*`** while queued, the final value only when the batch settled;
 *  - **keep → `KEEP` immediately**, because keeping a photo has no disk side effect and is final the
 *    moment the user decides it. The same-session undo is still exact - `pendingChanges` holds the
 *    entry and `revertChange` clears the row;
 *  - **screenshot → `SKIP`**, the pre-existing degradation kept on purpose: no schema field carries
 *    the frame timestamp, so a conversion is never *claimed* done and the item stays reviewable;
 *  - **screenshot-and-delete → `PENDING_DELETE` / `DELETE`**, since the destructive half is the part
 *    that must not be forgotten.
 *
 * Extracted here (rather than living inside `SwiperViewModel.persistDecision`) so every branch is
 * unit tested on a plain JVM; the ViewModel only supplies "was this executed or only queued".
 */
object SwipePersistencePolicy {

    /** What a swipe asks for. Mirrors the UI's `SwiperAction` without depending on it. */
    enum class Action {
        KEEP,
        DELETE,
        MOVE,
        SCREENSHOT,
        SCREENSHOT_AND_DELETE
    }

    /**
     * The decision to store for [action].
     *
     * @param executed `false` while the swipe is only queued (which is the normal case - every swipe
     *   goes into the batch first), `true` once the file operation really ran.
     */
    fun decisionFor(action: Action, executed: Boolean): String = when (action) {
        Action.KEEP -> MediaDecision.KEEP
        Action.DELETE -> if (executed) MediaDecision.DELETE else MediaDecision.PENDING_DELETE
        Action.MOVE -> if (executed) MediaDecision.MOVE else MediaDecision.PENDING_MOVE
        // Deliberately never "final": a conversion is a queued job whose frame timestamp lives only in
        // the UI action, so the photo stays reviewable instead of being claimed done.
        Action.SCREENSHOT -> MediaDecision.SKIP
        Action.SCREENSHOT_AND_DELETE ->
            if (executed) MediaDecision.DELETE else MediaDecision.PENDING_DELETE
    }

    /**
     * True when [decision] may be added to the "already final" mirror (`taskDecidedPaths`).
     *
     * A queued swipe must never qualify, or the progress bar and the task status would count work that
     * has not happened.
     */
    fun countsAsFinal(decision: String): Boolean = MediaDecision.isFinal(decision)
}
