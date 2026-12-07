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

package com.cleansweep.domain.trash

import com.cleansweep.data.db.entity.TrashItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the pure rules of the phase 5 recycle bin.
 *
 * The three things that can actually go wrong - a restored photo silently overwriting a newer
 * file with the same name, a photo outliving its 30 days, and a database row whose file was
 * deleted behind the app's back - are all decided by these functions, so they are checked here
 * instead of on an emulator.
 */
class TrashPathHelperTest {

    private val dayMillis = 24L * 60L * 60L * 1000L

    private fun trashItem(
        id: Long = 1L,
        originalPath: String = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
        trashPath: String = "/storage/emulated/0/.PhotoSweepTrash/1_abcd1234_IMG_001.jpg",
        expiresAt: Long = 1_000L
    ) = TrashItemEntity(
        id = id,
        originalPath = originalPath,
        trashPath = trashPath,
        displayName = originalPath.substringAfterLast('/'),
        mimeType = "image/jpeg",
        size = 1024L,
        isVideo = false,
        deletedAt = 0L,
        expiresAt = expiresAt
    )

    // ------------------------------------------------------------ trash names

    @Test
    fun `trash file name keeps timestamp uuid and display name`() {
        val name = TrashPathHelper.trashFileName(
            timestamp = 1_700_000_000_000L,
            uuidPrefix = "abcd1234-ffff-0000",
            displayName = "IMG_001.jpg"
        )
        assertEquals("1700000000000_abcd1234_IMG_001.jpg", name)
    }

    @Test
    fun `trash file name survives a blank display name and a short uuid`() {
        val name = TrashPathHelper.trashFileName(timestamp = 5L, uuidPrefix = "ab", displayName = "  ")
        assertEquals("5_ab_media", name)
    }

    @Test
    fun `trash file path joins the hidden directory`() {
        assertEquals(
            "/storage/emulated/0/.PhotoSweepTrash/5_ab_media",
            TrashPathHelper.trashFilePath("/storage/emulated/0/.PhotoSweepTrash/", "5_ab_media")
        )
    }

    // ---------------------------------------------------------- restore names

    @Test
    fun `restore name is unchanged when nothing is in the way`() {
        assertEquals("IMG_001.jpg", TrashPathHelper.resolveRestoreName("IMG_001.jpg", emptySet()))
    }

    @Test
    fun `restore name gains a one suffix on the first collision`() {
        assertEquals(
            "IMG_001 (1).jpg",
            TrashPathHelper.resolveRestoreName("IMG_001.jpg", setOf("IMG_001.jpg"))
        )
    }

    @Test
    fun `restore name keeps counting while suffixed names are taken`() {
        val taken = setOf("IMG_001.jpg", "IMG_001 (1).jpg", "IMG_001 (2).jpg")
        assertEquals("IMG_001 (3).jpg", TrashPathHelper.resolveRestoreName("IMG_001.jpg", taken))
    }

    @Test
    fun `restore name collision check ignores case`() {
        // The restored file keeps its own spelling; only the collision test is case-blind.
        assertEquals(
            "img_001 (1).JPG",
            TrashPathHelper.resolveRestoreName("img_001.JPG", setOf("IMG_001.jpg"))
        )
    }

    @Test
    fun `restore name of a file without extension keeps its body`() {
        assertEquals(
            "clip (1)",
            TrashPathHelper.resolveRestoreName("clip", setOf("clip"))
        )
    }

    @Test
    fun `split keeps a leading dot as part of the name`() {
        assertEquals(".nomedia" to "", TrashPathHelper.splitNameAndExtension(".nomedia"))
    }

    @Test
    fun `split keeps a trailing dot as part of the name`() {
        assertEquals("weird." to "", TrashPathHelper.splitNameAndExtension("weird."))
    }

    @Test
    fun `split separates the last extension only`() {
        assertEquals("photo.final" to ".jpg", TrashPathHelper.splitNameAndExtension("photo.final.jpg"))
    }

    // ---------------------------------------------------------------- expiry

    @Test
    fun `expiry is thirty days after the deletion`() {
        assertEquals(30L * dayMillis, TrashPathHelper.expiryFor(0L))
        assertEquals(1_000L + 30L * dayMillis, TrashPathHelper.expiryFor(1_000L))
    }

    @Test
    fun `item is expired exactly at its expiry stamp`() {
        assertTrue(TrashPathHelper.isExpired(expiresAt = 100L, now = 100L))
        assertTrue(TrashPathHelper.isExpired(expiresAt = 100L, now = 101L))
        assertFalse(TrashPathHelper.isExpired(expiresAt = 100L, now = 99L))
    }

    @Test
    fun `remaining days rounds partial days up and never goes negative`() {
        val now = 0L
        assertEquals(30, TrashPathHelper.remainingDays(30L * dayMillis, now))
        assertEquals(2, TrashPathHelper.remainingDays(dayMillis + 1L, now))
        assertEquals(1, TrashPathHelper.remainingDays(1L, now))
        assertEquals(0, TrashPathHelper.remainingDays(0L, now))
        assertEquals(0, TrashPathHelper.remainingDays(-5L, now))
    }

    // ------------------------------------------------------------- filtering

    @Test
    fun `filter expired keeps only the items past their window`() {
        val now = 1_000L
        val items = listOf(
            trashItem(id = 1, expiresAt = 500L),
            trashItem(id = 2, expiresAt = 1_000L),
            trashItem(id = 3, expiresAt = 1_500L)
        )
        assertEquals(listOf(1L, 2L), TrashPathHelper.filterExpired(items, now).map { it.id })
    }

    @Test
    fun `filter orphans keeps the rows whose file is gone`() {
        val items = listOf(
            trashItem(id = 1, trashPath = "/trash/present.jpg"),
            trashItem(id = 2, trashPath = "/trash/missing.jpg")
        )
        val orphans = TrashPathHelper.filterOrphans(items) { path -> path == "/trash/present.jpg" }
        assertEquals(listOf(2L), orphans.map { it.id })
    }

    @Test
    fun `filter orphans treats everything as orphan when nothing exists`() {
        val items = listOf(trashItem(id = 1), trashItem(id = 2))
        assertEquals(2, TrashPathHelper.filterOrphans(items) { false }.size)
        assertTrue(TrashPathHelper.filterOrphans(items) { true }.isEmpty())
    }

    // ------------------------------------------------------------ formatting

    @Test
    fun `format size switches units at the right thresholds`() {
        assertEquals("0 B", TrashPathHelper.formatSize(0L))
        assertEquals("512 B", TrashPathHelper.formatSize(512L))
        assertEquals("1 KB", TrashPathHelper.formatSize(1024L))
        assertEquals("1.5 MB", TrashPathHelper.formatSize(1024L * 1024L + 512L * 1024L))
        assertEquals("1.00 GB", TrashPathHelper.formatSize(1024L * 1024L * 1024L))
    }

    @Test
    fun `album name is the parent directory of the original path`() {
        assertEquals("Camera", TrashPathHelper.originalAlbumName("/storage/emulated/0/DCIM/Camera/IMG_001.jpg"))
        assertEquals("", TrashPathHelper.originalAlbumName("IMG_001.jpg"))
    }
}
