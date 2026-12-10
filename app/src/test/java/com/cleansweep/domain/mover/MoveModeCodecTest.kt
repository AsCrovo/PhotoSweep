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

import com.cleansweep.data.repository.MoveMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Covers the plan C-1 setting codec.
 *
 * Two properties decide whether the setting is usable at all: the default must be the cloud-safe mode
 * (otherwise a fresh install reproduces the duplicate-copy bug), and a stored value must survive the
 * round trip - including an unreadable one, which must fall back instead of crashing the settings
 * screen or, worse, degrading silently to the noisy mode.
 */
class MoveModeCodecTest {

    @Test
    fun `default mode is the cloud safe atomic move`() {
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.defaultMode)
    }

    @Test
    fun `default is what an empty preference decodes to`() {
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode(null))
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode(""))
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode("   "))
    }

    @Test
    fun `every mode survives the encode decode round trip`() {
        MoveMode.entries.forEach { mode ->
            assertEquals(mode, MoveModeCodec.decode(MoveModeCodec.encode(mode)))
        }
    }

    @Test
    fun `encode writes the enum name`() {
        assertEquals("MEDIA_STORE_ATOMIC", MoveModeCodec.encode(MoveMode.MEDIA_STORE_ATOMIC))
        assertEquals("DIRECT_FILE", MoveModeCodec.encode(MoveMode.DIRECT_FILE))
    }

    @Test
    fun `decode matches case insensitively and trims`() {
        assertEquals(MoveMode.DIRECT_FILE, MoveModeCodec.decode("direct_file"))
        assertEquals(MoveMode.DIRECT_FILE, MoveModeCodec.decode("  Direct_File  "))
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode("media_store_atomic"))
    }

    @Test
    fun `an unreadable value falls back to the cloud safe mode instead of throwing`() {
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode("NOT_A_MODE"))
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode("{\"broken\":true}"))
        assertEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveModeCodec.decode("../etc/passwd"))
    }

    @Test
    fun `the two modes are actually different values`() {
        // Guards the enum against a copy-paste edit that gives both constants the same name.
        assertNotEquals(MoveMode.MEDIA_STORE_ATOMIC, MoveMode.DIRECT_FILE)
        assertEquals(2, MoveMode.entries.size)
    }
}
