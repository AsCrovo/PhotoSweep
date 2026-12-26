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
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Log
import com.cleansweep.data.db.entity.TrashItemEntity
import com.cleansweep.data.db.dao.TrashDao
import com.cleansweep.data.media.MediaStoreRowResolver
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.trash.AppTrashMoveVerification
import com.cleansweep.domain.trash.TrashPathHelper
import com.cleansweep.domain.trash.TrashItemRemovalPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Result of one `moveToAppTrash` / `restoreItems` / `permanentlyDeleteItems` batch.
 */
data class TrashBatchResult(
    val succeeded: Int,
    val failed: Int
) {
    val total: Int get() = succeeded + failed
    val allSucceeded: Boolean get() = failed == 0
}

/**
 * The in-app recycle bin.
 *
 * Deleted photos are moved into the hidden `.PhotoSweepTrash` directory on the shared external
 * storage. That directory carries a `.nomedia` marker, so neither MediaStore nor a vendor gallery
 * (Xiaomi's included) indexes what sits inside it: the photo disappears from the album the moment
 * it is moved. The row this repository writes into `trash_items` is what makes the delete
 * reversible — it remembers the original path, so [restoreItems] can put the file back and ask
 * MediaScanner to pick it up again, and it remembers `expiresAt`, so [purgeExpiredAndOrphans] can
 * drop anything older than 30 days on its own.
 *
 * All file naming, collision and expiry rules live in [TrashPathHelper] and are unit tested there;
 * this class only touches the disk, MediaStore and Room.
 */
