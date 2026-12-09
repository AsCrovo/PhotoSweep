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

package com.cleansweep.domain.trace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the contract with ACG Image Tracer, which cannot be verified by compiling both apps.
 *
 * The interesting failures are all silent: a video offered for tracing, a file name that escapes
 * the receiver's cache directory, or a missing target app that crashes instead of explaining
 * itself. Each of those is a branch here.
 */
class AcgTraceIntentContractTest {

    private val imageUri = "content://media/external/images/media/1234"
    private val videoUri = "content://media/external/video/media/5678"

    // ------------------------------------------------------------ target identity

    @Test
    fun `contract names match the receiving app exactly`() {
        // Both values are the wire format; a typo here is invisible at compile time.
        assertEquals("com.ascrovo.acgtracer", AcgTraceIntentContract.TARGET_PACKAGE)
        assertEquals("android.intent.action.SEND", AcgTraceIntentContract.ACTION_SEND)
        assertEquals(
            "com.ascrovo.acgtracer.EXTRA_ORIGINAL_FILENAME",
            AcgTraceIntentContract.EXTRA_ORIGINAL_FILENAME
        )
        assertEquals(
            "com.ascrovo.acgtracer.EXTRA_SOURCE_APP",
            AcgTraceIntentContract.EXTRA_SOURCE_APP
        )
        assertEquals("com.photosweep", AcgTraceIntentContract.SOURCE_APP_VALUE)
        assertEquals(0x00000001, AcgTraceIntentContract.FLAG_GRANT_READ_URI_PERMISSION)
    }

    // ----------------------------------------------------------------- planning

    @Test
    fun `a normal photo plans a ready hand-off`() {
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "151703767_p0.png",
            streamUri = imageUri,
            mimeType = "image/png",
            isVideo = false
        )

