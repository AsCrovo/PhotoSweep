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
 * Covers the `RELATIVE_PATH` arithmetic that decides whether a move can keep its MediaStore row.
 *
 * A wrong answer here is not cosmetic: an unnormalised path makes `ContentResolver.update` throw, and
 * a path MediaProvider does not accept turns a move into a failed batch. Each case below is a shape a
 * real picker or a real ROM produces.
 */
class MediaStorePathHelperTest {

    private val roots = listOf("/storage/emulated/0", "/sdcard")

    // ------------------------------------------------------------- normalising

    @Test
    fun `relative path always ends with exactly one slash`() {
        assertEquals("Pictures/Anime/", MediaStorePathHelper.normalizeRelativePath("Pictures/Anime"))
        assertEquals("Pictures/Anime/", MediaStorePathHelper.normalizeRelativePath("Pictures/Anime/"))
        assertEquals("Pictures/Anime/", MediaStorePathHelper.normalizeRelativePath("/Pictures/Anime//"))
    }

    @Test
    fun `relative path drops dot segments and rejects upward escapes`() {
        assertEquals("Pictures/Anime/", MediaStorePathHelper.normalizeRelativePath("./Pictures/./Anime"))
        assertNull(MediaStorePathHelper.normalizeRelativePath("../DCIM"))
        assertNull(MediaStorePathHelper.normalizeRelativePath("Pictures/../../DCIM"))
    }

    @Test
    fun `relative path rejects blank input, the root itself and control characters`() {
        assertNull(MediaStorePathHelper.normalizeRelativePath(null))
        assertNull(MediaStorePathHelper.normalizeRelativePath(""))
        assertNull(MediaStorePathHelper.normalizeRelativePath("   "))
        assertNull(MediaStorePathHelper.normalizeRelativePath("/"))
        assertNull(MediaStorePathHelper.normalizeRelativePath("Pictures/Bad\u0000Name"))
    }

    @Test
    fun `relative path keeps inner spaces and unicode`() {
        assertEquals("Pictures/我的相册/", MediaStorePathHelper.normalizeRelativePath("/Pictures/我的相册"))
        assertEquals("DCIM/My Photos/", MediaStorePathHelper.normalizeRelativePath("DCIM/My Photos"))
    }

    // ---------------------------------------------------------- absolute paths

    @Test
    fun `absolute target under the canonical root becomes a relative path`() {
        assertEquals(
            "Pictures/Anime/",
            MediaStorePathHelper.toRelativePath("/storage/emulated/0/Pictures/Anime", roots)
        )
    }

    @Test
    fun `the sdcard alias is stripped just like the canonical root`() {
        assertEquals(
            "DCIM/Screenshots/",
            MediaStorePathHelper.toRelativePath("/sdcard/DCIM/Screenshots", roots)
        )
    }

    @Test
    fun `the longest matching root wins so the alias cannot shadow the real path`() {
        // `/sdcard` is a prefix of nothing here, but a device could expose a longer real root; the
        // helper must pick it rather than leaving `/storage/emulated/0` inside the relative path.
        assertEquals(
            "Pictures/",
            MediaStorePathHelper.toRelativePath(
                "/storage/emulated/0/Pictures",
                listOf("/sdcard", "/storage/emulated/0", "/storage/emulated")
            )
        )
    }

    @Test
    fun `a target on another volume has no relative path`() {
        assertNull(MediaStorePathHelper.toRelativePath("/storage/ABCD-1234/Pictures/Anime", roots))
        assertNull(MediaStorePathHelper.toRelativePath("/mnt/media_rw/ABCD-1234/DCIM", roots))
    }

    @Test
    fun `the storage root itself is not a valid target`() {
        assertNull(MediaStorePathHelper.toRelativePath("/storage/emulated/0", roots))
    }

    @Test
    fun `a relative input is not an absolute path`() {
        assertNull(MediaStorePathHelper.toRelativePath("Pictures/Anime", roots))
        assertNull(MediaStorePathHelper.toRelativePath("", roots))
    }

    // -------------------------------------------------------- allowed targets

