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
 * Keeps the list of pending changes free of duplicate photos.
 *
 * This type exists because of a hard crash: a photo could end up in `pendingChanges` twice, once as
 * "keep" and once as "delete" (undo a swipe, skip it back into the queue, convert a video and then
 * delete it). The summary sheet derives its sections from that list, so the same photo appeared in two
 * sections at once — and `LazyColumn` throws as soon as two items share a key, which took the whole
 * review sheet down.
 *
 * Every write to the pending list therefore goes through one of the functions here. The guarantee is
 * simple and total: **at most one entry per photo, always the most recent one**. All functions are
 * pure and operate on a caller-supplied key extractor, so they can be unit tested on a plain JVM
 * (the real `PendingChange` carries an Android `Uri` and cannot be built in a local test).
 */
object PendingChangePolicy {

    /**
     * Adds [incoming] to [existing], replacing every earlier entry for the same photo.
     *
     * Replacement rather than accumulation is deliberate: "keep" after "delete" must mean "keep", not
     * "both". The surviving entry keeps the position of the newest decision, i.e. it moves to the end,
     * which matches where the user expects their last swipe to appear in the sheet.
     */
    fun <T> upsert(existing: List<T>, incoming: T, pathOf: (T) -> String): List<T> {
        val path = pathOf(incoming)
        // Fast path: the overwhelmingly common case is a photo that is not in the list yet.
        if (existing.none { pathOf(it) == path }) {
            return existing + incoming
        }
        return buildList(existing.size) {
            existing.forEach { candidate ->
                if (pathOf(candidate) != path) add(candidate)
            }
            add(incoming)
        }
    }

    /** Adds all of [incoming] with the same last-wins rule as [upsert]. */
    fun <T> upsertAll(existing: List<T>, incoming: List<T>, pathOf: (T) -> String): List<T> {
        if (incoming.isEmpty()) return existing
        val incomingPaths = incoming.mapTo(HashSet(incoming.size)) { pathOf(it) }
        val kept = existing.filterNot { pathOf(it) in incomingPaths }
        return kept + incoming
    }

    /**
     * Removes duplicate photos, keeping the last entry for each.
     *
     * Used when the list is restored from `SavedStateHandle` or from a previous, unfixed build, where
     * duplicates may already be on disk.
     */
    fun <T> deduplicate(changes: List<T>, pathOf: (T) -> String): List<T> {
        if (changes.size < 2) return changes
        val seen = HashSet<String>(changes.size)
        val result = ArrayList<T>(changes.size)
        // Walk backwards so the newest entry for a photo is the one that survives, then restore order.
        for (index in changes.indices.reversed()) {
            val candidate = changes[index]
            if (seen.add(pathOf(candidate))) {
                result.add(candidate)
            }
        }
        return result.asReversed()
    }

    /** Drops the entry for [path]; the request of an undo or of a discard. */
    fun <T> removeByPath(changes: List<T>, path: String, pathOf: (T) -> String): List<T> {
        if (changes.none { pathOf(it) == path }) return changes
        return changes.filterNot { pathOf(it) == path }
    }

    /** Drops every entry for the given [paths], in one pass. */
    fun <T> removeByPaths(changes: List<T>, paths: Set<String>, pathOf: (T) -> String): List<T> {
        if (paths.isEmpty()) return changes
        return changes.filterNot { pathOf(it) in paths }
    }

    /**
     * Replaces the entry for the photo of [updated] with [updated].
     *
     * Unlike [upsert] this keeps the original position: changing "delete" to "keep" must not reorder
     * the review sheet under the user's finger.
     */
    fun <T> replace(changes: List<T>, updated: T, pathOf: (T) -> String): List<T> {
        val path = pathOf(updated)
        if (changes.none { pathOf(it) == path }) return changes + updated
        return changes.map { candidate -> if (pathOf(candidate) == path) updated else candidate }
    }

    /** The entry for [path], if this photo already has a pending decision. */
    fun <T> findByPath(changes: List<T>, path: String, pathOf: (T) -> String): T? =
        changes.firstOrNull { pathOf(it) == path }

    /** True when [changes] still contains one of [paths]. */
    fun <T> containsAnyPath(changes: List<T>, paths: Set<String>, pathOf: (T) -> String): Boolean {
        if (paths.isEmpty()) return false
        return changes.any { pathOf(it) in paths }
    }

    /** Number of photos with a pending decision; the "Review Changes (n)" counter. */
    fun <T> distinctCount(changes: List<T>, pathOf: (T) -> String): Int =
        changes.mapTo(HashSet(changes.size)) { pathOf(it) }.size
}
