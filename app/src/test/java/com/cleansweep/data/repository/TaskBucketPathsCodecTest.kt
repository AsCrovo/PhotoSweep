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

class TaskBucketPathsCodecTest {

    @Test
    fun `round trips a single path`() {
        val paths = listOf("/storage/emulated/0/Pictures/TestAlbumA")
        assertEquals(paths, TaskBucketPathsCodec.decode(TaskBucketPathsCodec.encode(paths)))
    }

    @Test
    fun `round trips multiple paths`() {
        val paths = listOf(
            "/storage/emulated/0/Pictures/TestAlbumA",
            "/storage/emulated/0/DCIM/Camera",
            "/storage/emulated/0/Pictures/Screenshots"
        )
        assertEquals(paths, TaskBucketPathsCodec.decode(TaskBucketPathsCodec.encode(paths)))
    }

    @Test
    fun `round trips paths with commas and quotes`() {
        val paths = listOf(
            "/storage/emulated/0/Pictures/weird, folder",
            "/storage/emulated/0/Pictures/say \"hi\"",
            "/storage/emulated/0/Pictures/back\\slash"
        )
        assertEquals(paths, TaskBucketPathsCodec.decode(TaskBucketPathsCodec.encode(paths)))
    }

    @Test
    fun `empty list encodes to an empty json array and decodes back`() {
        assertEquals("[]", TaskBucketPathsCodec.encode(emptyList()))
        assertTrue(TaskBucketPathsCodec.decode("[]").isEmpty())
    }

    @Test
    fun `null and blank decode to empty without throwing`() {
        assertTrue(TaskBucketPathsCodec.decode(null).isEmpty())
        assertTrue(TaskBucketPathsCodec.decode("").isEmpty())
        assertTrue(TaskBucketPathsCodec.decode("   ").isEmpty())
    }

    @Test
    fun `corrupted value degrades gracefully`() {
        // A truncated value must never throw: a broken row cannot be allowed to crash the list.
        val decoded = TaskBucketPathsCodec.decode("[\"/storage/a\",\"/storage/b")
        assertEquals(listOf("/storage/a", "/storage/b"), decoded)
    }

    @Test
    fun `legacy separator values still decode`() {
        assertEquals(
            listOf("/storage/a", "/storage/b"),
            TaskBucketPathsCodec.decode("/storage/a|||---|||/storage/b")
        )
    }
}
