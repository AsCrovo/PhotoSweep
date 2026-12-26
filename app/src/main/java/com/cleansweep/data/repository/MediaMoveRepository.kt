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

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.cleansweep.data.media.MediaStoreRowResolver
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.media.MediaStoreMovePlanner
import com.cleansweep.domain.media.MediaStorePathHelper
import com.cleansweep.domain.mover.HardenedFileMover
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes a move either as a **MediaStore row update** (plan A) or as a **hardened file-level move**
 * (plan C-1's `DIRECT_FILE`, and the fallback for every item MediaProvider cannot move atomically).
 *
 * ## Why the row update is the fix for the duplicate copies
 *
 * A Xiaomi / HyperOS gallery (and any two-way cloud album) watches its albums through MediaStore. A
 * `File.renameTo` makes one row disappear and a new one appear, which the sync engine reads as
 * "a photo was removed" and answers by downloading the original again: the user finds a copy in the
 * source album and a copy in the target album.
 *
 * `ContentResolver.update(uri, RELATIVE_PATH = …, DISPLAY_NAME = …)` moves the row itself. `_ID`,
 * `DATE_TAKEN`, `DATE_ADDED` and the media's identity all survive, so the sync engine sees "the same
 * photo, new folder" and has nothing to restore. On Android 11+ this needs a per-batch
 * `MediaStore.createWriteRequest` confirmation, which the swiper shows exactly once per batch.
 *
 * ## What is deliberately *not* done here
 *
 * No file is ever renamed and then deleted by `_ID`: `TrashRepository` documents that
 * `resolver.delete(uri, "_ID = ?", …)` on Android 11+ deletes the row *and its file*. The atomic path
 * only ever calls `update`, and the file-level path only ever calls `rename`/`copy`/`delete` on the
 * bytes - never a row delete.
 */
@Singleton
class MediaMoveRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rowResolver: MediaStoreRowResolver
) {

    private val logTag = "MediaMoveRepo"

    /** One requested move, with the queue's own [MediaItem] so the result can be built faithfully. */
    data class MoveItem(
        val item: MediaItem,
        val targetFolderPath: String
    )

    /** A planned batch: what can keep its MediaStore row, and what cannot. */
    data class PreparedMoves(
        val atomicMoves: List<MediaStoreMovePlanner.AtomicMove>,
        val degradedMoves: List<MediaStoreMovePlanner.DegradedMove>,
        val noOps: List<MediaStoreMovePlanner.MoveRequest>,
        /** The item each atomic move belongs to, keyed by source path. */
        val itemsByPath: Map<String, MediaItem>,
        /** One `createWriteRequest` per batch needs exactly these URIs. */
        val atomicUris: List<Uri>
    ) {
        val isEmpty: Boolean
            get() = atomicMoves.isEmpty() && degradedMoves.isEmpty() && noOps.isEmpty()

        /** True when nothing can be moved without asking the platform for write access first. */
        val needsWriteRequest: Boolean get() = atomicUris.isNotEmpty()
    }

    /** Result of one item, after either path. */
    data class MoveOutcome(
        val sourcePath: String,
        val successful: Boolean,
        /** The item as it now lives in the target album, when the move worked. */
        val resultingItem: MediaItem? = null,
        /** Where it failed, for the log and the user-facing summary. */
        val failureReason: String? = null
    )

    /** Result of a whole batch. */
    data class MoveBatchOutcome(val outcomes: List<MoveOutcome>) {
        val succeededPaths: Set<String> get() = outcomes.filter { it.successful }.map { it.sourcePath }.toSet()
        val failedPaths: Set<String> get() = outcomes.filterNot { it.successful }.map { it.sourcePath }.toSet()

        /** Old path -> new [MediaItem], the shape `completeChanges` expects. */
        val movedItems: Map<String, MediaItem>
            get() = outcomes
                .filter { it.successful && it.resultingItem != null }
                .associate { it.sourcePath to it.resultingItem!! }
    }

    // ------------------------------------------------------------ environment

    /**
     * Absolute roots that count as "the primary external volume".
     *
     * Both the canonical path (`/storage/emulated/0`) and the `/sdcard` alias are included, because a
     * target folder can arrive through either spelling depending on how the user picked it.
     */
    fun storageRoots(): List<String> {
        val roots = buildList {
            runCatching { Environment.getExternalStorageDirectory()?.absolutePath }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { add(it) }
            add(LEGACY_SDCARD_PATH)
        }
        return roots.distinct()
    }

    /**
     * Whether the platform can do an atomic move at all.
     *
     * API 30 is the first release with `MediaStore.createWriteRequest`; on API 29 the update is tried
     * without a request (see [executeAtomicMoves]), which is why this reports `true` from 29 on. Below
     * that, `RELATIVE_PATH` writes are not supported and every item degrades to the file path.
     */
    fun platformSupportsAtomicMove(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    // ---------------------------------------------------------------- planning

    /**
     * Resolves which requested moves can keep their MediaStore row.
     *
     * @param atomic when `false` (i.e. `DIRECT_FILE` mode) every item is degraded on purpose: the user
     *   explicitly asked for the silent path.
     */
    suspend fun prepareMoves(moves: List<MoveItem>, atomic: Boolean): PreparedMoves =
        withContext(Dispatchers.IO) {
            if (moves.isEmpty()) {
                return@withContext PreparedMoves(emptyList(), emptyList(), emptyList(), emptyMap(), emptyList())
            }
            val roots = storageRoots()
            val itemsByPath = moves.associate { it.item.id to it.item }

            val rowsByPath = if (atomic) {
                runCatching { rowResolver.findRowsByPaths(moves.map { it.item.id }) }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }

            val requests = moves.map { move ->
                val row = if (atomic) rowsByPath[move.item.id.trim()] else null
                MediaStoreMovePlanner.MoveRequest(
                    sourcePath = move.item.id,
                    targetFolderPath = move.targetFolderPath,
                    displayName = row?.displayName ?: move.item.displayName,
                    isVideo = move.item.isVideo || row?.isVideo == true,
                    mediaStoreRowId = row?.id
                )
            }

            val plan = MediaStoreMovePlanner.plan(
                requests = requests,
                storageRoots = roots,
                platformSupportsAtomicMove = platformSupportsAtomicMove(),
                takenNamesIn = { folderPath -> listNamesIn(folderPath) },
                atomicRequested = atomic
            )

            val uris = plan.atomicMoves.mapNotNull { atomicMove ->
                rowResolver.uriFor(atomicMove.request.mediaStoreRowId ?: return@mapNotNull null, atomicMove.request.isVideo)
            }

            Log.d(
                logTag,
                "prepareMoves: ${plan.atomicMoves.size} atomic, ${plan.degradedMoves.size} degraded " +
                    "(${MediaStoreMovePlanner.describeDegradeReasons(plan.degradedMoves)}), ${plan.noOps.size} no-op"
            )

            PreparedMoves(
                atomicMoves = plan.atomicMoves,
                degradedMoves = plan.degradedMoves,
                noOps = plan.noOps,
                itemsByPath = itemsByPath,
                atomicUris = uris
            )
        }

    private fun listNamesIn(folderPath: String): Set<String>? = try {
        val dir = File(folderPath)
        if (dir.isDirectory) dir.list()?.toSet() ?: emptySet() else emptySet()
    } catch (e: Exception) {
        Log.w(logTag, "Could not list $folderPath", e)
        null
    }

    // -------------------------------------------------------- write request

    /**
     * The single platform confirmation dialog for a batch of atomic moves (API 30+).
     *
     * Mirrors how the system recycle bin is requested: one `IntentSender` per batch, launched through
     * `ActivityResultContracts.StartIntentSenderForResult`. Returns `null` when the platform cannot
     * build the request, in which case the caller must fall back rather than silently proceed.
     */
    fun createWriteRequest(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty()) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            MediaStore.createWriteRequest(context.contentResolver, uris).intentSender
        } catch (e: Exception) {
            Log.e(logTag, "createWriteRequest failed for ${uris.size} URIs", e)
            null
        }
    }

    // ------------------------------------------------------------- execution

    /**
     * Executes [prepared] and reports one outcome per requested item.
     *
     * The atomic half runs first (one `update` per row), then every degraded item takes the hardened
     * file-level path. Nothing is re-scanned item by item: the caller scans the batch tails once.
     *
     * A row update that throws (`SecurityException` when the grant was revoked,
     * `IllegalArgumentException` / `UnsupportedOperationException` on ROMs that do not implement a
     * `RELATIVE_PATH` write, or a `0` row count) is not a failed move: the item is retried on the file
     * path so the photo still lands where the user asked. No file is ever lost that way.
     */
    suspend fun executeMoves(prepared: PreparedMoves): MoveBatchOutcome = withContext(Dispatchers.IO) {
        val outcomes = mutableListOf<MoveOutcome>()

        // 1. Atomic half.
        prepared.atomicMoves.forEach { atomicMove ->
            val item = prepared.itemsByPath[atomicMove.request.sourcePath]
            val outcome = moveRowAtomically(atomicMove, item)
            outcomes += outcome
        }

        // 2. File-level half: explicitly degraded items plus every atomic move that was refused.
        val needsFileMove = prepared.degradedMoves.map { degraded ->
            prepared.itemsByPath[degraded.request.sourcePath]?.let { item ->
                MoveItem(item, degraded.request.targetFolderPath)
            }
        }.filterNotNull()

        val refusedByProvider = outcomes
            .filterNot { it.successful }
            .mapNotNull { failed ->
                prepared.itemsByPath[failed.sourcePath]?.let { item ->
                    // Recover the target folder from the original plan.
                    val target = prepared.atomicMoves
                        .firstOrNull { it.request.sourcePath == failed.sourcePath }
                        ?.request
                        ?.targetFolderPath
                        ?: prepared.degradedMoves
                            .firstOrNull { it.request.sourcePath == failed.sourcePath }
                            ?.request
                            ?.targetFolderPath
                    target?.let { MoveItem(item, it) }
                }
            }

        val fileMoves = needsFileMove + refusedByProvider
        if (fileMoves.isNotEmpty()) {
            val byPath = mutableMapOf<String, MoveOutcome>()
            fileMoves.forEach { move -> byPath[move.item.id] = moveByFile(move) }
            // Replace the failed atomic outcomes with their file-level retry; drop the duplicates.
            val kept = outcomes.filter { it.successful || it.sourcePath !in byPath.keys }
            outcomes.clear()
            outcomes += kept
            outcomes += byPath.values
        }

        // 3. Items that were already where they were asked to go: nothing moves, nothing is lost.
        prepared.noOps.forEach { request ->
            val item = prepared.itemsByPath[request.sourcePath]
            outcomes += MoveOutcome(
                sourcePath = request.sourcePath,
                successful = true,
                resultingItem = item,
                failureReason = null
            )
        }

        MoveBatchOutcome(outcomes)
    }

    /**
     * One `ContentResolver.update` that renames the row in place.
     *
     * After a positive row count the item is rebuilt from MediaStore (the authoritative new
     * `_DATA`/`RELATIVE_PATH`), falling back to the path we predicted when the provider is slow to
     * reflect the write. **No `scanFile` is needed or wanted** for these rows: a scan would invite a
     * second provider write and re-introduce the mismatch this whole change removes.
     */
    private suspend fun moveRowAtomically(
        atomicMove: MediaStoreMovePlanner.AtomicMove,
        item: MediaItem?
    ): MoveOutcome {
        val sourcePath = atomicMove.request.sourcePath
        val rowId = atomicMove.request.mediaStoreRowId
            ?: return MoveOutcome(sourcePath, false, null, "no MediaStore row")

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, atomicMove.relativePath)
            put(MediaStore.MediaColumns.DISPLAY_NAME, atomicMove.displayName)
        }

        val uri = rowResolver.uriFor(rowId, atomicMove.request.isVideo)
        try {
            val rows = updateRow(uri, values)
            if (rows <= 0) {
                Log.w(logTag, "Atomic move returned $rows row(s) for $sourcePath, degrading to the file path")
                return MoveOutcome(sourcePath, false, null, "provider rejected the update (0 rows)")
            }
            val resulting = rebuildItemAfterAtomicMove(item, atomicMove, uri)
            Log.d(logTag, "Atomic move ok: $sourcePath -> ${atomicMove.expectedPath}")
            return MoveOutcome(sourcePath, true, resulting, null)
        } catch (e: SecurityException) {
            // The write grant was revoked mid-batch, or the ROM refuses the column outright.
            Log.w(logTag, "Atomic move denied for $sourcePath, degrading to the file path", e)
            return MoveOutcome(sourcePath, false, null, "SecurityException: ${e.message}")
        } catch (e: IllegalArgumentException) {
            Log.w(logTag, "Atomic move unsupported for $sourcePath, degrading to the file path", e)
            return MoveOutcome(sourcePath, false, null, "IllegalArgumentException: ${e.message}")
        } catch (e: UnsupportedOperationException) {
            Log.w(logTag, "Atomic move unsupported for $sourcePath, degrading to the file path", e)
            return MoveOutcome(sourcePath, false, null, "UnsupportedOperationException: ${e.message}")
        } catch (e: Exception) {
            Log.e(logTag, "Atomic move failed for $sourcePath, degrading to the file path", e)
            return MoveOutcome(sourcePath, false, null, e.message.orEmpty())
        }
    }

    private fun updateRow(uri: Uri, values: ContentValues): Int =
        context.contentResolver.update(uri, values, null, null)

    /**
     * Rebuilds the queue's [MediaItem] for a row that kept its identity.
     *
     * `_ID`, `DATE_TAKEN` and `SIZE` are unchanged by a `RELATIVE_PATH` update, so only the path, the
     * album and the URI need to be refreshed. The file is read from the predicted destination when
     * MediaProvider has not caught up yet, which is the case for a few hundred milliseconds on some
     * vendor ROMs.
     */
    private suspend fun rebuildItemAfterAtomicMove(
        original: MediaItem?,
        atomicMove: MediaStoreMovePlanner.AtomicMove,
        rowUri: Uri
    ): MediaItem {
        val freshPath = runCatching { rowResolver.findRow(atomicMove.expectedPath)?.dataPath }
            .getOrNull()
        val resolvedPath = freshPath?.takeIf { it.isNotBlank() } ?: atomicMove.expectedPath
        val targetFolder = atomicMove.expectedPath.substringBeforeLast('/', "")
        val fileSize = runCatching { File(resolvedPath).length() }.getOrDefault(0L)

        val base = original ?: MediaItem(
            id = resolvedPath,
            uri = rowUri,
            displayName = atomicMove.displayName,
            mimeType = defaultMimeType(atomicMove.request.isVideo),
            dateAdded = System.currentTimeMillis(),
            dateModified = System.currentTimeMillis(),
            size = fileSize,
            bucketId = targetFolder,
            bucketName = targetFolder.substringAfterLast('/'),
            isVideo = atomicMove.request.isVideo,
            width = 0,
            height = 0
        )
        return base.copy(
            id = resolvedPath,
            uri = rowUri,
            displayName = atomicMove.displayName,
            size = fileSize.takeIf { it > 0L } ?: base.size,
            bucketId = targetFolder,
            bucketName = targetFolder.substringAfterLast('/')
        )
    }

    /**
     * The hardened file-level move (plan C-1's silent path, and the fallback for degraded items).
     *
     * Delegates to [HardenedFileMover], which never overwrites a same-named file, streams + verifies
     * across volumes, keeps `lastModified` and rolls back a partial copy.
     */
    private fun moveByFile(move: MoveItem): MoveOutcome {
        val result = HardenedFileMover.move(
            ops = fileMoverOperations,
            sourcePath = move.item.id,
            targetFolderPath = move.targetFolderPath
        )
        if (!result.succeeded) {
            Log.e(logTag, "File-level move failed for ${move.item.id}: ${result.outcome}")
            return MoveOutcome(move.item.id, false, null, result.outcome.name)
        }
        val targetFolder = result.destinationPath.substringBeforeLast('/', "")
        val newItem = move.item.copy(
            id = result.destinationPath,
            uri = Uri.fromFile(File(result.destinationPath)),
            displayName = result.destinationName,
            size = runCatching { File(result.destinationPath).length() }.getOrDefault(move.item.size),
            bucketId = targetFolder,
            bucketName = targetFolder.substringAfterLast('/')
        )
        return MoveOutcome(move.item.id, true, newItem, null)
    }

    /** Real file system for [HardenedFileMover]; shared, because it holds no state. */
    private val fileMoverOperations: HardenedFileMover.FileOperations by lazy {
        HardenedFileMover.defaultFileOperations()
    }

    /**
     * Best-effort refresh of the *old* row after a file-level move.
     *
     * `DIRECT_FILE` mode deliberately avoids a `_ID` delete (see the class KDoc and
     * `TrashRepository`): on Android 11+ the `/sdcard` FUSE layer already rewrote the row's `_DATA`,
     * and deleting by id would take the file with it. Instead the old row is pointed at its new
     * relative path when the provider allows it; when it does not (`SecurityException`, 0 rows, an
     * unsupported column) the caller falls back to a single `scanPaths([oldPath, newPath])` at the
     * end of the batch.
     *
     * @return `true` when the old row was updated and no scan is needed for it.
     */
    suspend fun tryUpdateStaleRow(oldPath: String, newPath: String, isVideo: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val row = rowResolver.findRow(oldPath) ?: return@withContext false
                val targetFolder = newPath.substringBeforeLast('/', "")
                val relative = MediaStorePathHelper.toRelativePath(targetFolder, storageRoots())
                    ?: return@withContext false
                val displayName = MediaStorePathHelper.sanitizeDisplayName(newPath.substringAfterLast('/'))
                    ?: return@withContext false
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                }
                val rows = context.contentResolver.update(rowResolver.uriFor(row.id, row.isVideo || isVideo), values, null, null)
                Log.d(logTag, "Stale row update for $oldPath -> $newPath: $rows row(s)")
                rows > 0
            } catch (e: SecurityException) {
                Log.d(logTag, "Stale row update denied for $oldPath, a scan will fix it", e)
                false
            } catch (e: Exception) {
                Log.w(logTag, "Stale row update failed for $oldPath, a scan will fix it", e)
                false
            }
        }

    private fun defaultMimeType(isVideo: Boolean): String =
        if (isVideo) "video/mp4" else "image/jpeg"

    private companion object {
        /** `/sdcard` alias of the primary volume; still the spelling most pickers hand back. */
        const val LEGACY_SDCARD_PATH = "/sdcard"
    }
}
