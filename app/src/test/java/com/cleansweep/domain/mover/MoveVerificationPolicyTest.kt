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

import com.cleansweep.domain.mover.MoveVerificationPolicy.AtomicMoveSnapshot
import com.cleansweep.domain.mover.MoveVerificationPolicy.FileMoveSnapshot
import com.cleansweep.domain.mover.MoveVerificationPolicy.ResultCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the anti-fake-move landing verification guardrails for both atomic MediaStore moves and
 * file-level moves.
 */
class MoveVerificationPolicyTest {

    private val roots = listOf("/storage/emulated/0", "/sdcard")
    private val source = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg"
    private val targetFolder = "/storage/emulated/0/Pictures/Anime"
    private val expectedDest = "/storage/emulated/0/Pictures/Anime/IMG_001.jpg"
    private val expectedRel = "Pictures/Anime/"

    private fun atomicSnapshot(
        sourcePath: String = source,
        expectedPath: String = expectedDest,
        targetFolderPath: String = targetFolder,
        expectedRelativePath: String = expectedRel,
        expectedFileSize: Long = 2048L,
        sourceExists: Boolean = false,
        destinationPath: String = expectedDest,
        destinationExists: Boolean = true,
        destinationIsDirectory: Boolean = false,
        destinationFileSize: Long = 2048L,
        updatedRowDataPath: String? = expectedDest,
        updatedRowRelativePath: String? = expectedRel
    ) = AtomicMoveSnapshot(
        sourcePath = sourcePath,
        expectedPath = expectedPath,
        targetFolderPath = targetFolderPath,
        expectedRelativePath = expectedRelativePath,
        storageRoots = roots,
        expectedFileSize = expectedFileSize,
        sourceExists = sourceExists,
        destinationPath = destinationPath,
        destinationExists = destinationExists,
        destinationIsDirectory = destinationIsDirectory,
        destinationFileSize = destinationFileSize,
        updatedRowDataPath = updatedRowDataPath,
        updatedRowRelativePath = updatedRowRelativePath
    )

    private fun fileSnapshot(
        sourceExists: Boolean = false,
        destinationPath: String = expectedDest,
        destinationExists: Boolean = true,
        destinationIsDirectory: Boolean = false,
        destinationFileSize: Long = 2048L,
        expectedFileSize: Long = 2048L
    ) = FileMoveSnapshot(
        sourcePath = source,
        destinationPath = destinationPath,
        targetFolderPath = targetFolder,
        storageRoots = roots,
        expectedFileSize = expectedFileSize,
        sourceExists = sourceExists,
        destinationExists = destinationExists,
        destinationIsDirectory = destinationIsDirectory,
        destinationFileSize = destinationFileSize
    )

    // --------------------------------------------------------- atomic moves

