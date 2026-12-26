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
import com.cleansweep.domain.mover.MoveVerificationPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
        val failureReason: String? = null,
        /** True when this item actually executed via the file-level mover (needs MediaStore refresh). */
        val usedFileLevelMove: Boolean = false,
        /** Structured verification verdict for diagnostics and user-facing failure wording. */
        val verificationCode: MoveVerificationPolicy.ResultCode? = null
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
     * The atomic half runs first (one `update` per row + strict post-move landing verification),
     * then items that the planner explicitly routed to the file-level path run through
     * [HardenedFileMover] (also verified on disk).
     *
     * **Crucial cloud-sync & anti-fake-move rule:** an atomic move that is refused by MediaProvider
     * (`0 rows`, `SecurityException`, `IllegalArgumentException`) or fails post-move landing
     * verification (source still in original album, destination missing, wrong folder, size mismatch)
     * is **never** silently downgraded to `File.renameTo` / copy and **never** reported as `MOVED`.
     * It stays failed so the item remains queued and the user sees the exact reason.
     */
    suspend fun executeMoves(prepared: PreparedMoves): MoveBatchOutcome = withContext(Dispatchers.IO) {
        val outcomes = mutableListOf<MoveOutcome>()

        // 1. Atomic half: strictly verified, never silently downgraded to file-level move.
        prepared.atomicMoves.forEach { atomicMove ->
            val item = prepared.itemsByPath[atomicMove.request.sourcePath]
            outcomes += moveRowAtomically(atomicMove, item)
        }

        // 2. File-level half: only items explicitly planned for the file path (`DIRECT_FILE` mode
        //    or planner-degraded such as unindexed / cross-volume / non-standard directory).
        val fileMoves = prepared.degradedMoves.mapNotNull { degraded ->
            prepared.itemsByPath[degraded.request.sourcePath]?.let { item ->
                MoveItem(item, degraded.request.targetFolderPath)
            }
        }
        fileMoves.forEach { move ->
            outcomes += moveByFile(move)
        }

        // 3. Items that were already where they were asked to go: nothing moves, nothing is lost.
        prepared.noOps.forEach { request ->
            val item = prepared.itemsByPath[request.sourcePath]
            outcomes += MoveOutcome(
                sourcePath = request.sourcePath,
                successful = true,
                resultingItem = item,
                failureReason = null,
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.VERIFIED
            )
        }

        MoveBatchOutcome(outcomes)
    }

    /**
     * One `ContentResolver.update` that moves the row in place, followed by strict landing
     * verification against both the live MediaStore row (`_ID`) and the physical filesystem.
     *
     * A positive row count from `update()` is NOT proof on its own on Android 11+ / MIUI / HyperOS:
     * vendor ROMs can return `1` while leaving the source file behind or rejecting `RELATIVE_PATH`
     * silently. Only when the source file is gone, the destination file exists inside the target
     * folder with matching size, and the updated row agrees does this return `successful = true`.
     */
    private suspend fun moveRowAtomically(
        atomicMove: MediaStoreMovePlanner.AtomicMove,
        item: MediaItem?
    ): MoveOutcome {
        val sourcePath = atomicMove.request.sourcePath
        val rowId = atomicMove.request.mediaStoreRowId
            ?: return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = "no MediaStore row",
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
            )

        val expectedSize = runCatching { File(sourcePath).length() }
            .getOrDefault(item?.size ?: 0L)
            .takeIf { it > 0L }
            ?: (item?.size ?: 0L)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, atomicMove.relativePath)
            // Keep ContentValues minimal when no collision rename is needed to avoid vendor ROM quirks.
            if (atomicMove.displayName != atomicMove.request.displayName) {
                put(MediaStore.MediaColumns.DISPLAY_NAME, atomicMove.displayName)
            }
        }

        val uri = rowResolver.uriFor(rowId, atomicMove.request.isVideo)
        try {
            val rows = updateRow(uri, values)
            if (rows <= 0) {
                Log.w(logTag, "Atomic move returned $rows row(s) for $sourcePath")
                return MoveOutcome(
                    sourcePath = sourcePath,
                    successful = false,
                    resultingItem = null,
                    failureReason = "provider rejected the update (0 rows)",
                    usedFileLevelMove = false,
                    verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
                )
            }
        } catch (e: SecurityException) {
            Log.w(logTag, "Atomic move denied for $sourcePath", e)
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = "SecurityException: ${e.message}",
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
            )
        } catch (e: IllegalArgumentException) {
            Log.w(logTag, "Atomic move unsupported for $sourcePath", e)
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = "IllegalArgumentException: ${e.message}",
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
            )
        } catch (e: UnsupportedOperationException) {
            Log.w(logTag, "Atomic move unsupported for $sourcePath", e)
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = "UnsupportedOperationException: ${e.message}",
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
            )
        } catch (e: Exception) {
            Log.e(logTag, "Atomic move failed for $sourcePath", e)
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = e.message.orEmpty(),
                usedFileLevelMove = false,
                verificationCode = MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
            )
        }

        // Strict post-move landing verification with short polling for FUSE / provider flush.
        val roots = storageRoots()
        val targetFolder = atomicMove.request.normalizedTargetFolder
        var lastVerdict: MoveVerificationPolicy.Verdict? = null
        var lastUpdatedRow: MediaStoreRowResolver.RowInfo? = null

        for (waitMs in VERIFY_POLL_DELAYS_MS) {
            if (waitMs > 0L) delay(waitMs)
            val updatedRow = runCatching { rowResolver.findRowByUri(uri) }.getOrNull()
            lastUpdatedRow = updatedRow
            val candidateDest = MoveVerificationPolicy.resolveAtomicDestinationPath(
                expectedPath = atomicMove.expectedPath,
                targetFolderPath = targetFolder,
                updatedRowDataPath = updatedRow?.dataPath,
                storageRoots = roots
            )
            val sourceFile = File(sourcePath)
            val destFile = File(candidateDest)
            val sourceExists = runCatching { sourceFile.exists() }.getOrDefault(true)
            val destExists = runCatching { destFile.exists() }.getOrDefault(false)
            val destIsDir = runCatching { destFile.isDirectory }.getOrDefault(false)
            val destSize = if (destExists && !destIsDir) {
                runCatching { destFile.length() }.getOrDefault(0L)
            } else {
                0L
            }

            val verdict = MoveVerificationPolicy.verifyAtomicMove(
                MoveVerificationPolicy.AtomicMoveSnapshot(
                    sourcePath = sourcePath,
                    expectedPath = atomicMove.expectedPath,
                    targetFolderPath = targetFolder,
                    expectedRelativePath = atomicMove.relativePath,
                    storageRoots = roots,
                    expectedFileSize = expectedSize,
                    sourceExists = sourceExists,
                    destinationPath = candidateDest,
                    destinationExists = destExists,
                    destinationIsDirectory = destIsDir,
                    destinationFileSize = destSize,
                    updatedRowDataPath = updatedRow?.dataPath,
                    updatedRowRelativePath = updatedRow?.relativePath
                )
            )
            lastVerdict = verdict
            if (verdict.isVerified) {
                val resolvedPath = verdict.resolvedDestinationPath ?: candidateDest
                val resulting = rebuildVerifiedItemAfterAtomicMove(
                    original = item,
                    atomicMove = atomicMove,
                    rowUri = uri,
                    resolvedPath = resolvedPath,
                    updatedRow = updatedRow,
                    verifiedSize = destSize
                )
                Log.d(logTag, "Atomic move verified: $sourcePath -> $resolvedPath")
                return MoveOutcome(
                    sourcePath = sourcePath,
                    successful = true,
                    resultingItem = resulting,
                    failureReason = null,
                    usedFileLevelMove = false,
                    verificationCode = MoveVerificationPolicy.ResultCode.VERIFIED
                )
            }
        }

        val failedCode = lastVerdict?.code ?: MoveVerificationPolicy.ResultCode.DEST_MISSING
        val detail = lastVerdict?.detail ?: "row=${lastUpdatedRow?.dataPath}, rel=${lastUpdatedRow?.relativePath}"
        Log.e(logTag, "Atomic move FAILED verification for $sourcePath -> ${atomicMove.expectedPath}: $failedCode ($detail)")
        return MoveOutcome(
            sourcePath = sourcePath,
            successful = false,
            resultingItem = null,
            failureReason = "${failedCode.name}: $detail",
            usedFileLevelMove = false,
            verificationCode = failedCode
        )
    }

    private fun updateRow(uri: Uri, values: ContentValues): Int =
        context.contentResolver.update(uri, values, null, null)

    /**
     * Rebuilds the queue's [MediaItem] using the verified destination path and row metadata.
     */
    private fun rebuildVerifiedItemAfterAtomicMove(
        original: MediaItem?,
        atomicMove: MediaStoreMovePlanner.AtomicMove,
        rowUri: Uri,
        resolvedPath: String,
        updatedRow: MediaStoreRowResolver.RowInfo?,
        verifiedSize: Long
    ): MediaItem {
        val targetFolder = resolvedPath.substringBeforeLast('/', atomicMove.request.normalizedTargetFolder)
        val displayName = updatedRow?.displayName?.takeIf { it.isNotBlank() }
            ?: resolvedPath.substringAfterLast('/', atomicMove.displayName)
        val fileSize = verifiedSize.takeIf { it > 0L } ?: (updatedRow?.size ?: 0L)

        val base = original ?: MediaItem(
            id = resolvedPath,
            uri = rowUri,
            displayName = displayName,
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
            displayName = displayName,
            size = fileSize.takeIf { it > 0L } ?: base.size,
            bucketId = targetFolder,
            bucketName = targetFolder.substringAfterLast('/')
        )
    }

    /**
     * The hardened file-level move (plan C-1's silent path, and planner-degraded items).
     *
     * Delegates to [HardenedFileMover], which never overwrites a same-named file, streams + verifies
     * across volumes, keeps `lastModified`, rolls back partial copies or leftover-source failures,
     * and then double-checks landing state with [MoveVerificationPolicy.verifyFileMove].
     */
    private fun moveByFile(move: MoveItem): MoveOutcome {
        val sourcePath = move.item.id
        val expectedSize = runCatching { File(sourcePath).length() }
            .getOrDefault(move.item.size)
            .takeIf { it > 0L }
            ?: move.item.size

        val result = HardenedFileMover.move(
            ops = fileMoverOperations,
            sourcePath = sourcePath,
            targetFolderPath = move.targetFolderPath
        )
        if (!result.succeeded) {
            val code = when (result.outcome) {
                HardenedFileMover.Outcome.SOURCE_STILL_EXISTS ->
                    MoveVerificationPolicy.ResultCode.SOURCE_STILL_EXISTS
                HardenedFileMover.Outcome.SOURCE_DELETE_FAILED ->
                    MoveVerificationPolicy.ResultCode.SOURCE_DELETE_FAILED
                HardenedFileMover.Outcome.SIZE_MISMATCH ->
                    MoveVerificationPolicy.ResultCode.SIZE_MISMATCH
                else -> MoveVerificationPolicy.ResultCode.DEST_MISSING
            }
            Log.e(logTag, "File-level move failed for $sourcePath: ${result.outcome}")
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = result.outcome.name,
                usedFileLevelMove = true,
                verificationCode = code
            )
        }

        val destFile = File(result.destinationPath)
        val sourceExists = runCatching { File(sourcePath).exists() }.getOrDefault(true)
        val destExists = runCatching { destFile.exists() }.getOrDefault(false)
        val destIsDir = runCatching { destFile.isDirectory }.getOrDefault(false)
        val destSize = if (destExists && !destIsDir) {
            runCatching { destFile.length() }.getOrDefault(0L)
        } else {
            0L
        }

        val verdict = MoveVerificationPolicy.verifyFileMove(
            MoveVerificationPolicy.FileMoveSnapshot(
                sourcePath = sourcePath,
                destinationPath = result.destinationPath,
                targetFolderPath = move.targetFolderPath.trim().trimEnd('/'),
                storageRoots = storageRoots(),
                expectedFileSize = expectedSize,
                sourceExists = sourceExists,
                destinationExists = destExists,
                destinationIsDirectory = destIsDir,
                destinationFileSize = destSize
            )
        )
        if (!verdict.isVerified) {
            Log.e(logTag, "File-level move FAILED verification for $sourcePath: ${verdict.code} (${verdict.detail})")
            return MoveOutcome(
                sourcePath = sourcePath,
                successful = false,
                resultingItem = null,
                failureReason = "${verdict.code.name}: ${verdict.detail.orEmpty()}",
                usedFileLevelMove = true,
                verificationCode = verdict.code
            )
        }

        val targetFolder = result.destinationPath.substringBeforeLast('/', "")
        val newItem = move.item.copy(
            id = result.destinationPath,
            uri = Uri.fromFile(destFile),
            displayName = result.destinationName,
            size = destSize.takeIf { it > 0L } ?: move.item.size,
            bucketId = targetFolder,
            bucketName = targetFolder.substringAfterLast('/')
        )
        return MoveOutcome(
            sourcePath = sourcePath,
            successful = true,
            resultingItem = newItem,
            failureReason = null,
            usedFileLevelMove = true,
            verificationCode = MoveVerificationPolicy.ResultCode.VERIFIED
        )
    }

    /** Real file system for [HardenedFileMover]; shared, because it holds no state. */
    private val fileMoverOperations: HardenedFileMover.FileOperations by lazy {
        HardenedFileMover.defaultFileOperations()
    }

    /**
     * Best-effort refresh of the *old* row after a verified file-level move.
     *
     * `DIRECT_FILE` mode deliberately avoids a `_ID` delete (see the class KDoc and
     * `TrashRepository`): on Android 11+ the `/sdcard` FUSE layer may rewrite the row's `_DATA`,
     * and deleting by id would take the file with it. Instead the old row is pointed at its new
     * relative path when the provider allows it and then verified via `findRowByUri`. When it does
     * not (`SecurityException`, 0 rows, verification mismatch) the caller falls back to a single
     * `scanPaths([oldPath, newPath])` for those unverified paths.
     *
     * @return `true` only when the MediaStore row is confirmed to point at [newPath].
     */
    suspend fun tryUpdateStaleRow(oldPath: String, newPath: String, isVideo: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (!File(newPath).exists()) return@withContext false
                val roots = storageRoots()
                val row = rowResolver.findRow(oldPath) ?: return@withContext false
                val targetFolder = newPath.substringBeforeLast('/', "")
                val relative = MediaStorePathHelper.toRelativePath(targetFolder, roots)
                    ?: return@withContext false
                if (MoveVerificationPolicy.isRowPointingToDestination(
                        rowDataPath = row.dataPath,
                        rowRelativePath = row.relativePath,
                        newPath = newPath,
                        targetFolderPath = targetFolder,
                        expectedRelativePath = relative,
                        storageRoots = roots
                    )
                ) {
                    return@withContext true
                }
                val displayName = MediaStorePathHelper.sanitizeDisplayName(newPath.substringAfterLast('/'))
                    ?: return@withContext false
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                    if (displayName != row.displayName) {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    }
                }
                val uri = rowResolver.uriFor(row.id, row.isVideo || isVideo)
                val rows = context.contentResolver.update(uri, values, null, null)
                Log.d(logTag, "Stale row update for $oldPath -> $newPath: $rows row(s)")
                if (rows <= 0) return@withContext false
                val refreshed = runCatching { rowResolver.findRowByUri(uri) }.getOrNull()
                val oldGone = runCatching { !File(oldPath).exists() }.getOrDefault(false)
                oldGone && MoveVerificationPolicy.isRowPointingToDestination(
                    rowDataPath = refreshed?.dataPath,
                    rowRelativePath = refreshed?.relativePath,
                    newPath = newPath,
                    targetFolderPath = targetFolder,
                    expectedRelativePath = relative,
                    storageRoots = roots
                )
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

        /** Short backoff polling window while MediaProvider / FUSE flushes an atomic rename. */
        val VERIFY_POLL_DELAYS_MS = longArrayOf(0L, 120L, 240L, 400L)
    }
}
