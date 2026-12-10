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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the collision-free naming rule shared by the atomic move and the file-level move.
 *
 * The failure this prevents is silent data loss: `File.renameTo` onto an existing name replaces that
 * file on Linux, so a move between two albums that both hold `IMG_001.jpg` used to destroy the
 * target's copy without a single error.
 */
class UniqueFileNamePolicyTest {

    @Test
    fun `a free name is returned unchanged`() {
        assertEquals(
            "IMG_001.jpg",
            UniqueFileNamePolicy.resolveUniqueName("IMG_001.jpg", emptySet())
        )
    }

    @Test
    fun `the first collision gains a one suffix`() {
        assertEquals(
            "IMG_001 (1).jpg",
            UniqueFileNamePolicy.resolveUniqueName("IMG_001.jpg", setOf("IMG_001.jpg"))
        )
    }

    @Test
    fun `counting continues while suffixes are taken`() {
        assertEquals(
            "IMG_001 (3).jpg",
            UniqueFileNamePolicy.resolveUniqueName(
                "IMG_001.jpg",
                setOf("IMG_001.jpg", "IMG_001 (1).jpg", "IMG_001 (2).jpg")
            )
        )
    }

    @Test
    fun `collision detection ignores case because Android storage does`() {
        assertEquals(
            "img_001 (1).JPG",
            UniqueFileNamePolicy.resolveUniqueName("img_001.JPG", setOf("IMG_001.jpg"))
        )
    }

    @Test
    fun `a file without extension keeps its body`() {
        assertEquals("clip (1)", UniqueFileNamePolicy.resolveUniqueName("clip", setOf("clip")))
    }

    @Test
    fun `split keeps a leading dot as part of the name`() {
        assertEquals(".nomedia" to "", UniqueFileNamePolicy.splitNameAndExtension(".nomedia"))
    }

    @Test
    fun `split separates only the last extension`() {
        assertEquals(
            "photo.final" to ".jpg",
            UniqueFileNamePolicy.splitNameAndExtension("photo.final.jpg")
        )
    }

    @Test
    fun `a trailing dot is part of the name`() {
        assertEquals("weird." to "", UniqueFileNamePolicy.splitNameAndExtension("weird."))
    }

    @Test
    fun `a blank name falls back to the caller's placeholder`() {
        assertEquals("media", UniqueFileNamePolicy.resolveUniqueName("", emptySet()))
        assertEquals("fallback.jpg", UniqueFileNamePolicy.resolveUniqueName("   ", emptySet(), "fallback.jpg"))
    }

    @Test
    fun `a saturated directory uses the exhausted fallback instead of overwriting`() {
        val taken = mutableSetOf("a.jpg")
        (1..UniqueFileNamePolicy.MAX_NUMBERED_ATTEMPTS).forEach { taken += "a ($it).jpg" }
        val resolved = UniqueFileNamePolicy.resolveUniqueName(
            "a.jpg",
            taken,
            exhaustedFallback = "a (1234567890).jpg"
        )
        assertEquals("a (1234567890).jpg", resolved)
        assertFalse(UniqueFileNamePolicy.isTaken(taken, resolved))
    }

    @Test
    fun `isTaken is a case insensitive membership check`() {
        assertTrue(UniqueFileNamePolicy.isTaken(setOf("IMG.JPG"), "img.jpg"))
        assertFalse(UniqueFileNamePolicy.isTaken(setOf("IMG.JPG"), "other.jpg"))
        assertFalse(UniqueFileNamePolicy.isTaken(emptySet(), "img.jpg"))
    }

    @Test
    fun `a dot-prefixed name that collides still gets a suffix before the whole body`() {
        // `IMG (1).jpg` style, not `IMG (1)..jpg`: the dot belongs to the body, not to a second
        // extension.
        assertEquals(
            ".hidden (1).jpg",
            UniqueFileNamePolicy.resolveUniqueName(".hidden.jpg", setOf(".hidden.jpg"))
        )
    }
}
