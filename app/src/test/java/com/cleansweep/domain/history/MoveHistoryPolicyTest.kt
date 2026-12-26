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

package com.cleansweep.domain.history

import com.cleansweep.domain.mover.MoveVerificationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MoveHistoryPolicyTest {

    private fun candidate(
        sourcePath: String = "/storage/emulated/0/DCIM/Camera/IMG_1.jpg",
        targetPath: String? = "/storage/emulated/0/Pictures/Travel/IMG_1.jpg",
        fileName: String = "IMG_1.jpg",
        mimeType: String = "image/jpeg",
        isVideo: Boolean = false,
        fileSize: Long = 1024L,
        successful: Boolean = true,
        hasResultingItem: Boolean = true,
        isNoOp: Boolean = false,
        verificationCode: MoveVerificationPolicy.ResultCode? = MoveVerificationPolicy.ResultCode.VERIFIED
    ) = MoveHistoryPolicy.RecordCandidate(
        sourcePath = sourcePath,
        targetPath = targetPath,
        fileName = fileName,
        mimeType = mimeType,
        isVideo = isVideo,
        fileSize = fileSize,
        successful = successful,
        hasResultingItem = hasResultingItem,
        isNoOp = isNoOp,
        verificationCode = verificationCode
    )

    @Test
    fun shouldRecord_acceptsVerifiedRealMove() {
        assertTrue(MoveHistoryPolicy.shouldRecord(candidate()))
    }

    @Test
    fun shouldRecord_rejectsFailedMove() {
        assertFalse(MoveHistoryPolicy.shouldRecord(candidate(successful = false)))
    }

    @Test
    fun shouldRecord_rejectsNoOpMove() {
        assertFalse(MoveHistoryPolicy.shouldRecord(candidate(isNoOp = true)))
    }

    @Test
    fun shouldRecord_rejectsMissingResultingItem() {
        assertFalse(MoveHistoryPolicy.shouldRecord(candidate(hasResultingItem = false, targetPath = null)))
    }

    @Test
    fun shouldRecord_rejectsUnverifiedOrFailedVerificationCodes() {
        assertFalse(MoveHistoryPolicy.shouldRecord(candidate(verificationCode = null)))
        MoveVerificationPolicy.ResultCode.entries
            .filter { it != MoveVerificationPolicy.ResultCode.VERIFIED }
            .forEach { code ->
                assertFalse(
                    "Expected $code to be rejected",
                    MoveHistoryPolicy.shouldRecord(candidate(verificationCode = code))
                )
            }
    }

    @Test
    fun shouldRecord_rejectsSameSourceAndTargetPath() {
        val same = "/storage/emulated/0/DCIM/Camera/IMG_1.jpg"
        assertFalse(MoveHistoryPolicy.shouldRecord(candidate(sourcePath = same, targetPath = same)))
    }

    @Test
    fun filterRecordable_keepsOnlyVerifiedNonNoOps() {
        val kept = candidate(sourcePath = "/a/1.jpg", targetPath = "/b/1.jpg")
        val noOp = candidate(sourcePath = "/a/2.jpg", targetPath = "/b/2.jpg", isNoOp = true)
        val failed = candidate(sourcePath = "/a/3.jpg", targetPath = "/b/3.jpg", successful = false)
        val unverified = candidate(
            sourcePath = "/a/4.jpg",
            targetPath = "/b/4.jpg",
            verificationCode = MoveVerificationPolicy.ResultCode.SOURCE_STILL_EXISTS
        )

        val result = MoveHistoryPolicy.filterRecordable(listOf(kept, noOp, failed, unverified))
        assertEquals(listOf(kept), result)
    }

    @Test
    fun folderHelpers_extractNamesAndParents() {
        val path = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg"
        assertEquals("/storage/emulated/0/DCIM/Camera", MoveHistoryPolicy.parentFolderPath(path))
        assertEquals("Camera", MoveHistoryPolicy.folderNameFromPath(path))
        assertEquals("/storage/emulated/0/DCIM/Camera", MoveHistoryPolicy.resolveOriginalFolderPath(path))
        assertNull(MoveHistoryPolicy.resolveOriginalFolderPath("relative.jpg"))
        assertNull(MoveHistoryPolicy.resolveOriginalFolderPath("/"))
    }

    @Test
    fun matchesQuery_checksFileNameSourceTargetAndTaskCaseInsensitively() {
        assertTrue(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", ""))
        assertTrue(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", "img_12"))
        assertTrue(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", "camera"))
        assertTrue(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", "TRAVEL"))
        assertTrue(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", "summer"))
        assertFalse(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", "Summer Trip", "screenshot"))
        assertFalse(MoveHistoryPolicy.matchesQuery("IMG_123.jpg", "Camera", "Travel", null, "summer"))
    }

    @Test
    fun splitForRevert_classifiesEntriesAccurately() {
        data class Item(val id: Long, val reverted: Boolean, val exists: Boolean)
        val a = Item(1, reverted = false, exists = true)
        val b = Item(2, reverted = true, exists = true)
        val c = Item(3, reverted = false, exists = false)

        val split = MoveHistoryPolicy.splitForRevert(
            items = listOf(a, b, c),
            isReverted = { it.reverted },
            targetExists = { it.exists }
        )

        assertEquals(listOf(a), split.revertible)
        assertEquals(listOf(b), split.alreadyReverted)
        assertEquals(listOf(c), split.missingTarget)
    }

    @Test
    fun groupByDateAndBatch_ordersDescendingAndCountsStatuses() {
        val zone = ZoneId.of("UTC")
        val day1 = LocalDate.of(2026, 12, 25).atStartOfDay(zone).toInstant().toEpochMilli()
        val day2 = LocalDate.of(2026, 12, 26).atStartOfDay(zone).toInstant().toEpochMilli()

        val e1 = MoveHistoryPolicy.EntrySnapshot(
            id = 1, batchId = "b1", sourcePath = "/a/1.jpg", sourceFolderName = "a",
            targetPath = "/b/1.jpg", targetFolderName = "b", fileName = "1.jpg",
            taskName = "Task A", movedAt = day1 + 1000, revertedAt = null, targetExistsOnDisk = true
        )
        val e2 = MoveHistoryPolicy.EntrySnapshot(
            id = 2, batchId = "b1", sourcePath = "/a/2.jpg", sourceFolderName = "a",
            targetPath = "/b/2.jpg", targetFolderName = "b", fileName = "2.jpg",
            taskName = "Task A", movedAt = day1 + 2000, revertedAt = null, targetExistsOnDisk = false
        )
        val e3 = MoveHistoryPolicy.EntrySnapshot(
            id = 3, batchId = "b2", sourcePath = "/a/3.jpg", sourceFolderName = "a",
            targetPath = "/c/3.jpg", targetFolderName = "c", fileName = "3.jpg",
            taskName = "Task B", movedAt = day2 + 5000, revertedAt = day2 + 9000, targetExistsOnDisk = true
        )

        val sections = MoveHistoryPolicy.groupByDateAndBatch(
            items = listOf(e1, e2, e3),
            zoneId = zone,
            batchIdOf = { it.batchId },
            movedAtOf = { it.movedAt },
            taskNameOf = { it.taskName },
            isRevertedOf = { it.isReverted },
            targetExistsOf = { it.targetExistsOnDisk }
        )

        assertEquals(2, sections.size)
        assertEquals(LocalDate.of(2026, 12, 26), sections[0].date)
        assertEquals(LocalDate.of(2026, 12, 25), sections[1].date)

        val b2 = sections[0].batches.single()
        assertTrue(b2.allReverted)
        assertFalse(b2.canRevertBatch)
        assertEquals(1, b2.revertedCount)
        assertEquals("Task B", b2.taskName)

        val b1 = sections[1].batches.single()
        assertFalse(b1.allReverted)
        assertTrue(b1.canRevertBatch)
        assertEquals(2, b1.activeCount)
        assertEquals(1, b1.revertibleCount)
        assertEquals(1, b1.missingCount)
        assertEquals(0, b1.revertedCount)
    }

    @Test
    fun sanitizeRetentionLimit_fallsBackForNonPositive() {
        assertEquals(1200, MoveHistoryPolicy.sanitizeRetentionLimit(1200))
        assertEquals(MoveHistoryPolicy.MAX_RETAINED_ROWS, MoveHistoryPolicy.sanitizeRetentionLimit(0))
        assertEquals(MoveHistoryPolicy.MAX_RETAINED_ROWS, MoveHistoryPolicy.sanitizeRetentionLimit(-10))
    }
}
