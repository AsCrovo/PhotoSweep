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

package com.cleansweep.domain.mover

import com.cleansweep.domain.media.MediaStorePathHelper

/**
 * Pure post-move landing verification rules for both MediaStore atomic moves and file-level moves.
 *
 * Why this exists:
 * On Android 11+ (especially MIUI / HyperOS), `ContentResolver.update(uri, RELATIVE_PATH, ...)` can
 * return `1` without actually moving the file out of its source album, or may move it to a
 * slightly different resolved path/name while returning before the filesystem settles. Similarly, a
 * copy-based file move whose source delete fails leaves the original right where it started.
 *
 * Treating those outcomes as `MOVED` causes the worst kind of bug: PhotoSweep reports success,
 * hides the photo from the queue, and writes a final `MOVE` decision while the original stays in
 * the source album. Every move path must therefore pass the checks below before it may be settled.
 */
object MoveVerificationPolicy {

    /** Exact verdict for one post-move check. */
    enum class ResultCode {
        /** Source is gone (or identical for a no-op), destination exists in the target folder, and size matches. */
        VERIFIED,

        /** The original file still exists at the source path: the move did not remove it from the source album. */
        SOURCE_STILL_EXISTS,

        /** The destination file does not exist where the move claimed it landed. */
        DEST_MISSING,

        /** The destination path exists, but is a directory rather than a regular file. */
        DEST_NOT_A_FILE,

        /** The destination file (or updated MediaStore row) is not inside the requested target folder. */
        WRONG_TARGET_FOLDER,

        /** The updated MediaStore row's `RELATIVE_PATH` does not match the requested target relative path. */
        RELATIVE_PATH_MISMATCH,

        /** The destination file's byte length differs from the original non-empty source file. */
        SIZE_MISMATCH,

        /** A fallback copy succeeded, but deleting the original failed (rolled back, still in source album). */
        SOURCE_DELETE_FAILED,

        /** MediaProvider threw or returned 0 rows when asked to update the row. */
        PROVIDER_REJECTED
    }

    /** Verified outcome for a single move check. */
    data class Verdict(
        val code: ResultCode,
        val resolvedDestinationPath: String? = null,
        val detail: String? = null
    ) {
        val isVerified: Boolean get() = code == ResultCode.VERIFIED
    }

    /** Facts observed after an atomic MediaStore `update(RELATIVE_PATH, ...)` returned `> 0`. */
    data class AtomicMoveSnapshot(
        val sourcePath: String,
        val expectedPath: String,
        val targetFolderPath: String,
        val expectedRelativePath: String,
        val storageRoots: List<String>,
        val expectedFileSize: Long,
        val sourceExists: Boolean,
        val destinationPath: String,
        val destinationExists: Boolean,
        val destinationIsDirectory: Boolean,
        val destinationFileSize: Long,
        val updatedRowDataPath: String? = null,
        val updatedRowRelativePath: String? = null
    )

    /** Facts observed after a file-level move (`DIRECT_FILE` or planner-degraded item). */
    data class FileMoveSnapshot(
        val sourcePath: String,
        val destinationPath: String,
        val targetFolderPath: String,
        val storageRoots: List<String>,
        val expectedFileSize: Long,
        val sourceExists: Boolean,
        val destinationExists: Boolean,
        val destinationIsDirectory: Boolean,
        val destinationFileSize: Long
    )

    /**
     * Picks the best destination path to verify after an atomic MediaStore update.
     *
     * Prefers the updated row's `_DATA` when it is non-blank and lives in [targetFolderPath]
     * (handling `/sdcard` vs `/storage/emulated/0` aliases and vendor auto-renames on conflict).
     * Otherwise falls back to [expectedPath].
     */
    fun resolveAtomicDestinationPath(
        expectedPath: String,
        targetFolderPath: String,
        updatedRowDataPath: String?,
        storageRoots: List<String>
    ): String {
        val rowPath = updatedRowDataPath?.trim().orEmpty()
        if (rowPath.isNotEmpty() && isFileInFolder(rowPath, targetFolderPath, storageRoots)) {
            return rowPath
        }
        return expectedPath.trim()
    }

