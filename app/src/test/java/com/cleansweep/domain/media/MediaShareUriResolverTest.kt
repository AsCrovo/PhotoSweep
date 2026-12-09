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
 * Covers the "open with / share" URI rules.
 *
 * The bug these tests pin down: a photo handed to the system gallery as
 * `content://media/external/file/<id>` cannot be found in the gallery's own table, so the gallery
 * falls back to some other picture. The fix is to send the concrete collection URI, and this class
 * checks every branch of that decision without an emulator.
 */
class MediaShareUriResolverTest {

    private val imageFileUri = "content://media/external/file/1234"
    private val videoFileUri = "content://media/external/file/5678"
    private val imageConcreteUri = "content://media/external/images/media/1234"
    private val videoConcreteUri = "content://media/external/video/media/5678"

    // ------------------------------------------------------------- generic files

    @Test
    fun `generic file uri is recognised`() {
        assertTrue(MediaShareUriResolver.isGenericFileUri(imageFileUri))
        assertFalse(MediaShareUriResolver.isGenericFileUri(imageConcreteUri))
        assertFalse(MediaShareUriResolver.isGenericFileUri("file:///storage/emulated/0/DCIM/IMG_1.jpg"))
    }

    @Test
    fun `generic file uri becomes images collection for a photo`() {
        assertEquals(
            imageConcreteUri,
            MediaShareUriResolver.resolveConcreteUri(imageFileUri, isVideo = false)
        )
    }

    @Test
    fun `generic file uri becomes video collection for a video`() {
        assertEquals(
            videoConcreteUri,
            MediaShareUriResolver.resolveConcreteUri(videoFileUri, isVideo = true)
        )
    }

    @Test
    fun `generic file uri keeps a non default volume`() {
        assertEquals(
            "content://media/external_primary/images/media/42",
            MediaShareUriResolver.resolveConcreteUri("content://media/external_primary/file/42", isVideo = false)
        )
        assertEquals(
            "content://media/0123-4567/video/media/42",
            MediaShareUriResolver.resolveConcreteUri("content://media/0123-4567/file/42", isVideo = true)
        )
    }

    // ---------------------------------------------------------- concrete pass-through

    @Test
    fun `concrete images uri is passed through untouched`() {
        assertEquals(
            imageConcreteUri,
            MediaShareUriResolver.resolveConcreteUri(imageConcreteUri, isVideo = false)
        )
    }

    @Test
    fun `concrete video uri is passed through untouched`() {
        assertEquals(
            videoConcreteUri,
            MediaShareUriResolver.resolveConcreteUri(videoConcreteUri, isVideo = true)
        )
    }

    @Test
    fun `concrete uri keeps query parameters`() {
        val withQuery = "$imageConcreteUri?width=640&height=480"
        assertEquals(withQuery, MediaShareUriResolver.resolveConcreteUri(withQuery, isVideo = false))
    }

    @Test
    fun `is concrete media uri tells the two tables apart`() {
        assertTrue(MediaShareUriResolver.isConcreteMediaUri(imageConcreteUri))
        assertTrue(MediaShareUriResolver.isConcreteMediaUri(videoConcreteUri))
        assertFalse(MediaShareUriResolver.isConcreteMediaUri(imageFileUri))
        assertFalse(MediaShareUriResolver.isConcreteMediaUri("content://com.android.externalstorage.documents/tree/x"))
    }

    // ------------------------------------------------------------------ parsing

    @Test
    fun `parse extracts volume collection and id`() {
        val parts = MediaShareUriResolver.parseMediaUri(imageFileUri)
        assertEquals("external", parts?.volume)
        assertEquals("file", parts?.collection)
        assertEquals(1234L, parts?.id)

        val concrete = MediaShareUriResolver.parseMediaUri(videoConcreteUri)
        assertEquals("external", concrete?.volume)
        assertEquals("video", concrete?.collection)
        assertEquals(5678L, concrete?.id)
    }

    @Test
    fun `parse rejects what it cannot resolve`() {
        assertNull(MediaShareUriResolver.parseMediaUri(null))
        assertNull(MediaShareUriResolver.parseMediaUri(""))
        assertNull(MediaShareUriResolver.parseMediaUri("   "))
        // No row id at all: a bogus 0 would open the wrong picture.
        assertNull(MediaShareUriResolver.parseMediaUri("content://media/external/file"))
        assertNull(MediaShareUriResolver.parseMediaUri("content://media/external/file/not-a-number"))
        // Not a MediaStore URI.
        assertNull(MediaShareUriResolver.parseMediaUri("file:///storage/emulated/0/DCIM/IMG_1.jpg"))
        assertNull(MediaShareUriResolver.parseMediaUri("/storage/emulated/0/DCIM/IMG_1.jpg"))
        assertNull(MediaShareUriResolver.parseMediaUri("content://com.android.providers.media.documents/document/image%3A12"))
    }

