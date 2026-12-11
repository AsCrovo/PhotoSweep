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

package com.cleansweep.domain.repository

import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.model.FolderDetails
import com.cleansweep.domain.model.IndexingStatus
import com.cleansweep.domain.model.MediaSortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MediaRepository {
    /**
     * Streams the media of [bucketIds] in batches, already ordered by [sortOrder].
     *
     * The default keeps the historical behaviour (newest modified first) so callers that
     * do not care about ordering are unaffected.
     *
     * @param forceRefresh when true the in-memory album cache is bypassed and rebuilt, which is what
     * external MediaStore changes and "pull to refresh" need.
     */
    fun getMediaFromBuckets(
        bucketIds: List<String>,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_MODIFIED_DESC,
        forceRefresh: Boolean = false
    ): Flow<List<MediaItem>>

    /**
     * Drops cached albums after an in-app delete or move.
     *
     * [mediaPaths] identifies the photos that are gone (or that moved out of their album); passing
     * `null` drops every album and is the safe choice whenever the change set is unknown.
     */
    fun invalidateMediaCache(mediaPaths: Set<String>? = null)
    suspend fun createNewFolder(folderName: String, parentDirectory: String?): Result<String>
    /**
     * Moves one file at the file-system level.
     *
     * @param scanNow whether this call asks MediaScanner about the old and the new path itself. Batch
     *   callers pass `false` and issue a single scan for the whole batch instead (see [moveMedia]),
     *   which is what removed the duplicate scan per moved photo.
     */
    suspend fun moveMediaToFolder(
        mediaId: String,
        targetFolderId: String,
        scanNow: Boolean = true
    ): MediaItem?
    /**
     * Deletes [items] at the resolver/file level and reports whether the whole batch succeeded.
     *
     * **Not used by the swiper's delete pipeline any more, and that is deliberate.** On Android 11+
     * `ContentResolver.delete(… "_ID IN (…)" …)` is refused for media this app did not create, and
     * the old fallback to `File.delete()` is exactly what makes a cloud-synced album (Xiaomi /
     * HyperOS, Google Photos) treat the photo as "lost locally" and download it again. The pipeline
     * now goes through `MediaDeleteRepository` + `MediaStore.createDeleteRequest` /
     * `createTrashRequest` instead (see `DeleteRequestPolicy`).
     *
     * Kept because it is still a reasonable primitive for callers that own the media they delete;
     * do not route a user-visible "delete this photo from my album" through it.
     */
    suspend fun deleteMedia(items: List<MediaItem>): Boolean
    /**
     * File-level batch move; scans once at the end and only for the items that actually moved.
     *
     * @return source path -> the item's new identity, for the items that moved successfully.
     */
    suspend fun moveMedia(mediaIds: List<String>, targetFolders: List<String>): Map<String, MediaItem>
    suspend fun getFolderExistence(folderIds: Set<String>): Map<String, Boolean>
    suspend fun getFolderNames(folderIds: Set<String>): Map<String, String>
    suspend fun getFoldersFromPaths(folderPaths: Set<String>): List<Pair<String, String>>
    fun getRecentFolders(limit: Int): Flow<List<Pair<String, String>>>
    fun getFoldersSortedByRecentMedia(): Flow<List<Pair<String, String>>>
    suspend fun getFoldersWithProcessedMedia(): List<Pair<String, String>>
    suspend fun getAllFolderPaths(): List<String>
    suspend fun getCachedFolderSnapshot(): List<Pair<String, String>>
    suspend fun getInitialFolderDetails(): List<FolderDetails>
    suspend fun hasCache(): Boolean
    suspend fun checkForChangesAndInvalidate(): Boolean
    fun invalidateFolderCache()
    suspend fun cleanupGhostFolders()
    suspend fun getMediaFoldersWithDetails(forceRefresh: Boolean): List<FolderDetails>
    fun observeMediaFoldersWithDetails(): Flow<List<FolderDetails>>
    suspend fun handleFolderRename(oldPath: String, newPath: String)
    suspend fun handleFolderMove(sourcePath: String, destinationPath: String)
    suspend fun isDirectory(path: String): Boolean
    suspend fun getSubdirectories(path: String): List<String>
    fun observeAllFolders(): Flow<List<Pair<String, String>>>
    suspend fun scanFolders(folderPaths: List<String>)
    suspend fun scanPathsAndWait(paths: List<String>): Boolean
    suspend fun getUnindexedMediaPaths(): List<String>
    suspend fun getMediaStoreKnownPaths(): Set<String>
    suspend fun getAllMediaFilePaths(): Set<String>
    suspend fun getMediaItemsFromPaths(paths: List<String>): List<MediaItem>
    suspend fun removeFoldersFromCache(paths: Set<String>)
    suspend fun getIndexingStatus(): IndexingStatus
    suspend fun triggerFullMediaStoreScan(): Boolean
    val isPerformingBackgroundRefresh: StateFlow<Boolean>
}
