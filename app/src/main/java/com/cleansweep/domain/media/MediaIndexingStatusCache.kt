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

import javax.inject.Inject
import javax.inject.Singleton

/**
 * A snapshot of "how much of the library is indexed", together with the moment it was measured.
 *
 * The timestamp is part of the payload on purpose: the settings page has to tell the user how old
 * the number is, otherwise a cached value is indistinguishable from a fresh scan.
 */
data class MediaIndexingSnapshot(
    val indexed: Int,
    val total: Int,
    val unindexedUserFiles: Int,
    val unindexedHiddenFiles: Int,
    val unindexedFilePaths: List<String>,
    val lastCheckedAtMillis: Long
) {
    /** Unindexed files that the user can actually act on (hidden ones are noise by design). */
    val unindexedUserCount: Int get() = unindexedUserFiles
}

/**
 * In-memory cache of the last media indexing measurement.
 *
 * The settings page used to re-measure on every visit: [refreshIndexingStatus] cleared the state,
 * queried MediaStore, walked every unindexed path and only then rendered anything, so opening
 * "Settings" always cost a full query and showed a spinner in place of numbers that had not
 * changed since the last visit.
 *
 * This cache lets the page paint the previous result (with its `lastCheckedAtMillis`) instantly and
 * only re-measure when the user asks for it - the refresh button, an explicit full scan, or a scan
 * that just finished.
 *
 * `@Singleton` on purpose: the value has to survive the view model, which is recreated every time
 * the settings destination is entered.
 */
@Singleton
class MediaIndexingStatusCache @Inject constructor() {

    @Volatile
    private var snapshot: MediaIndexingSnapshot? = null

    /** The last measurement, or null when nothing has been measured in this process yet. */
    fun get(): MediaIndexingSnapshot? = snapshot

    /** Stores a fresh measurement; always stamps it with the current time. */
    fun put(
        indexed: Int,
        total: Int,
        unindexedUserFiles: Int,
        unindexedHiddenFiles: Int,
        unindexedFilePaths: List<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): MediaIndexingSnapshot {
        val value = MediaIndexingSnapshot(
            indexed = indexed,
            total = total,
            unindexedUserFiles = unindexedUserFiles,
            unindexedHiddenFiles = unindexedHiddenFiles,
            unindexedFilePaths = unindexedFilePaths,
            lastCheckedAtMillis = nowMillis
        )
        snapshot = value
        return value
    }

    /**
     * Drops the cached value.
     *
     * Called when the library changes underneath us (a media folder was forgotten, history reset),
     * because showing a stale "everything indexed" figure after the user just deleted an album
     * would be a lie the refresh button would have to correct.
     */
    fun invalidate() {
        snapshot = null
    }
}