    @Test
    fun `verified atomic move passes when source is gone and destination matches`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(atomicSnapshot())
        assertTrue(verdict.isVerified)
        assertEquals(ResultCode.VERIFIED, verdict.code)
        assertEquals(expectedDest, verdict.resolvedDestinationPath)
    }

    @Test
    fun `atomic move fails if update returned positive but source still exists in original album`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(sourceExists = true, destinationExists = true)
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.SOURCE_STILL_EXISTS, verdict.code)
    }

    @Test
    fun `atomic move fails if destination file does not exist`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(sourceExists = false, destinationExists = false)
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.DEST_MISSING, verdict.code)
    }

    @Test
    fun `atomic move fails if destination is a directory`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(destinationExists = true, destinationIsDirectory = true)
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.DEST_NOT_A_FILE, verdict.code)
    }

    @Test
    fun `atomic move fails if MediaStore row DATA stayed in original album`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(
                sourceExists = true,
                updatedRowDataPath = source,
                updatedRowRelativePath = "DCIM/Camera/"
            )
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.WRONG_TARGET_FOLDER, verdict.code)
    }

    @Test
    fun `atomic move fails if MediaStore row RELATIVE_PATH does not match target`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(updatedRowRelativePath = "DCIM/Camera/")
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.RELATIVE_PATH_MISMATCH, verdict.code)
    }

    @Test
    fun `atomic move fails if destination size does not match source`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(expectedFileSize = 2048L, destinationFileSize = 512L)
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.SIZE_MISMATCH, verdict.code)
    }

    @Test
    fun `atomic move accepts zero byte source when destination exists as regular file`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(expectedFileSize = 0L, destinationFileSize = 0L)
        )
        assertTrue(verdict.isVerified)
    }

    @Test
    fun `atomic move accepts sdcard alias mismatch between row DATA and target folder`() {
        val verdict = MoveVerificationPolicy.verifyAtomicMove(
            atomicSnapshot(
                targetFolderPath = "/sdcard/Pictures/Anime",
                destinationPath = "/storage/emulated/0/Pictures/Anime/IMG_001.jpg",
                updatedRowDataPath = "/storage/emulated/0/Pictures/Anime/IMG_001.jpg",
                updatedRowRelativePath = "pictures/anime"
            )
        )
        assertTrue(verdict.isVerified)
    }

    @Test
    fun `resolveAtomicDestinationPath prefers provider renamed path inside target folder`() {
        val renamedPath = "/storage/emulated/0/Pictures/Anime/IMG_001 (1).jpg"
        val resolved = MoveVerificationPolicy.resolveAtomicDestinationPath(
            expectedPath = expectedDest,
            targetFolderPath = "/sdcard/Pictures/Anime",
            updatedRowDataPath = renamedPath,
            storageRoots = roots
        )
        assertEquals(renamedPath, resolved)
    }

    @Test
    fun `resolveAtomicDestinationPath ignores provider DATA that stayed in source folder`() {
        val resolved = MoveVerificationPolicy.resolveAtomicDestinationPath(
            expectedPath = expectedDest,
            targetFolderPath = targetFolder,
            updatedRowDataPath = source,
            storageRoots = roots
        )
        assertEquals(expectedDest, resolved)
    }

    // --------------------------------------------------------- file moves

    @Test
    fun `verified file move passes when source is gone and destination is intact`() {
        val verdict = MoveVerificationPolicy.verifyFileMove(fileSnapshot())
        assertTrue(verdict.isVerified)
    }

    @Test
    fun `file move fails when source still exists`() {
        val verdict = MoveVerificationPolicy.verifyFileMove(fileSnapshot(sourceExists = true))
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.SOURCE_STILL_EXISTS, verdict.code)
    }

    @Test
    fun `file move fails when destination is in wrong folder`() {
        val verdict = MoveVerificationPolicy.verifyFileMove(
            fileSnapshot(destinationPath = "/storage/emulated/0/DCIM/Other/IMG_001.jpg")
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.WRONG_TARGET_FOLDER, verdict.code)
    }

    @Test
    fun `file move fails when destination is missing`() {
        val verdict = MoveVerificationPolicy.verifyFileMove(fileSnapshot(destinationExists = false))
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.DEST_MISSING, verdict.code)
    }

    @Test
    fun `file move fails when destination size mismatches`() {
        val verdict = MoveVerificationPolicy.verifyFileMove(
            fileSnapshot(expectedFileSize = 4096L, destinationFileSize = 100L)
        )
        assertFalse(verdict.isVerified)
        assertEquals(ResultCode.SIZE_MISMATCH, verdict.code)
    }

    // --------------------------------------------------------- helpers

    @Test
    fun `isRowPointingToDestination matches across storage root aliases`() {
        assertTrue(
            MoveVerificationPolicy.isRowPointingToDestination(
                rowDataPath = "/storage/emulated/0/Pictures/Anime/IMG_001.jpg",
                rowRelativePath = "Pictures/Anime/",
                newPath = "/sdcard/Pictures/Anime/IMG_001.jpg",
                targetFolderPath = "/sdcard/Pictures/Anime",
                expectedRelativePath = "Pictures/Anime/",
                storageRoots = roots
            )
        )
        assertFalse(
            MoveVerificationPolicy.isRowPointingToDestination(
                rowDataPath = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
                rowRelativePath = "DCIM/Camera/",
                newPath = "/storage/emulated/0/Pictures/Anime/IMG_001.jpg",
                targetFolderPath = "/storage/emulated/0/Pictures/Anime",
                expectedRelativePath = "Pictures/Anime/",
                storageRoots = roots
            )
        )
    }

    @Test
    fun `dominantFailureCode selects the most common non-verified code`() {
        assertEquals(
            ResultCode.SOURCE_STILL_EXISTS,
            MoveVerificationPolicy.dominantFailureCode(
                listOf(
                    ResultCode.VERIFIED,
                    ResultCode.DEST_MISSING,
                    ResultCode.SOURCE_STILL_EXISTS,
                    ResultCode.SOURCE_STILL_EXISTS
                )
            )
        )
        assertNull(MoveVerificationPolicy.dominantFailureCode(emptyList()))
        assertNull(MoveVerificationPolicy.dominantFailureCode(listOf(ResultCode.VERIFIED)))
    }
}
