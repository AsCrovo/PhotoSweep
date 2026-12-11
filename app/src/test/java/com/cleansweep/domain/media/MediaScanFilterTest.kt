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

package com.cleansweep.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers which files may enter the album queue.
 *
 * The bug these tests pin down: Android 11's system recycle bin renames a trashed photo **in place**
 * instead of moving it into a hidden directory, so `IMG_0001.jpg` becomes
 * `.trashed-1730000000-IMG_0001.jpg` in the same album. The scan used to test only the extension, so
 * the photo the user had just deleted came straight back into the queue as a brand-new item.
 */
class MediaScanFilterTest {

    private val images = setOf("jpg", "jpeg", "png", "webp", "heic")
    private val videos = setOf("mp4", "mkv", "mov", "webm")

    private fun isMedia(name: String): Boolean {
        val ext = name.substringAfterLast('.', "")
        return MediaScanFilter.isMediaFileName(name, ext, images, videos)
    }

    // ---------------------------------------------------------------- the bug

    @Test
    fun `a system trashed photo is never media`() {
        // Exactly the name MediaProvider writes: prefix, timestamp, then the original name.
        assertFalse(isMedia(".trashed-1730000000-IMG_0001.jpg"))
        assertFalse(isMedia(".trashed-1730000000-CLIP.mp4"))
    }

    @Test
    fun `a system trashed photo is recognised by the prefix helper`() {
        assertTrue(MediaScanFilter.isSystemTrashedName(".trashed-1730000000-IMG_0001.jpg"))
        assertFalse(MediaScanFilter.isSystemTrashedName("IMG_0001.jpg"))
    }

    @Test
    fun `the trash prefix check is case insensitive`() {
        // A vendor fork that writes `.Trashed-` must not be able to resurrect the photo either.
        assertTrue(MediaScanFilter.isSystemTrashedName(".Trashed-1730000000-IMG_0001.jpg"))
        assertTrue(MediaScanFilter.isSystemTrashedName(".TRASHED-1730000000-IMG_0001.jpg"))
    }

    @Test
    fun `the original name can be recovered from a trashed name`() {
        assertEquals(
            "IMG_0001.jpg",
            MediaScanFilter.originalNameFromSystemTrash(".trashed-1730000000-IMG_0001.jpg")
        )
        // A name containing dashes keeps them: only the first field is the timestamp.
        assertEquals(
            "my-holiday-photo.jpg",
            MediaScanFilter.originalNameFromSystemTrash(".trashed-1730000000-my-holiday-photo.jpg")
        )
    }

    @Test
    fun `a non trashed name has no recoverable original`() {
        assertNull(MediaScanFilter.originalNameFromSystemTrash("IMG_0001.jpg"))
        assertNull(MediaScanFilter.originalNameFromSystemTrash(".nomedia"))
    }

    @Test
    fun `a malformed trashed name yields no original`() {
        // `.trashed-` with nothing after it, and `.trashed-1234` with no original name.
        assertNull(MediaScanFilter.originalNameFromSystemTrash(".trashed-"))
        assertNull(MediaScanFilter.originalNameFromSystemTrash(".trashed-1730000000"))
        assertNull(MediaScanFilter.originalNameFromSystemTrash(".trashed-1730000000-"))
    }

    // -------------------------------------------------------- provider artefacts

    @Test
    fun `a pending row is never media`() {
        assertFalse(isMedia(".pending-1234-IMG_0001.jpg"))
        assertFalse(isMedia(".is_pending_CLIP.mp4"))
    }

    @Test
    fun `a nomedia marker is never media`() {
        assertFalse(isMedia(".nomedia"))
        assertFalse(isMedia(".thumbnails.jpg"))
    }

    @Test
    fun `an AppleDouble sidecar is never media`() {
        // `._IMG_0001.jpg` is a metadata blob with an image extension on it.
        assertFalse(isMedia("._IMG_0001.jpg"))
        assertFalse(isMedia("._CLIP.mp4"))
    }

    @Test
    fun `a vendor scratch file is never media`() {
        // Some Chinese ROMs leave `-<name>` scratch files next to a deleted photo.
        assertFalse(isMedia("-app_img.jpg"))
        assertFalse(isMedia("-thumb.png"))
    }

    @Test
    fun `an editor backup is never media`() {
        assertFalse(isMedia("IMG_0001.jpg~"))
    }

    // -------------------------------------------------------------- real photos

    @Test
    fun `ordinary photos and videos are media`() {
        assertTrue(isMedia("IMG_0001.jpg"))
        assertTrue(isMedia("screenshot.png"))
        assertTrue(isMedia("holiday.HEIC"))
        assertTrue(isMedia("clip.mp4"))
        assertTrue(isMedia("movie.MKV"))
    }

    @Test
    fun `a name merely containing the word trashed is still media`() {
        // Only the *prefix* is the provider's marker; a user album called "trashed" is not.
        assertTrue(isMedia("trashed-photo.jpg"))
        assertTrue(isMedia("my.trashed.file.jpg"))
    }

    @Test
    fun `a name with a dot in the middle is still media`() {
        assertTrue(isMedia("2024.08.15-IMG_0001.jpg"))
    }

    // ------------------------------------------------------------------ edges

    @Test
    fun `an unsupported or missing extension is not media`() {
        assertFalse(isMedia("notes.txt"))
        assertFalse(isMedia("archive.zip"))
        assertFalse(isMedia("noextension"))
        assertFalse(isMedia("trailingdot."))
    }

    @Test
    fun `a blank name is ignored`() {
        assertTrue(MediaScanFilter.isIgnoredFileName(""))
        assertTrue(MediaScanFilter.isIgnoredFileName("   "))
        assertFalse(isMedia("   "))
    }

    @Test
    fun `the extension check is case insensitive`() {
        assertTrue(isMedia("IMG_0001.JPG"))
        assertTrue(isMedia("IMG_0001.JpEg"))
        assertTrue(isMedia("clip.Mp4"))
    }

    @Test
    fun `a leading space does not hide the trash marker`() {
        // `File.name` never carries a leading space in practice, but the check trims defensively so a
        // stray one cannot smuggle the photo back in.
        assertTrue(MediaScanFilter.isSystemTrashedName("  .trashed-1730000000-IMG_0001.jpg  "))
    }

    @Test
    fun `every hidden dot file is ignored`() {
        listOf(".nomedia", ".trashed-1-x.jpg", ".pending-1-x.jpg", ".thumbdata", ".DS_Store").forEach {
            assertTrue("expected $it to be ignored", MediaScanFilter.isIgnoredFileName(it))
        }
    }
}
