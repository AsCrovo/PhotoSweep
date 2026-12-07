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

package com.cleansweep.domain.media

import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.model.SortableMedia
import com.cleansweep.domain.model.sortedByMediaOrder

/**
 * The in-memory album cache: one already parsed `List<MediaItem>` per album path.
 *
 * Opening a 13'000 photo album used to mean a MediaStore cursor query, a directory listing and a full
 * re-sort every single time the swiper was reopened. None of that changes between two visits unless the
 * album actually changed, so the parsed result is kept here and only re-ordered per [MediaSortOrder]
 * when the user picks a different sort — which is a pure CPU operation on already-built objects.
 *
 * Thread safety: a sweep of the swiper, the task list and the session setup screen can ask for the same
 * album concurrently, so the map is guarded by a single lock and every entry is published immutably
 * (a `List` that is never mutated after being stored).
 *
 * Invalidation is explicit and comes from two directions:
 *  - in-app writes (delete, move, restore) call [invalidate] / [update] for the touched albums;
 *  - external MediaStore changes call [invalidate] with `null` to drop everything, because we cannot
 *    know which album a photo taken by the camera belongs to.
 *
 * Pure Kotlin/JVM on purpose: no Android types are touched, so the eviction and ordering rules can be
 * unit tested without a device.
 */
class MediaBucketCache(private val maxBuckets: Int = DEFAULT_MAX_BUCKETS) {

    private val lock = Any()
    private val buckets = LinkedHashMap<String, List<SortableMedia>>(16, 0.75f, true)

    /** Number of albums currently held; exposed for diagnostics and tests. */
    val size: Int
        get() = synchronized(lock) { buckets.size }

    /**
     * The cached items of one album, or null when it was never loaded (or has been invalidated).
     *
     * The returned list is the stored snapshot and must not be mutated.
     */
    fun <T : SortableMedia> get(albumPath: String): List<T>? {
        val cached = synchronized(lock) { buckets[albumPath] } ?: return null
        @Suppress("UNCHECKED_CAST")
        return cached as? List<T>
    }

    /** Stores [items] as the new snapshot for [albumPath], evicting the least recently used album. */
    fun <T : SortableMedia> put(albumPath: String, items: List<T>) {
        synchronized(lock) {
            buckets[albumPath] = items
            while (buckets.size > maxBuckets) {
                val eldest = buckets.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next()
                    eldest.remove()
                } else {
                    break
                }
            }
        }
    }

    /** Drops one album, or every album when [albumPath] is null. */
    fun invalidate(albumPath: String? = null) {
        synchronized(lock) {
            if (albumPath == null) {
                buckets.clear()
            } else {
                buckets.remove(albumPath)
            }
        }
    }

    /**
     * Replaces [albumPath] with `transform(currentItems)`, leaving the cache untouched when the album
     * is not cached (it will be loaded fresh next time anyway).
     */
    fun update(albumPath: String, transform: (List<SortableMedia>) -> List<SortableMedia>) {
        synchronized(lock) {
            val current = buckets[albumPath] ?: return
            buckets[albumPath] = transform(current)
        }
    }

    /** Forgets every album that contains [mediaPaths]; used after in-app deletes and moves. */
    fun invalidateContaining(mediaPaths: Set<String>) {
        if (mediaPaths.isEmpty()) return
        synchronized(lock) {
            val affected = buckets.entries
                .filter { (_, items) -> items.any { it.sortId in mediaPaths } }
                .map { it.key }
            affected.forEach { buckets.remove(it) }
        }
    }

    /**
     * Drops [mediaPaths] from every cached album.
     *
     * Called after an in-app delete: the photos are gone for certain, so the cached snapshots can be
     * repaired in place instead of being thrown away and re-queried.
     */
    fun evictMedia(mediaPaths: Set<String>) {
        if (mediaPaths.isEmpty()) return
        synchronized(lock) {
            val repaired = buckets.mapValues { (_, items) ->
                if (items.none { it.sortId in mediaPaths }) return@mapValues items
                items.filterNot { it.sortId in mediaPaths }
            }
            buckets.putAll(repaired)
        }
    }

    companion object {
        /**
         * Four albums is enough for the swiper plus a couple of prefetches, and keeps the retained
         * heap bounded: a 13'000 item album is roughly 3 MB of [com.cleansweep.data.model.MediaItem]s.
         */
        const val DEFAULT_MAX_BUCKETS = 4

        /**
         * Re-orders an already parsed album for [sortOrder].
         *
         * Kept here rather than in the repository so the "cache then sort" contract is expressed in
         * one place: [MediaItem] implements [SortableMedia], so this is a plain `sortedByMediaOrder`.
         */
        fun <T : SortableMedia> sorted(items: List<T>, sortOrder: MediaSortOrder): List<T> =
            items.sortedByMediaOrder(sortOrder)
    }
}
