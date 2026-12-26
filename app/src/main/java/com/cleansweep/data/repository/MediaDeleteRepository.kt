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

package com.cleansweep.data.repository

import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.cleansweep.data.media.MediaStoreRowResolver
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.media.MediaScanFilter
import com.cleansweep.domain.mover.DeleteRequestPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes the delete half of the swiper the same way [MediaMoveRepository] executes a move: through
 * one MediaStore batch request per batch, never through a silent file-level fallback.
 *
 * ## Why a resolver call is not enough
 *
 * `ContentResolver.delete(uri, "_ID IN (…)", ids)` looks like the supported way to delete media, and
 * it is used to be - until Android 11. From API 30 on, deleting a row of media **this app did not
 * create** without a `createDeleteRequest` grant throws `SecurityException`; the old code caught it
 * and quietly called `File.delete()` instead. Two bad things follow:
 *
 *  - the file disappears while MediaProvider never records a deletion, so a cloud-synced album
 *    (Xiaomi / HyperOS Gallery, Google Photos camera upload) reads it as "local data lost" and pulls
 *    the original back down. The user deletes a photo and it reappears - the bug being fixed;
 *  - on the ROMs that do NOT throw, a bare `_ID` delete takes the row *and its file* with it, which
 *    is why the in-app bin never deletes by id (see `TrashRepository`).
 *
 * `MediaStore.createDeleteRequest` is the platform's own answer: one confirmation dialog per batch,
 * and MediaProvider deletes the row and the bytes itself, in one atomic action the sync engine
 * understands. It must **not** be followed by a second `ContentResolver.delete`: the row is already
 * gone and a second call either throws or, worse, is a no-op that hides a real failure.
 *
 * ## What this class guarantees
 *
 *  - one request dialog per batch, built from concrete
 *    `content://media/external/{images|video}/media/<id>` URIs (a batch containing a
 *    `content://media/external/file/<id>` URI is rejected by the platform with "All requested items
 *    must be Media items");
 *  - the batch is split into indexed (dialog) and unindexed (file-level) halves, so one unindexed
 *    file can no longer take the whole batch down;
 *  - after a granted dialog the result is verified on the file system (`!File(path).exists()`), so
 *    "settled" always means "really gone";
 *  - a cancelled or unbuildable dialog degrades to **nothing**: the caller keeps every item queued.
 */
@Singleton
class MediaDeleteRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rowResolver: MediaStoreRowResolver
) {

    private val logTag = "MediaDeleteRepo"

    /** One planned delete: what the platform request covers and what only the file system can. */
    data class DeletePlan(
        val kind: DeleteRequestPolicy.RequestKind,
        /** Paths the platform request covers. */
        val requestPaths: List<String>,
        /** Paths without a MediaStore row; deleted at the file level and verified. */
        val directFilePaths: List<String>,
        /** One `content://…/{images,video}/media/<id>` URI per entry of [requestPaths]. */
        val requestUris: List<Uri>,
        /** Row ids of [requestPaths], used by the API 29 `ContentResolver.delete` branch. */
        val requestRowIds: List<Long>
    ) {
        val isEmpty: Boolean get() = requestPaths.isEmpty() && directFilePaths.isEmpty()
        val needsSystemRequest: Boolean
            get() = kind != DeleteRequestPolicy.RequestKind.NONE &&
                requestUris.isNotEmpty()
        val allPaths: List<String> get() = (requestPaths + directFilePaths).distinct()
    }

    /** Result of one item. [successful] is only ever `true` when the item is provably gone. */
    data class DeleteOutcome(
        val path: String,
        val successful: Boolean,
        val failureReason: String? = null
    )

    // ---------------------------------------------------------------- planning

    /**
     * Resolves [items] into a [DeletePlan] for [deleteMode] on [sdkInt].
     *
     * The lookup is by absolute path through [MediaStoreRowResolver], which is the same resolution
     * the atomic move and the system-bin request use. That matters for correctness, not just for
     * tidiness: Android picks a spelling of the storage root (`/sdcard` vs `/storage/emulated/0`)
     * and a row is only found when it matches, so a second, hand-rolled query is a second chance to
     * get it wrong.
     */
    suspend fun prepareDelete(
        items: List<MediaItem>,
        deleteMode: DeleteMode,
        sdkInt: Int
    ): DeletePlan = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext DeletePlan(DeleteRequestPolicy.RequestKind.NONE, emptyList(), emptyList(), emptyList(), emptyList())
        }

        val paths = items.map { it.id.trim() }.filter { it.isNotBlank() }.distinct()
        if (paths.isEmpty()) {
            return@withContext DeletePlan(DeleteRequestPolicy.RequestKind.NONE, emptyList(), emptyList(), emptyList(), emptyList())
        }

        val kind = DeleteRequestPolicy.requestKindFor(deleteMode, sdkInt)
        if (kind == DeleteRequestPolicy.RequestKind.NONE) {
            // APP_TRASH, or a platform without the API: the caller's own path handles every item.
            return@withContext DeletePlan(
                kind = DeleteRequestPolicy.RequestKind.NONE,
                requestPaths = emptyList(),
                directFilePaths = paths,
                requestUris = emptyList(),
                requestRowIds = emptyList()
            )
        }

        val rowsByPath = runCatching { rowResolver.findRowsByPaths(paths) }.getOrDefault(emptyMap())
        val policyPlan = DeleteRequestPolicy.plan(
            candidates = paths.map { path ->
                DeleteRequestPolicy.Candidate(path = path, isIndexed = rowsByPath.containsKey(path))
            },
            deleteMode = deleteMode,
            sdkInt = sdkInt
        )

        val requestUris = policyPlan.requestPaths.mapNotNull { path ->
            rowsByPath[path]?.let { row -> rowResolver.uriFor(row.id, row.isVideo) }
        }
        val requestRowIds = policyPlan.requestPaths.mapNotNull { path -> rowsByPath[path]?.id }

        Log.d(
            logTag,
            "prepareDelete: ${policyPlan.requestPaths.size} via ${policyPlan.kind}, " +
                "${policyPlan.directFilePaths.size} file-level (mode=$deleteMode, sdk=$sdkInt)"
        )

        DeletePlan(
            kind = policyPlan.kind,
            requestPaths = policyPlan.requestPaths,
            directFilePaths = policyPlan.directFilePaths,
            requestUris = requestUris,
            requestRowIds = requestRowIds
        )
    }

    // --------------------------------------------------------- request builder

    /**
     * The one platform confirmation dialog for a permanent batch (API 30+).
     *
     * Returns `null` when the platform refuses to build the request. The caller must then abandon
     * the batch rather than fall back to `File.delete()`, because a silent file delete is exactly
     * what makes a cloud-synced album restore the photo.
     */
    fun createDeleteRequest(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty()) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        } catch (e: Exception) {
            Log.e(logTag, "createDeleteRequest failed for ${uris.size} URI(s)", e)
            null
        }
    }

    /** The one platform confirmation dialog for a system-recycle-bin batch (API 30+). */
    fun createTrashRequest(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty()) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            MediaStore.createTrashRequest(context.contentResolver, uris, true).intentSender
        } catch (e: Exception) {
            Log.e(logTag, "createTrashRequest failed for ${uris.size} URI(s)", e)
            null
        }
    }

    // -------------------------------------------------------------- execution

    /**
     * Deletes the unindexed half of a plan (`directFilePaths`) and verifies every file.
     *
     * Only these paths are touched: the indexed half was already handled inside the platform dialog,
     * and deleting it again here would either throw or mask a real failure.
     *
     * The old paths are re-scanned (fire-and-forget) so MediaProvider drops a stale row if one exists;
     * scanning is what tells the provider "this path is gone", which a plain `File.delete` never does.
     */
    suspend fun deleteUnindexedFiles(paths: List<String>): List<DeleteOutcome> = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext emptyList()

        val outcomes = mutableListOf<DeleteOutcome>()
        val deletedPaths = mutableListOf<String>()

        paths.forEach { path ->
            val trimmed = path.trim()
            if (trimmed.isEmpty()) {
                outcomes += DeleteOutcome(path, successful = true, failureReason = null)
                return@forEach
            }
            val file = File(trimmed)
            // Already gone is the desired end state, and it is not an error.
            if (!file.exists()) {
                outcomes += DeleteOutcome(trimmed, successful = true)
                return@forEach
            }
            val deleted = runCatching { file.delete() }.getOrDefault(false)
            val gone = !File(trimmed).exists()
            if (deleted || gone) {
                deletedPaths += trimmed
                outcomes += DeleteOutcome(trimmed, successful = true)
            } else {
                Log.w(logTag, "File-level delete failed for $trimmed")
                outcomes += DeleteOutcome(trimmed, successful = false, failureReason = "file delete failed")
            }
        }

        if (deletedPaths.isNotEmpty()) {
            scanPathsQuietly(deletedPaths)
        }
        outcomes
    }

    /**
     * The API 29 `PERMANENT` branch.
     *
     * Below Android 11 there is no `createDeleteRequest`, so the best available sequence is:
     * `ContentResolver.delete` on the concrete media URI first (it removes row *and* file in one go
     * when the provider allows it), then a verified file-level delete for whatever survived. Only the
     * old paths of the items that really went are scanned.
     */
    suspend fun deleteIndexedWithoutRequest(
        requestPaths: List<String>,
        requestUris: List<Uri>
    ): List<DeleteOutcome> = withContext(Dispatchers.IO) {
        if (requestPaths.isEmpty()) return@withContext emptyList()
        require(requestPaths.size == requestUris.size) {
            "requestPaths (${requestPaths.size}) and requestUris (${requestUris.size}) must be 1:1 aligned"
        }

        val urisByPath = requestPaths.zip(requestUris).toMap()
        val outcomes = mutableListOf<DeleteOutcome>()
        val deletedPaths = mutableListOf<String>()

        requestPaths.forEach { path ->
            val uri = urisByPath[path]
            var gone: Boolean

            if (uri != null) {
                gone = try {
                    val rows = context.contentResolver.delete(uri, null, null)
                    rows > 0 || !File(path).exists()
                } catch (e: SecurityException) {
                    Log.w(logTag, "Resolver delete denied for $path, falling back to the file", e)
                    false
                } catch (e: Exception) {
                    Log.w(logTag, "Resolver delete failed for $path, falling back to the file", e)
                    false
                }
            } else {
                gone = false
            }

            if (!gone) {
                // Permission or provider refuse: the file system is the only remaining path. It is
                // verified below, so a failure is reported instead of being counted as a delete.
                gone = runCatching { File(path).delete() }.getOrDefault(false) || !File(path).exists()
            }

            if (!File(path).exists()) gone = true

            if (gone) {
                deletedPaths += path
                outcomes += DeleteOutcome(path, successful = true)
            } else {
                Log.e(logTag, "Permanent delete failed for $path on API ${Build.VERSION.SDK_INT}")
                outcomes += DeleteOutcome(path, successful = false, failureReason = "delete failed")
            }
        }

        if (deletedPaths.isNotEmpty()) {
            // Old paths only: a scan of the removed path is what drops the stale row.
            scanPathsQuietly(deletedPaths)
        }
        outcomes
    }

    /**
     * Confirms, per path, that the platform request really removed the item.
     *
     * `createDeleteRequest` and `createTrashRequest` both answer `RESULT_OK` before the provider has
     * necessarily finished, so the answer alone is not proof. Asking the file system is: a path that
     * no longer exists means the deletion landed. Both platform actions make the original path go
     * away - `createDeleteRequest` removes the file, and `createTrashRequest` renames it in place to
     * `.trashed-<timestamp>-<name>` - so `!File(path).exists()` is the right question for either.
     *
     * A path that is still there stays queued, which is the honest outcome: the queue must never
     * claim to have removed a photo the user can still see in the album, and it must never scan that
     * path again either (that would invite the second provider write this change removes).
     */
    suspend fun verifyGone(paths: List<String>): List<DeleteOutcome> =
        withContext(Dispatchers.IO) {
            if (paths.isEmpty()) return@withContext emptyList()
            val pending = paths.toMutableList()
            val goneSet = mutableSetOf<String>()
            val delaysMs = longArrayOf(0L, 120L, 240L, 400L)

            for (waitMs in delaysMs) {
                if (waitMs > 0L) delay(waitMs)
                val iterator = pending.iterator()
                while (iterator.hasNext()) {
                    val path = iterator.next()
                    val gone = runCatching { !File(path).exists() }.getOrDefault(false)
                    if (gone) {
                        goneSet += path
                        iterator.remove()
                    }
                }
                if (pending.isEmpty()) break
            }

            paths.map { path ->
                if (path in goneSet) {
                    DeleteOutcome(path, successful = true)
                } else {
                    Log.w(logTag, "Item still present after the platform request: $path")
                    DeleteOutcome(path, successful = false, failureReason = "still present")
                }
            }
        }

    /** Row ids for the API 29 delete branch; one per item, `null` when the item is not indexed. */
    suspend fun rowIdFor(path: String): Long? = withContext(Dispatchers.IO) {
        runCatching { rowResolver.findRow(path)?.id }.getOrNull()
    }

    // ------------------------------------------------------------- internals

    /**
     * Fire-and-forget scan of paths that no longer exist.
     *
     * A scan of a missing path is what asks MediaProvider to drop the stale row, and it is a no-op
     * when the provider already handled the deletion. Never awaited: the delete must not wait for
     * the scanner, and nothing depends on the callback.
     */
    private fun scanPathsQuietly(paths: List<String>) {
        val targets = paths
            .map { it.trim() }
            .filter { it.isNotEmpty() && !MediaScanFilter.isIgnoredFileName(File(it).name) }
            .distinct()
        if (targets.isEmpty()) return
        try {
            MediaScannerConnection.scanFile(context, targets.toTypedArray(), null, null)
        } catch (e: Exception) {
            Log.w(logTag, "Quiet MediaScanner request failed for ${targets.size} path(s)", e)
        }
    }
}