        val spec = (plan as AcgTraceIntentContract.Plan.Ready).spec
        assertEquals("image/png", spec.mimeType)
        assertEquals(imageUri, spec.streamUri)
        assertEquals("151703767_p0.png", spec.clipLabel)
        assertEquals("151703767_p0.png", spec.originalFilename)
    }

    @Test
    fun `videos are refused before any uri is inspected`() {
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "clip.mp4",
            streamUri = videoUri,
            mimeType = "video/mp4",
            isVideo = true
        )

        assertEquals(AcgTraceIntentContract.Plan.NotAnImage, plan)
        assertEquals(
            AcgTraceIntentContract.Failure.NOT_AN_IMAGE,
            AcgTraceIntentContract.failureFor(plan, targetResolvable = true)
        )
    }

    @Test
    fun `a video that lies about its mime type is still refused`() {
        // MediaStore rows can carry a stale type; the isVideo flag is the one that counts.
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "clip.mp4",
            streamUri = videoUri,
            mimeType = "image/jpeg",
            isVideo = true
        )

        assertEquals(AcgTraceIntentContract.Plan.NotAnImage, plan)
    }

    @Test
    fun `a photo without a shareable uri is reported as such`() {
        for (blank in listOf(null, "", "   ")) {
            val plan = AcgTraceIntentContract.planTrace(
                displayName = "photo.png",
                streamUri = blank,
                mimeType = "image/png",
                isVideo = false
            )
            assertEquals(AcgTraceIntentContract.Plan.MissingShareUri, plan)
            assertEquals(
                AcgTraceIntentContract.Failure.MISSING_URI,
                AcgTraceIntentContract.failureFor(plan, targetResolvable = true)
            )
        }
    }

    @Test
    fun `an unusable mime type falls back to the image wildcard`() {
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "photo.jpg",
            streamUri = imageUri,
            mimeType = "application/octet-stream",
            isVideo = false
        )

        val spec = (plan as AcgTraceIntentContract.Plan.Ready).spec
        assertEquals(AcgTraceIntentContract.IMAGE_WILDCARD, spec.mimeType)
    }

    @Test
    fun `a declared mime type is normalised to lower case`() {
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "photo.jpg",
            streamUri = imageUri,
            mimeType = "IMAGE/JPEG",
            isVideo = false
        )

        assertEquals("image/jpeg", (plan as AcgTraceIntentContract.Plan.Ready).spec.mimeType)
    }

    // -------------------------------------------------------------- image filter

    @Test
    fun `only image media counts as traceable`() {
        assertTrue(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = "image/png"))
        assertTrue(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = "IMAGE/WEBP"))
        // MediaStore's placeholder must not hide the button: it is what photos often report.
        assertTrue(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = "application/octet-stream"))
        assertTrue(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = null))
        assertTrue(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = ""))

        assertFalse(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = "video/mp4"))
        assertFalse(AcgTraceIntentContract.isTraceableImage(isVideo = false, mimeType = "audio/mpeg"))
        assertFalse(AcgTraceIntentContract.isTraceableImage(isVideo = true, mimeType = "image/png"))
    }

    // ------------------------------------------------------------ name sanitising

    @Test
    fun `a plain file name survives untouched`() {
        assertEquals(
            "151703767_p0.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("151703767_p0.png")
        )
        assertEquals(
            "yande.re 1122334 swimsuit.jpg",
            AcgTraceIntentContract.sanitizeOriginalFilename("  yande.re 1122334 swimsuit.jpg  ")
        )
    }

    @Test
    fun `path traversal never reaches the receiving app`() {
        // Only the last segment is kept, so the receiver's cache directory stays its own.
        assertEquals(
            "passwd.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("../../etc/passwd.png")
        )
        assertEquals(
            "evil.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("""..\..\windows\evil.png""")
        )
        assertEquals(
            "photo.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("/storage/emulated/0/DCIM/photo.png")
        )
    }

    @Test
    fun `dot dot survivors and empty results are rejected`() {
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename(null))
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename(""))
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename("   "))
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename("../../"))
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename(".."))
        assertNull(AcgTraceIntentContract.sanitizeOriginalFilename("."))

        // "a..b" loses the traversal marker but keeps its own name.
        assertEquals("ab.png", AcgTraceIntentContract.sanitizeOriginalFilename("a..b.png"))
    }

    @Test
    fun `query strings fragments and control characters are stripped`() {
        assertEquals(
            "151703767_p0.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("151703767_p0.png?size=full#frag")
        )
        assertEquals(
            "clean.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("clean.png\r\n")
        )
        assertEquals(
            "tab.png",
            AcgTraceIntentContract.sanitizeOriginalFilename("tab\t\t.png")
        )
    }

    @Test
    fun `an over-long name is truncated instead of forwarded whole`() {
        val longName = "a".repeat(400) + ".png"
        val sanitized = AcgTraceIntentContract.sanitizeOriginalFilename(longName)

        assertEquals(255, sanitized?.length)
        assertTrue(sanitized!!.all { it == 'a' })
    }

    @Test
    fun `a plan without a usable name still carries the uri as its label`() {
        // requireShareableUri can hand back a FileProvider URI whose last segment is the name.
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "../",
            streamUri = "content://com.photosweep.provider/shared/photo.png",
            mimeType = "image/png",
            isVideo = false
        )

        val spec = (plan as AcgTraceIntentContract.Plan.Ready).spec
        assertEquals("", spec.originalFilename)
        assertEquals("photo.png", spec.clipLabel)
    }

    // ------------------------------------------------------------ install gating

    @Test
    fun `a missing tracer is reported instead of launched`() {
        val plan = AcgTraceIntentContract.planTrace(
            displayName = "photo.png",
            streamUri = imageUri,
            mimeType = "image/png",
            isVideo = false
        )

        assertNull(AcgTraceIntentContract.failureFor(plan, targetResolvable = true))
        assertEquals(
            AcgTraceIntentContract.Failure.TARGET_NOT_INSTALLED,
            AcgTraceIntentContract.failureFor(plan, targetResolvable = false)
        )
    }
}