    /** True when [filePath] sits directly inside [folderPath], respecting storage-root aliases. */
    fun isFileInFolder(
        filePath: String,
        folderPath: String,
        storageRoots: List<String>
    ): Boolean {
        val trimmedFile = filePath.trim()
        if (trimmedFile.isEmpty() || !trimmedFile.startsWith('/')) return false
        val parent = trimmedFile.substringBeforeLast('/', "")
        if (parent.isEmpty()) return false
        return MediaStorePathHelper.areSameFolder(parent, folderPath, storageRoots)
    }

    /** True when both absolute paths refer to the same file, respecting storage-root aliases. */
    fun areSameFile(
        pathA: String,
        pathB: String,
        storageRoots: List<String>
    ): Boolean {
        val a = pathA.trim()
        val b = pathB.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val rootA = MediaStorePathHelper.rootFor(a, storageRoots)
        val rootB = MediaStorePathHelper.rootFor(b, storageRoots)
        if (rootA != null && rootB != null) {
            return a.removePrefix(rootA) == b.removePrefix(rootB)
        }
        return false
    }

    /**
     * Verifies that a MediaStore atomic move truly landed on disk and in MediaStore.
     *
     * Every single check is required:
     *  1. If MediaStore reported an updated `_DATA`, it must be inside [targetFolderPath].
     *  2. If MediaStore reported an updated `RELATIVE_PATH`, it must match [expectedRelativePath].
     *  3. The original file at `sourcePath` must no longer exist (unless same canonical path).
     *  4. The destination file must exist, be a regular file, sit inside `targetFolderPath`, and
     *     match `expectedFileSize` when the source was non-empty.
     */
    fun verifyAtomicMove(snapshot: AtomicMoveSnapshot): Verdict {
        val roots = snapshot.storageRoots
        val sameFile = areSameFile(snapshot.sourcePath, snapshot.destinationPath, roots)

        // 1. Check MediaStore row `_DATA` if the provider returned it.
        val rowData = snapshot.updatedRowDataPath?.trim().orEmpty()
        if (rowData.isNotEmpty() && !isFileInFolder(rowData, snapshot.targetFolderPath, roots)) {
            return Verdict(
                code = ResultCode.WRONG_TARGET_FOLDER,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "row _DATA=$rowData not in ${snapshot.targetFolderPath}"
            )
        }

        // 2. Check MediaStore row `RELATIVE_PATH` if the provider returned it.
        val rowRel = snapshot.updatedRowRelativePath?.trim().orEmpty()
        if (rowRel.isNotEmpty()) {
            val normalizedActual = MediaStorePathHelper.normalizeRelativePath(rowRel)
            val normalizedExpected = MediaStorePathHelper.normalizeRelativePath(snapshot.expectedRelativePath)
            if (normalizedActual == null || normalizedExpected == null ||
                !normalizedActual.equals(normalizedExpected, ignoreCase = true)
            ) {
                return Verdict(
                    code = ResultCode.RELATIVE_PATH_MISMATCH,
                    resolvedDestinationPath = snapshot.destinationPath,
                    detail = "row RELATIVE_PATH=$rowRel != ${snapshot.expectedRelativePath}"
                )
            }
        }

        // 3. The source file MUST be gone from the original album.
        if (!sameFile && snapshot.sourceExists) {
            return Verdict(
                code = ResultCode.SOURCE_STILL_EXISTS,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "source still exists at ${snapshot.sourcePath}"
            )
        }

        // 4. The destination path MUST be inside the target folder.
        if (!isFileInFolder(snapshot.destinationPath, snapshot.targetFolderPath, roots)) {
            return Verdict(
                code = ResultCode.WRONG_TARGET_FOLDER,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest ${snapshot.destinationPath} not in ${snapshot.targetFolderPath}"
            )
        }

        // 5. The destination bytes MUST exist and match size.
        if (!snapshot.destinationExists) {
            return Verdict(
                code = ResultCode.DEST_MISSING,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest missing at ${snapshot.destinationPath}"
            )
        }
        if (snapshot.destinationIsDirectory) {
            return Verdict(
                code = ResultCode.DEST_NOT_A_FILE,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest is a directory at ${snapshot.destinationPath}"
            )
        }
        if (snapshot.expectedFileSize > 0L && snapshot.destinationFileSize != snapshot.expectedFileSize) {
            return Verdict(
                code = ResultCode.SIZE_MISMATCH,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "expected=${snapshot.expectedFileSize}, actual=${snapshot.destinationFileSize}"
            )
        }

        return Verdict(
            code = ResultCode.VERIFIED,
            resolvedDestinationPath = snapshot.destinationPath
        )
    }

