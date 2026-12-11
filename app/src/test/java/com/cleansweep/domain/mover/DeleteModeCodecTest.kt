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

import com.cleansweep.data.repository.DeleteMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the API-aware default delete mode.
 *
 * The bug: `APP_TRASH` was the default everywhere and it is the one mode that is *not* cloud-sync
 * safe - it hides a file with `renameTo`, which a cloud album reads as data loss and repairs by
 * restoring the photo. Every user who never opened the settings screen hit it.
 *
 * The rule under test: on Android 11+ a fresh install uses `SYSTEM_TRASH` (the platform recycle bin,
 * one confirmation per batch, cloud-safe and still recoverable); API 29 has no such API so it keeps
 * `APP_TRASH`. A value the user really picked always wins, including `APP_TRASH` on a modern device,
 * because changing a default must never override a deliberate choice.
 */
class DeleteModeCodecTest {

    private companion object {
        const val API_29 = 29
        const val API_30 = 30
        const val API_34 = 34
    }

    // ------------------------------------------------------------ the API default

    @Test
    fun `Android 11 and newer default to the system recycle bin`() {
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.defaultModeFor(API_30))
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.defaultModeFor(API_34))
    }

    @Test
    fun `API 29 defaults to the in-app bin because it has no system bin`() {
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.defaultModeFor(API_29))
    }

    @Test
    fun `API 30 is the first level with the cloud safe default`() {
        assertNotEquals(
            DeleteModeCodec.defaultModeFor(API_30 - 1),
            DeleteModeCodec.defaultModeFor(API_30)
        )
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.defaultModeFor(API_30))
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.defaultModeFor(API_30 - 1))
    }

    @Test
    fun `permanent delete is never an implicit default on any API level`() {
        // It is unrecoverable, so it must always be an explicit choice - on 29 and on 30+.
        listOf(21, 26, 28, 29, 30, 31, 33, 34, 35, 36).forEach { sdk ->
            assertNotEquals(DeleteMode.PERMANENT, DeleteModeCodec.defaultModeFor(sdk))
        }
    }

    @Test
    fun `the default never claims a mode the platform cannot honour`() {
        // Below Android 11 the default must be a mode the pipeline can really execute; SYSTEM_TRASH
        // would silently degrade to the app bin and the picker would show the wrong thing.
        assertTrue(DeleteModeCodec.defaultModeFor(API_29) != DeleteMode.SYSTEM_TRASH)
    }

    // ------------------------------------------------------------------- decoding

    @Test
    fun `a missing value resolves to the API default`() {
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode(null, API_34))
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.decode(null, API_29))
    }

    @Test
    fun `a blank value resolves to the API default`() {
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("", API_34))
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("   ", API_34))
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.decode("  ", API_29))
    }

    @Test
    fun `an unreadable value never throws and falls back to the API default`() {
        // A downgrade, a renamed constant or a hand-edited preferences file must not crash the
        // settings screen or the swiper pipeline.
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("NOT_A_MODE", API_34))
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.decode("NOT_A_MODE", API_29))
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("{garbage}", API_34))
    }

    @Test
    fun `a deliberate APP_TRASH choice survives on a modern device`() {
        // The whole point of a default is that it yields to the user. A user who picked the silent
        // mode on Android 14 keeps it after every app start.
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.decode("APP_TRASH", API_34))
    }

    @Test
    fun `every stored mode round trips on every API level`() {
        DeleteMode.entries.forEach { mode ->
            listOf(API_29, API_30, API_34).forEach { sdk ->
                val encoded = DeleteModeCodec.encode(mode)
                assertEquals(
                    "decode(encode($mode)) at sdk $sdk",
                    mode,
                    DeleteModeCodec.decode(encoded, sdk)
                )
            }
        }
    }

    @Test
    fun `the stored form is the enum name`() {
        assertEquals("APP_TRASH", DeleteModeCodec.encode(DeleteMode.APP_TRASH))
        assertEquals("SYSTEM_TRASH", DeleteModeCodec.encode(DeleteMode.SYSTEM_TRASH))
        assertEquals("PERMANENT", DeleteModeCodec.encode(DeleteMode.PERMANENT))
    }

    @Test
    fun `decoding is case insensitive so an older build still loads`() {
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("system_trash", API_34))
        assertEquals(DeleteMode.PERMANENT, DeleteModeCodec.decode("permanent", API_34))
        assertEquals(DeleteMode.APP_TRASH, DeleteModeCodec.decode(" app_trash ", API_34))
    }

    @Test
    fun `a whitespace padded value still decodes`() {
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteModeCodec.decode("\n SYSTEM_TRASH \t", API_34))
    }
}
