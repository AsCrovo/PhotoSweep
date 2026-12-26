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

package com.cleansweep.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencePathSetCodecTest {

    @Test
    fun roundTrip_preservesPathsWithCommasAndUnicode() {
        val paths = listOf(
            "/storage/emulated/0/DCIM/Paris, France/IMG_001.jpg",
            "/storage/emulated/0/Pictures/a,b,c/旅行, 2026.png",
            "/storage/emulated/0/Download/simple.webp"
        )
        val encoded = PreferencePathSetCodec.encodeList(paths)
        assertTrue(encoded.startsWith("["))
        assertEquals(paths, PreferencePathSetCodec.decodeList(encoded))
    }

    @Test
    fun decodeSet_deduplicatesAndPreservesCommas() {
        val paths = setOf(
            "/storage/emulated/0/DCIM/One, Two",
            "/storage/emulated/0/Pictures/Plain"
        )
        val encoded = PreferencePathSetCodec.encodeSet(paths)
        assertEquals(paths, PreferencePathSetCodec.decodeSet(encoded))
    }

    @Test
    fun decode_supportsLegacyCommaSeparatedFormat() {
        val legacy = "/storage/emulated/0/DCIM/Camera,/storage/emulated/0/Pictures/Screenshots,"
        assertEquals(
            listOf(
                "/storage/emulated/0/DCIM/Camera",
                "/storage/emulated/0/Pictures/Screenshots"
            ),
            PreferencePathSetCodec.decodeList(legacy)
        )
    }

    @Test
    fun decode_handlesNullAndBlank() {
        assertTrue(PreferencePathSetCodec.decodeList(null).isEmpty())
        assertTrue(PreferencePathSetCodec.decodeList("").isEmpty())
        assertTrue(PreferencePathSetCodec.decodeSet("   ").isEmpty())
    }
}