    /**
     * Verifies that a file-level move truly moved the file out of the source album and into the
     * target folder with intact bytes.
     */
    fun verifyFileMove(snapshot: FileMoveSnapshot): Verdict {
        val roots = snapshot.storageRoots
        val sameFile = areSameFile(snapshot.sourcePath, snapshot.destinationPath, roots)

        if (!sameFile && snapshot.sourceExists) {
            return Verdict(
                code = ResultCode.SOURCE_STILL_EXISTS,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "source still exists at ${snapshot.sourcePath}"
            )
        }
        if (!isFileInFolder(snapshot.destinationPath, snapshot.targetFolderPath, roots)) {
            return Verdict(
                code = ResultCode.WRONG_TARGET_FOLDER,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest ${snapshot.destinationPath} not in ${snapshot.targetFolderPath}"
            )
        }
        if (!snapshot.destinationExists) {
            return Verdict(
                code = ResultCode.DEST_MISSING,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest missing at ${snapshot.destinationPath}"
            )
        }
        if (snapshot.destinationIsDirectory) {
            return Verdict(
                code = ResultCode.DEST_NOT_A_FILE,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "dest is a directory at ${snapshot.destinationPath}"
            )
        }
        if (snapshot.expectedFileSize > 0L && snapshot.destinationFileSize != snapshot.expectedFileSize) {
            return Verdict(
                code = ResultCode.SIZE_MISMATCH,
                resolvedDestinationPath = snapshot.destinationPath,
                detail = "expected=${snapshot.expectedFileSize}, actual=${snapshot.destinationFileSize}"
            )
        }

        return Verdict(
            code = ResultCode.VERIFIED,
            resolvedDestinationPath = snapshot.destinationPath
        )
    }

    /**
     * True when a stale-row repair (`tryUpdateStaleRow`) confirmed that the MediaStore row now
     * points at [newPath]'s folder with the expected file name.
     */
    fun isRowPointingToDestination(
        rowDataPath: String?,
        rowRelativePath: String?,
        newPath: String,
        targetFolderPath: String,
        expectedRelativePath: String?,
        storageRoots: List<String>
    ): Boolean {
        val dataOk = !rowDataPath.isNullOrBlank() &&
            areSameFile(rowDataPath, newPath, storageRoots)
        if (dataOk) return true
        val relOk = !rowRelativePath.isNullOrBlank() && !expectedRelativePath.isNullOrBlank() &&
            MediaStorePathHelper.normalizeRelativePath(rowRelativePath)
                ?.equals(MediaStorePathHelper.normalizeRelativePath(expectedRelativePath), ignoreCase = true) == true
        return relOk && isFileInFolder(newPath, targetFolderPath, storageRoots)
    }

    /**
     * Picks the single most representative failure code from a batch of failed move outcomes
     * (most frequent first), for concise user-facing feedback.
     */
    fun dominantFailureCode(codes: List<ResultCode>): ResultCode? {
        if (codes.isEmpty()) return null
        return codes
            .filter { it != ResultCode.VERIFIED }
            .groupingBy { it }
            .eachCount()
            .entries
            .maxByOrNull { it.value }
            ?.key
    }

    /** Whether a [ResultCode] indicates the provider refused or returned 0 rows. */
    fun isProviderFailure(reason: String?): Boolean {
        val text = reason?.lowercase().orEmpty()
        return text.contains("0 rows") ||
            text.contains("securityexception") ||
            text.contains("illegalargumentexception") ||
            text.contains("unsupportedoperationexception") ||
            text.contains("provider rejected")
    }
}