    @Test
    fun `parse ignores query and fragment when reading the id`() {
        assertEquals(1234L, MediaShareUriResolver.mediaRowId("$imageFileUri?foo=bar"))
        assertEquals(1234L, MediaShareUriResolver.mediaRowId("$imageFileUri#frag"))
        assertEquals("external", MediaShareUriResolver.mediaVolume("$imageFileUri?foo=bar"))
    }

    // ------------------------------------------------------------ local file path

    @Test
    fun `local path is extracted from a file uri`() {
        assertEquals(
            "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
            MediaShareUriResolver.localFilePath("file:///storage/emulated/0/DCIM/Camera/IMG_001.jpg")
        )
    }

    @Test
    fun `local path accepts a bare absolute path but not a content uri`() {
        assertEquals(
            "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
            MediaShareUriResolver.localFilePath("/storage/emulated/0/DCIM/Camera/IMG_001.jpg")
        )
        assertNull(MediaShareUriResolver.localFilePath(imageFileUri))
        assertNull(MediaShareUriResolver.localFilePath(null))
        assertNull(MediaShareUriResolver.localFilePath("relative/path/IMG_001.jpg"))
    }

    // -------------------------------------------------------------------- mime

    @Test
    fun `mime usability rejects placeholders`() {
        assertFalse(MediaShareUriResolver.isUsableMimeType(null))
        assertFalse(MediaShareUriResolver.isUsableMimeType(""))
        assertFalse(MediaShareUriResolver.isUsableMimeType("   "))
        assertFalse(MediaShareUriResolver.isUsableMimeType("application/octet-stream"))
        assertFalse(MediaShareUriResolver.isUsableMimeType("APPLICATION/OCTET-STREAM"))
        // No type/subtype separator, or nothing after it: an intent filter cannot match.
        assertFalse(MediaShareUriResolver.isUsableMimeType("image"))
        assertFalse(MediaShareUriResolver.isUsableMimeType("image/"))
        assertTrue(MediaShareUriResolver.isUsableMimeType("image/jpeg"))
        assertTrue(MediaShareUriResolver.isUsableMimeType(" video/mp4 "))
    }

    @Test
    fun `declared mime type wins over the resolver`() {
        assertEquals(
            "image/jpeg",
            MediaShareUriResolver.normalizeMimeType("image/jpeg", "image/webp", isVideo = false)
        )
    }

    @Test
    fun `declared placeholder falls back to the resolver`() {
        assertEquals(
            "video/mp4",
            MediaShareUriResolver.normalizeMimeType(
                MediaShareUriResolver.UNKNOWN_MIME_TYPE,
                "video/mp4",
                isVideo = true
            )
        )
        assertEquals(
            "image/webp",
            MediaShareUriResolver.normalizeMimeType("", "image/webp", isVideo = false)
        )
    }

    @Test
    fun `wildcard is the last resort and never null`() {
        assertEquals(
            "image/*",
            MediaShareUriResolver.normalizeMimeType(null, null, isVideo = false)
        )
        assertEquals(
            "video/*",
            MediaShareUriResolver.normalizeMimeType(
                MediaShareUriResolver.UNKNOWN_MIME_TYPE,
                MediaShareUriResolver.UNKNOWN_MIME_TYPE,
                isVideo = true
            )
        )
    }

    @Test
    fun `mime type is normalised to lower case`() {
        assertEquals(
            "image/jpeg",
            MediaShareUriResolver.normalizeMimeType("IMAGE/JPEG", null, isVideo = false)
        )
        assertEquals(
            "video/mp4",
            MediaShareUriResolver.normalizeMimeType(" Video/MP4 ", null, isVideo = true)
        )
    }

    // ------------------------------------------------------------------ building

    @Test
    fun `collection follows the media kind`() {
        assertEquals("images", MediaShareUriResolver.collectionFor(isVideo = false))
        assertEquals("video", MediaShareUriResolver.collectionFor(isVideo = true))
    }

    @Test
    fun `concrete uri builder defaults the volume`() {
        assertEquals(
            imageConcreteUri,
            MediaShareUriResolver.concreteMediaUri(null, isVideo = false, id = 1234L)
        )
        assertEquals(
            "content://media/external/video/media/5678",
            MediaShareUriResolver.concreteMediaUri("  ", isVideo = true, id = 5678L)
        )
    }

    @Test
    fun `resolved generic uri round trips through the parser`() {
        val resolved = MediaShareUriResolver.resolveConcreteUri(videoFileUri, isVideo = true)
        assertEquals(videoConcreteUri, resolved)
        assertTrue(MediaShareUriResolver.isConcreteMediaUri(resolved))
        assertEquals(5678L, MediaShareUriResolver.mediaRowId(resolved))
    }

    @Test
    fun `content uri is not treated as a local path`() {
        // The caller must go through the resolver, not guess a path from a content URI.
        assertNull(MediaShareUriResolver.localFilePath(imageConcreteUri))
        assertNull(MediaShareUriResolver.resolveConcreteUri("file:///storage/emulated/0/DCIM/IMG_1.jpg", isVideo = false))
    }
}