@Singleton
class TrashRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trashDao: TrashDao,
    private val rowResolver: MediaStoreRowResolver
) {

    private val logTag = "TrashRepository"

    /** Everything currently in the bin, newest first. */
    val trashItemsFlow: Flow<List<TrashItemEntity>> = trashDao.observeAll()

    /** Number of items in the bin, for the entry badge. */
    val trashCountFlow: Flow<Int> = trashDao.observeCount()

    /** Bytes the bin holds, for the header statistics. */
    val trashTotalBytesFlow: Flow<Long> = trashDao.observeTotalBytes()

    // ------------------------------------------------------------- directory

    /** The hidden directory backing the bin. */
    fun trashDirectory(): File =
        File(Environment.getExternalStorageDirectory(), TrashPathHelper.TRASH_DIR_NAME)

    /**
     * Makes sure the bin directory and its `.nomedia` marker exist.
     *
     * Called before every disk operation, because the user (or a "cleaner" app) can wipe the
     * hidden folder at any time and a missing `.nomedia` would put every trashed photo back into
     * the system gallery.
     */
    suspend fun ensureTrashDirectory(): File = withContext(Dispatchers.IO) {
        val dir = trashDirectory()
        if (!dir.exists()) {
            val created = dir.mkdirs()
            Log.d(logTag, "Created trash directory ${dir.absolutePath}: $created")
        }
        val noMedia = File(dir, TrashPathHelper.NOMEDIA_FILE_NAME)
        if (!noMedia.exists()) {
            try {
                noMedia.createNewFile()
                // Keep the file empty and private-ish; the content is irrelevant, the name is not.
                noMedia.setLastModified(System.currentTimeMillis())
            } catch (e: Exception) {
                Log.e(logTag, "Failed to create ${noMedia.absolutePath}", e)
            }
        }
        dir
    }

    // ---------------------------------------------------------- move to bin

    /**
     * Moves [items] into the hidden bin.
     *
     * For each item: pick a collision-free name, move the bytes (`renameTo` when the bin is on the
     * same volume, a sized, verified stream copy otherwise), **verify the destination really
     * exists**, refresh MediaStore for the old path so the album stops showing the photo, and only
     * then persist the [TrashItemEntity] that makes the delete reversible.
     *
     * ## Why the order and the verification matter (Android 11+ FUSE)
     *
     * On Android 11+ `/sdcard` goes through MediaProvider's FUSE layer. Vendor ROMs (HyperOS/MIUI,
     * ColorOS, One UI) react to a `renameTo` into `.PhotoSweepTrash/` by rewriting `_DATA` of the
     * *existing* MediaStore row to the new path - the row keeps its `_ID`. A cleanup that then ran
     * `resolver.delete(uri, "_ID = ?", …)` deleted that very row *together with the file we just
     * moved*, so the bin filled up and was emptied again by the orphan purge: the user saw an
     * empty recycle bin after every delete. [refreshMediaStoreForOriginals] therefore only
     * re-scans the old paths and never deletes by id, and a row is only written once
     * [AppTrashMoveVerification.check] confirmed the bytes arrived.
     */
    suspend fun moveToAppTrash(items: List<MediaItem>): TrashBatchResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext TrashBatchResult(0, 0)

        // `.nomedia` has to exist *before* the first file lands in the folder: otherwise a
        // MediaProvider that indexes aggressively can pick the moved photo up in the same scan.
        val dir = ensureTrashDirectory()
        var succeeded = 0
        var failed = 0
        val rows = mutableListOf<TrashItemEntity>()
        val movedOriginalPaths = mutableListOf<String>()

        items.forEach { item ->
            val source = resolveSourceFile(item)
            if (source == null || !source.exists() || !source.isFile) {
                Log.w(logTag, "Cannot trash ${item.id}: source file missing")
                // The original is already gone; that is the end state the user asked for, but
                // there is nothing to restore, so nothing gets recorded.
                failed++
                return@forEach
            }

            val uuidPrefix = java.util.UUID.randomUUID().toString().replace("-", "")
            val trashName = TrashPathHelper.trashFileName(
                timestamp = System.currentTimeMillis(),
                uuidPrefix = uuidPrefix,
                displayName = item.displayName.ifBlank { source.name }
            )
            val destination = File(dir, trashName)
            val expectedSize = source.length()

            val moved = moveFile(source, destination)
            if (!moved) {
                Log.e(logTag, "Failed to move ${source.absolutePath} into the bin")
                failed++
                return@forEach
            }

            // A row is only ever written for a file that is provably in the bin: a row whose file
            // is missing is deleted again by purgeExpiredAndOrphans() and the user is left with an
            // empty recycle bin.
            val check = AppTrashMoveVerification.check(
                expectedSize = expectedSize,
                destinationExists = destination.exists(),
                destinationIsFile = destination.isFile,
                destinationLength = destination.length()
            )
            if (!AppTrashMoveVerification.isRecordable(check)) {
                Log.e(
                    logTag,
                    "Move to bin not verified for ${source.absolutePath} ($check); " +
                        "restoring the original when possible."
                )
                // The bytes are still at the destination in the size-mismatch case and gone in the
                // missing case; in both situations the original path must not be reported as
                // trashed, so put the file back if the move left it reachable.
                if (check != AppTrashMoveVerification.MoveCheck.MISSING) {
                    moveFile(destination, source)
                }
                failed++
                return@forEach
            }

            movedOriginalPaths += source.absolutePath

            val now = System.currentTimeMillis()
            rows += TrashItemEntity(
                originalPath = source.absolutePath,
                trashPath = destination.absolutePath,
                displayName = item.displayName.ifBlank { source.name },
                mimeType = item.mimeType,
                size = destination.length().takeIf { it > 0L } ?: item.size,
                isVideo = item.isVideo,
                deletedAt = now,
                expiresAt = TrashPathHelper.expiryFor(now)
            )
            succeeded++
        }

        // Old paths only: one batched scan makes MediaProvider drop stale rows without N IPC calls.
        // Never delete by `_ID` here - see the KDoc of moveToAppTrash for the FUSE data-loss it causes.
        if (movedOriginalPaths.isNotEmpty()) {
            refreshMediaStoreForOriginals(movedOriginalPaths)
        }

        if (rows.isNotEmpty()) {
            try {
                trashDao.insertAll(rows)
            } catch (e: Exception) {
                Log.e(logTag, "Failed to persist ${rows.size} trash rows; attempting rollback", e)
                rows.forEach { row ->
                    val dest = File(row.trashPath)
                    val orig = File(row.originalPath)
                    if (dest.exists() && !orig.exists()) {
                        if (moveFile(dest, orig)) {
                            succeeded--
                            failed++
                        }
                    }
                }
            }
        }

        // The bin directory is hidden, but a scan keeps any pre-existing stale thumbnail honest.
        scanPaths(listOf(dir.absolutePath))

        Log.d(logTag, "moveToAppTrash: $succeeded moved, $failed failed")
        TrashBatchResult(succeeded, failed)
    }

    // -------------------------------------------------------------- restore

    /**
     * Puts the selected rows back on their original paths.
     *
     * Missing parent directories are recreated, a name that is already taken gets the usual
     * `IMG_001 (1).jpg` suffix, and MediaScanner is told about every restored file so the gallery
     * picks it up again right away.
     */
    suspend fun restoreItems(ids: List<Long>): TrashBatchResult = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext TrashBatchResult(0, 0)

        val rows = trashDao.getByIds(ids)
        var succeeded = 0
        var failed = 0
        val restoredPaths = mutableListOf<String>()
        val removedRowIds = mutableListOf<Long>()

        rows.forEach { row ->
            val source = File(row.trashPath)
            if (!source.exists() || !source.isFile) {
                Log.w(logTag, "Restore skipped, trashed file missing: ${row.trashPath}")
                // The file is gone, so the row is meaningless; drop it so the bin stays truthful.
                removedRowIds += row.id
                failed++
                return@forEach
            }

            val target = resolveRestoreTarget(row)
            val targetParent = target.parentFile
            if (targetParent != null && !targetParent.exists()) {
                val created = targetParent.mkdirs()
                Log.d(logTag, "Recreated ${targetParent.absolutePath}: $created")
            }

            if (!moveFile(source, target)) {
                Log.e(logTag, "Failed to restore ${row.trashPath} to ${target.absolutePath}")
                failed++
                return@forEach
            }

            restoredPaths += target.absolutePath
            removedRowIds += row.id
            succeeded++
        }

        if (removedRowIds.isNotEmpty()) {
            try {
                trashDao.deleteByIds(removedRowIds)
            } catch (e: Exception) {
                Log.e(logTag, "Failed to drop ${removedRowIds.size} restored rows", e)
            }
        }

        // Tell the system gallery these files exist again.
        scanPaths(restoredPaths)

        Log.d(logTag, "restoreItems: $succeeded restored, $failed failed")
        TrashBatchResult(succeeded, failed)
    }

    /** Original path, or a de-duplicated neighbour of it when something already sits there. */
    private fun resolveRestoreTarget(row: TrashItemEntity): File {
        val original = File(row.originalPath)
        val parent = original.parentFile ?: return File(row.displayName)
        if (!original.exists()) return original

        val taken = parent.list()?.toSet() ?: emptySet()
        val safeName = TrashPathHelper.resolveRestoreName(row.displayName, taken)
        return File(parent, safeName)
    }

    // -------------------------------------------------------------- deletion

    /**
     * Physically deletes the selected rows' files and their database entries.
     *
     * Only the rows whose file is provably gone leave `trash_items`. The old code dropped every
     * requested row even when `File.delete()` had failed (a locked file, a permission error), so
     * the photo was still in the hidden bin but had vanished from the list and could never be
     * retried by hand. A failed file now keeps its row so the user can try again.
     */
    suspend fun permanentlyDeleteItems(ids: List<Long>): TrashBatchResult = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext TrashBatchResult(0, 0)

        val rows = trashDao.getByIds(ids)
        val removal = TrashItemRemovalPolicy.plan(
            rows = rows.map { TrashItemRemovalPolicy.Row(id = it.id, trashPath = it.trashPath) },
            exists = { path -> runCatching { File(path).exists() }.getOrDefault(true) },
            delete = { path ->
                runCatching { File(path).delete() }.onFailure { e ->
                    Log.e(logTag, "Failed to delete trashed file $path", e)
                }.getOrDefault(false)
            }
        )
        removal.failedIds.forEach { id ->
            Log.e(logTag, "Failed to delete trashed file of row $id; keeping it in the trash list.")
        }

        // Successes *and* rows whose file had already vanished: a row without a file is stale
        // garbage. A row whose file survived the delete is deliberately NOT dropped.
        if (removal.succeededIds.isNotEmpty()) {
            try {
                trashDao.deleteByIds(removal.succeededIds)
            } catch (e: Exception) {
                Log.e(logTag, "Failed to drop ${removal.succeededIds.size} trashed rows", e)
            }
        }

        Log.d(logTag, "permanentlyDeleteItems: ${removal.succeeded} files deleted, ${removal.failed} failed")
        TrashBatchResult(removal.succeeded, removal.failed)
    }

    /**
     * Deletes everything in the bin.
     *
     * Per-row removal, like [permanentlyDeleteItems]: only rows whose file really went are dropped,
     * so a partial failure leaves the survivors listed instead of clearing the table with
     * `deleteAll()` and hiding files that are still on disk.
     */
    suspend fun emptyTrash(): TrashBatchResult = withContext(Dispatchers.IO) {
        val rows = trashDao.getAll()
        if (rows.isEmpty()) return@withContext TrashBatchResult(0, 0)

        val removal = TrashItemRemovalPolicy.plan(
            rows = rows.map { TrashItemRemovalPolicy.Row(id = it.id, trashPath = it.trashPath) },
            exists = { path -> runCatching { File(path).exists() }.getOrDefault(true) },
            delete = { path ->
                runCatching { File(path).delete() }.onFailure { e ->
                    Log.e(logTag, "Failed to delete trashed file $path", e)
                }.getOrDefault(false)
            }
        )
        removal.failedIds.forEach { id ->
            Log.e(logTag, "emptyTrash: could not delete row $id; keeping it in the trash list.")
        }
        if (removal.succeededIds.isNotEmpty()) {
            try {
                trashDao.deleteByIds(removal.succeededIds)
            } catch (e: Exception) {
                Log.e(logTag, "Failed to drop ${removal.succeededIds.size} trashed rows", e)
            }
        }
        Log.d(logTag, "emptyTrash: ${removal.succeeded} of ${rows.size} files deleted")
        TrashBatchResult(removal.succeeded, removal.failed)
    }

    // ------------------------------------------------------------- housekeeping

    /**
     * Drops expired rows and rows whose file is no longer on disk.
     *
     * Runs when the bin is opened and once at startup, so a photo deleted 30 days ago does not
     * linger forever and a wiped hidden folder does not leave the bin showing ghosts.
     */
    suspend fun purgeExpiredAndOrphans(): Int = withContext(Dispatchers.IO) {
        val all = trashDao.getAll()
        val now = System.currentTimeMillis()
        val expired = if (all.isEmpty()) emptyList() else TrashPathHelper.filterExpired(all, now)
        val orphans = if (all.isEmpty()) {
            emptyList()
        } else {
            TrashPathHelper.filterOrphans(
                items = all,
                fileExists = { path ->
                    try {
                        File(path).isFile
                    } catch (e: Exception) {
                        false
                    }
                }
            )
        }

        val victims = (expired + orphans).distinctBy { it.id }
        if (victims.isNotEmpty()) {
            victims.forEach { row ->
                val file = File(row.trashPath)
                if (file.exists()) file.delete()
            }
            try {
                trashDao.deleteByIds(victims.map { it.id })
            } catch (e: Exception) {
                Log.e(logTag, "Failed to purge ${victims.size} trashed rows", e)
            }
        }

        // Also sweep untracked orphan files inside `.PhotoSweepTrash/` (e.g. from a crash between
        // file move and DB insert) whose mtime is older than the safety grace window.
        val trackedPaths = all.map { it.trashPath }.toHashSet()
        val untrackedCutoff = now - UNTRACKED_ORPHAN_GRACE_MS
        var untrackedPurged = 0
        runCatching {
            val dir = trashDirectory()
            if (dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile &&
                        file.name != TrashPathHelper.NOMEDIA_FILE_NAME &&
                        file.absolutePath !in trackedPaths &&
                        file.lastModified() in 1L..untrackedCutoff
                    ) {
                        if (file.delete()) untrackedPurged++
                    }
                }
            }
        }.onFailure { Log.w(logTag, "Failed to sweep untracked trash files", it) }

        Log.d(
            logTag,
            "purgeExpiredAndOrphans: ${expired.size} expired, ${orphans.size} db orphans, $untrackedPurged untracked files"
        )
        victims.size + untrackedPurged
    }

    private companion object {
        const val UNTRACKED_ORPHAN_GRACE_MS = 60L * 60L * 1000L // 1 hour
    }

    // ------------------------------------------------------- system trash

    /**
     * The original paths of everything currently in the bin.
     *
     * The swiper diffs vanishing queue paths against this set, so photos the app trashed itself are
     * dropped silently instead of being reported as "removed by another app".
     */
    suspend fun getTrashedOriginalPaths(): Set<String> = withContext(Dispatchers.IO) {
        try {
            trashDao.getAllOriginalPaths().toSet()
        } catch (e: Exception) {
            Log.w(logTag, "Could not read the trashed paths.", e)
            emptySet()
        }
    }

    /**
     * Content URIs for the given items, used to build the batch `createTrashRequest` on API 30+.
     *
     * Items that only carry a `file://` URI (unindexed files) are looked up in MediaStore by path;
     * when they are not there either they are skipped, because the system bin only accepts
     * indexed media. The URI shape itself lives in [MediaStoreRowResolver], shared with the atomic
     * move path so the two platform request builders can never disagree.
     */
    suspend fun resolveMediaStoreUris(items: List<MediaItem>): List<Uri> = withContext(Dispatchers.IO) {
        rowResolver.resolveMediaUris(items)
    }

    // ------------------------------------------------------------- internals

    private fun resolveSourceFile(item: MediaItem): File? {
        val path = when {
            item.id.isNotBlank() -> item.id
            item.uri.scheme == "file" -> item.uri.path.orEmpty()
            else -> ""
        }
        return path.takeIf { it.isNotBlank() }?.let { File(it) }
    }

    /**
     * Moves [source] to [destination].
     *
     * `File.renameTo` is instant and atomic on the same volume. Across volumes (SD card, USB OTG)
     * it fails, so the bytes are streamed, the copied length is verified against the source, and
     * only then is the source deleted — a half-copied photo must never look like a success.
     */
    private fun moveFile(source: File, destination: File): Boolean {
        if (source.absolutePath == destination.absolutePath) return true

        if (source.renameTo(destination)) return true

        Log.d(logTag, "renameTo failed for ${source.absolutePath}, falling back to a stream copy")
        destination.parentFile?.mkdirs()

        return try {
            FileInputStream(source).use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output, DEFAULT_BUFFER_SIZE)
                    output.flush()
                }
            }
            val sourceLength = source.length()
            val copiedLength = destination.length()
            if (copiedLength != sourceLength) {
                Log.e(logTag, "Copy size mismatch for ${source.absolutePath}: $sourceLength vs $copiedLength")
                destination.delete()
                return false
            }
            if (!source.delete()) {
                Log.w(logTag, "Copied ${source.absolutePath} but could not delete the original")
            }
            true
        } catch (e: Exception) {
            Log.e(logTag, "Stream copy failed for ${source.absolutePath}", e)
            destination.delete()
            false
        }
    }

    /**
     * Makes MediaStore forget the photos we just moved into the bin.
     *
     * **Only ever re-scans the original paths.** It never deletes by `_ID` and never deletes by
     * `_DATA` either:
     *
     *  - On Android 11+ the `/sdcard` FUSE layer reports our `renameTo` into `.PhotoSweepTrash/`
     *    to MediaProvider, which rewrites `_DATA` of the *existing* row to the new path while
     *    keeping `_ID`. `resolver.delete(uri, "_ID IN (?)", id)` therefore removed the row **and
     *    its file** - the photo we had just hidden - so the recycle bin was always empty after
     *    Android deleted the orphan rows again.
     *  - `_DATA = ?` deletes are just as unsafe: a stale or differently normalised path can match
     *    a live row of a *different* file on ROMs that rewrite paths, and the row we want gone is
     *    the one the scanner drops by itself once the old path stops existing.
     *
     * A scan of a path that no longer exists is what asks MediaProvider to remove the stale row,
     * and it is a no-op when the ROM already handled it.
     */
    private fun refreshMediaStoreForOriginals(paths: List<String>) {
        val targets = AppTrashMoveVerification.mediaStoreCleanupPaths(paths)
        if (targets.isEmpty()) return
        // Request a scan without waiting for the callback: a missing file simply drops the row.
        scanPathsQuietly(targets)
    }

    /**
     * Asks MediaScanner to (re)index [paths].
     *
     * Restored files must come back into the gallery immediately; the bin directory itself must
     * stay invisible, so its scan only refreshes whatever MediaStore already knew.
     */
    private suspend fun scanPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.Main) {
            try {
                MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { path, uri ->
                    Log.d(logTag, "MediaScanner finished for $path -> $uri")
                }
            } catch (e: Exception) {
                Log.e(logTag, "MediaScanner request failed", e)
            }
        }
    }

    /**
     * Fire-and-forget scan, used for the old paths of trashed files.
     *
     * No callback and no suspension: the move must not wait for MediaProvider, and nothing depends
     * on the result (a missing path simply drops the row).
     */
    private fun scanPathsQuietly(paths: List<String>) {
        if (paths.isEmpty()) return
        try {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        } catch (e: Exception) {
            Log.w(logTag, "Quiet MediaScanner request failed for ${paths.size} path(s)", e)
        }
    }
}
