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

package com.cleansweep.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.media.MediaStorePathHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Looks MediaStore rows up by absolute path.
 *
 * This is the single place that knows how a `file://`-style path maps to a concrete media collection
 * URI, so the in-app recycle bin (`createTrashRequest`) and the atomic move (`createWriteRequest`)
 * cannot disagree. Both platform APIs reject anything that is not a *media* item with "All requested
 * items must be Media items", which is why the generic `content://media/external/file/<id>` URI the
 * rest of the app carries is never handed to them: only
 * `content://media/external/{images|video}/media/<id>` is.
 *
 * Extracted from `TrashRepository.findMediaStoreUri`, which had the correct logic but was private
 * and therefore duplicated for the move path.
 */
@Singleton
class MediaStoreRowResolver @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val logTag = "MediaStoreRows"

    /** The facts about one indexed row that a move decision needs. */
    data class RowInfo(
        val id: Long,
        val mediaType: Int,
        val isVideo: Boolean,
        /** `MediaStore.MediaColumns.DATA`, i.e. the absolute path MediaProvider believes in. */
        val dataPath: String?,
        /** `MediaStore.MediaColumns.RELATIVE_PATH`; `null` below API 29 or for odd providers. */
        val relativePath: String?,
        val displayName: String?,
        val size: Long
    )

    /**
     * The concrete collection URI of the row at [path], or `null` when [path] is not indexed as an
     * image or a video.
     */
    suspend fun findUri(path: String): Uri? = withContext(Dispatchers.IO) {
        findRow(path)?.let { row -> uriFor(row.id, row.isVideo) }
    }

    /** Batch form of [findUri]; unindexed paths are simply absent from the result. */
    suspend fun findUris(paths: List<String>): Map<String, Uri> = withContext(Dispatchers.IO) {
        findRowsByPaths(paths).mapValues { (_, row) -> uriFor(row.id, row.isVideo) }
    }

    /**
     * Batch lookup of MediaStore rows by absolute paths using chunked `WHERE _DATA IN (...)` queries
     * to avoid N+1 Binder round-trips on large albums or batches.
     *
     * Primary-volume aliases (`/storage/emulated/0` vs `/sdcard`) are expanded automatically so a
     * path mismatch never causes a real indexed row to look unindexed.
     */
    suspend fun findRowsByPaths(paths: List<String>): Map<String, RowInfo> = withContext(Dispatchers.IO) {
        val unique = paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (unique.isEmpty()) return@withContext emptyMap()

        val roots = storageRoots()
        val primaryRoot = roots.firstOrNull() ?: "/storage/emulated/0"
        // Alias spelling -> caller path(s) so matched rows are returned under the caller's exact key.
        val aliasToCallerPaths = HashMap<String, MutableList<String>>(unique.size * 2)
        unique.forEach { callerPath ->
            val variants = listOf(
                callerPath,
                MediaStorePathHelper.canonicalizePath(callerPath, roots, primaryRoot),
                MediaStorePathHelper.canonicalizePath(callerPath, roots, LEGACY_SDCARD_PATH)
            ).filter { it.isNotEmpty() }.distinct()
            variants.forEach { variant ->
                aliasToCallerPaths.getOrPut(variant) { mutableListOf() }.add(callerPath)
            }
        }

        val result = HashMap<String, RowInfo>(unique.size)
        val projection = rowProjection()
        val queryUri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

        aliasToCallerPaths.keys.toList().chunked(QUERY_CHUNK_SIZE).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val selection = "${MediaStore.Files.FileColumns.DATA} IN ($placeholders)"
            try {
                context.contentResolver.query(
                    queryUri,
                    projection,
                    selection,
                    chunk.toTypedArray(),
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    val typeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)

                    while (cursor.moveToNext()) {
                        val mediaType = cursor.getInt(typeCol)
                        if (mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE &&
                            mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                        ) continue
                        val dataPath = cursor.getString(dataCol) ?: continue
                        val row = RowInfo(
                            id = cursor.getLong(idCol),
                            mediaType = mediaType,
                            isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                            dataPath = dataPath,
                            relativePath = if (relCol >= 0) cursor.getString(relCol) else null,
                            displayName = cursor.getString(nameCol),
                            size = cursor.getLong(sizeCol)
                        )
                        aliasToCallerPaths[dataPath]?.forEach { callerKey ->
                            result[callerKey] = row
                        }
                        result.putIfAbsent(dataPath, row)
                    }
                }
            } catch (e: Exception) {
                Log.w(logTag, "Batch MediaStore lookup failed for ${chunk.size} path(s)", e)
            }
        }
        result
    }

    /** The full row behind [path] (alias-aware), or `null` when it is not an image/video row. */
    suspend fun findRow(path: String): RowInfo? = withContext(Dispatchers.IO) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return@withContext null
        findRowsByPaths(listOf(trimmed))[trimmed]
    }

    /**
     * Looks up a single row directly by its concrete MediaStore URI (`_ID`).
     *
     * Used right after an atomic `update(RELATIVE_PATH, ...)` so post-move verification inspects
     * the exact row that was updated rather than guessing from an expected path.
     */
    suspend fun findRowByUri(uri: Uri): RowInfo? = withContext(Dispatchers.IO) {
        try {
            val projection = rowProjection()
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val typeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)

                val inferredVideo = uri.pathSegments.contains("video")
                val mediaType = if (typeCol >= 0) {
                    cursor.getInt(typeCol)
                } else if (inferredVideo) {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                } else {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                }
                if (mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE &&
                    mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                ) {
                    return@use null
                }
                RowInfo(
                    id = cursor.getLong(idCol),
                    mediaType = mediaType,
                    isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                    dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null,
                    relativePath = relativePathOf(cursor),
                    displayName = if (nameCol >= 0) cursor.getString(nameCol) else null,
                    size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                )
            }
        } catch (e: Exception) {
            Log.w(logTag, "MediaStore lookup by URI failed for $uri", e)
            null
        }
    }

    private fun storageRoots(): List<String> {
        val primary = runCatching { Environment.getExternalStorageDirectory()?.absolutePath }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        return buildList {
            if (primary != null) add(primary)
            add(LEGACY_SDCARD_PATH)
        }.distinct()
    }

    private fun rowProjection(): Array<String> = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.Files.FileColumns.DATA,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.MediaColumns.RELATIVE_PATH
    )

    /** `RELATIVE_PATH` is only present from API 29 on; resolve it leniently. */
    private fun relativePathOf(cursor: android.database.Cursor): String? {
        val index = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        if (index < 0) return null
        return cursor.getString(index)
    }

    /**
     * `content://media/<volume>/{images|video}/media/<id>`.
     *
     * Built from [MediaStore.VOLUME_EXTERNAL] rather than the deprecated
     * `Images.Media.EXTERNAL_CONTENT_URI`, which expands to the same value on every supported
     * release but reads as if it were still supported.
     */
    fun uriFor(id: Long, isVideo: Boolean): Uri {
        val collection = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        }
        return ContentUris.withAppendedId(collection, id)
    }

    /** True for `content://media/<volume>/{images,video}/media/<id>` URIs. */
    fun isConcreteMediaUri(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        val segments = uri.pathSegments
        if (segments.size < 4) return false
        if (segments[0] != "external" && !segments[0].startsWith("external")) return false
        val collection = segments[1]
        return (collection == "images" || collection == "video") && segments[2] == "media"
    }

    /**
     * Content URIs for [items], used to build a batch `createTrashRequest` or `createWriteRequest`.
     *
     * Resolved by path even for `content://` items, because the app's own items carry the generic
     * `files` collection URI; items that are nowhere to be found in MediaStore are skipped, since
     * both platform request builders only accept indexed media.
     */
    suspend fun resolveMediaUris(items: List<MediaItem>): List<Uri> = withContext(Dispatchers.IO) {
        val rowsByPath = findRowsByPaths(items.map { it.id })
        items.mapNotNull { item ->
            try {
                rowsByPath[item.id.trim()]?.let { row -> uriFor(row.id, row.isVideo) }
                    ?: item.uri.takeIf { isConcreteMediaUri(it) }
            } catch (e: Exception) {
                Log.w(logTag, "Could not resolve a MediaStore URI for ${item.id}", e)
                null
            }
        }.distinct()
    }

    private companion object {
        const val QUERY_CHUNK_SIZE = 200
        const val LEGACY_SDCARD_PATH = "/sdcard"
    }
}
