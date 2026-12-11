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

    // ------------------------------------------- legitimate names that must NOT be hidden
    //
    // Regression guard: an earlier version of the filter rejected every name starting with `-` or
    // `~`, on the theory that they were vendor scratch files. In a Chinese Android environment those
    // are ordinary photo names - QQ, WeChat and the image-board downloaders produce negative-hash
    // names by the dozen - so that guess silently removed real pictures from the album.

    @Test
    fun `a leading dash is a legitimate photo name`() {
        // The exact shapes the downloaders produce.
        assertTrue(isMedia("-123456789.jpg"))
        assertTrue(isMedia("-7b3a2e1f.png"))
        assertTrue(isMedia("-app_img.jpg"))
        assertTrue(isMedia("-thumb.png"))
        assertTrue(isMedia("-CLIP.mp4"))
    }

    @Test
    fun `a leading tilde is a legitimate photo name`() {
        assertTrue(isMedia("~01.png"))
        assertTrue(isMedia("~02.jpg"))
        assertTrue(isMedia("~IMG_0001.webp"))
    }

    @Test
    fun `a leading dash or tilde is not an ignored file name`() {
        listOf("-123456789.jpg", "-7b3a2e1f.png", "~01.png", "-app_img.jpg", "~02.jpg").forEach {
            assertFalse("expected $it to be kept", MediaScanFilter.isIgnoredFileName(it))
        }
    }

    @Test
    fun `a long negative hash name of every supported image type is kept`() {
        // The downloaders do not restrict themselves to jpg/png, so the regression must cover the
        // full extension set the scanner accepts.
        listOf("jpg", "jpeg", "png", "webp", "heic").forEach { ext ->
            assertTrue("-$ext", isMedia("-123456789.$ext"))
        }
    }

    @Test
    fun `a trailing tilde is still rejected because the extension is not media`() {
        // This is the one scratch shape that really is not a photo, and it is caught by the
        // extension check - not by a leading-character guess.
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