    @Test
    fun `photos are only allowed under DCIM and Pictures`() {
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("DCIM/Camera/", isVideo = false))
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("Pictures/Anime/", isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("Movies/Clips/", isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("Download/", isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("Anime/", isVideo = false))
    }

    @Test
    fun `videos are also allowed under Movies`() {
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("Movies/Clips/", isVideo = true))
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("DCIM/Camera/", isVideo = true))
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("Pictures/Screens/", isVideo = true))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("Download/", isVideo = true))
    }

    @Test
    fun `top level directory matching is case insensitive`() {
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("pictures/Anime/", isVideo = false))
        assertTrue(MediaStorePathHelper.isAllowedRelativePath("dcim/Camera/", isVideo = false))
    }

    @Test
    fun `the in-app trash folder is never a valid atomic target`() {
        assertFalse(MediaStorePathHelper.isAllowedRelativePath(".PhotoSweepTrash/", isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath(".PhotoSweepTrash/", isVideo = true))
    }

    @Test
    fun `a blank or rootless relative path is rejected`() {
        assertFalse(MediaStorePathHelper.isAllowedRelativePath(null, isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("", isVideo = false))
        assertFalse(MediaStorePathHelper.isAllowedRelativePath("/", isVideo = false))
    }

    @Test
    fun `top level directory reads the first segment`() {
        assertEquals("pictures", MediaStorePathHelper.topLevelDirectory("Pictures/Anime/"))
        assertEquals("dcim", MediaStorePathHelper.topLevelDirectory("DCIM/"))
        assertNull(MediaStorePathHelper.topLevelDirectory(""))
        assertNull(MediaStorePathHelper.topLevelDirectory(null))
    }

    // -------------------------------------------------------------- volumes

    @Test
    fun `same volume compares the roots, not the folders`() {
        assertTrue(
            MediaStorePathHelper.isSameVolume(
                "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
                "/storage/emulated/0/Pictures/Anime",
                roots
            )
        )
    }

    @Test
    fun `a move from internal storage to the sd card is cross volume`() {
        assertFalse(
            MediaStorePathHelper.isSameVolume(
                "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
                "/storage/ABCD-1234/Pictures/Anime",
                roots
            )
        )
    }

    @Test
    fun `an unknown root is not the same volume as anything`() {
        assertFalse(
            MediaStorePathHelper.isSameVolume("/mnt/odd/a.jpg", "/mnt/odd/b", roots)
        )
        assertNull(MediaStorePathHelper.rootFor("/mnt/odd/a.jpg", roots))
    }

    @Test
    fun `rootFor resolves the longest matching root`() {
        assertEquals(
            "/storage/emulated/0",
            MediaStorePathHelper.rootFor("/storage/emulated/0/DCIM/a.jpg", roots)
        )
        assertEquals("/sdcard", MediaStorePathHelper.rootFor("/sdcard/DCIM/a.jpg", roots))
    }

    // ---------------------------------------------------------- display name

    @Test
    fun `display name must be a single usable segment`() {
        assertEquals("IMG_001.jpg", MediaStorePathHelper.sanitizeDisplayName("IMG_001.jpg"))
        assertEquals("我的照片.jpg", MediaStorePathHelper.sanitizeDisplayName("  我的照片.jpg  "))
        assertNull(MediaStorePathHelper.sanitizeDisplayName(null))
        assertNull(MediaStorePathHelper.sanitizeDisplayName(""))
        assertNull(MediaStorePathHelper.sanitizeDisplayName("."))
        assertNull(MediaStorePathHelper.sanitizeDisplayName(".."))
    }

    @Test
    fun `a display name with a separator is rejected instead of silently creating a folder`() {
        assertNull(MediaStorePathHelper.sanitizeDisplayName("Anime/IMG_001.jpg"))
        assertNull(MediaStorePathHelper.sanitizeDisplayName("Anime\\IMG_001.jpg"))
        assertNull(MediaStorePathHelper.sanitizeDisplayName("IMG_001\n.jpg"))
    }

    // --------------------------------------------------- alias canonicalization

    @Test
    fun `canonicalizePath rewrites legacy sdcard alias to primary root`() {
        assertEquals(
            "/storage/emulated/0/DCIM/Camera",
            MediaStorePathHelper.canonicalizePath("/sdcard/DCIM/Camera/", roots)
        )
        assertEquals(
            "/storage/emulated/0",
            MediaStorePathHelper.canonicalizePath("/sdcard", roots)
        )
        assertEquals(
            "/storage/ABCD-1234/DCIM",
            MediaStorePathHelper.canonicalizePath("/storage/ABCD-1234/DCIM", roots)
        )
    }

    @Test
    fun `areSameFolder treats sdcard and emulated primary root as identical`() {
        assertTrue(
            MediaStorePathHelper.areSameFolder(
                "/sdcard/DCIM/Camera",
                "/storage/emulated/0/DCIM/Camera/",
                roots
            )
        )
        assertFalse(
            MediaStorePathHelper.areSameFolder(
                "/sdcard/DCIM/Camera",
                "/storage/emulated/0/Pictures/Anime",
                roots
            )
        )
        assertFalse(
            MediaStorePathHelper.areSameFolder(
                "/storage/ABCD-1234/DCIM/Camera",
                "/storage/emulated/0/DCIM/Camera",
                roots
            )
        )
    }
}
