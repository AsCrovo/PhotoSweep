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

package com.cleansweep.domain.swiper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The policy is generic over the entry type, so the tests use a tiny stand-in for `PendingChange`
 * (which carries an Android `Uri` and therefore cannot be constructed on a plain JVM).
 */
class PendingChangePolicyTest {

    private data class Entry(val path: String, val action: String)

    private val pathOf: (Entry) -> String = { it.path }

    @Test
    fun `upsert appends a new photo`() {
        val existing = listOf(Entry("a", "keep"))
        val result = PendingChangePolicy.upsert(existing, Entry("b", "delete"), pathOf)
        assertEquals(listOf("a", "b"), result.map { it.path })
        assertEquals(listOf("keep", "delete"), result.map { it.action })
    }

    @Test
    fun `upsert into an empty list`() {
        val result = PendingChangePolicy.upsert(emptyList(), Entry("a", "keep"), pathOf)
        assertEquals(1, result.size)
    }

    @Test
    fun `upsert replaces the previous action for the same photo`() {
        // This was the crash: "keep" and "delete" for one photo ended up in two sheet sections.
        val existing = listOf(Entry("a", "keep"), Entry("b", "keep"))
        val result = PendingChangePolicy.upsert(existing, Entry("a", "delete"), pathOf)
        assertEquals(2, result.size)
        assertEquals(1, result.count { it.path == "a" })
        assertEquals("delete", result.first { it.path == "a" }.action)
    }

    @Test
    fun `upsert moves the replaced entry to the end`() {
        val existing = listOf(Entry("a", "keep"), Entry("b", "delete"))
        val result = PendingChangePolicy.upsert(existing, Entry("a", "move"), pathOf)
        assertEquals(listOf("b", "a"), result.map { it.path })
    }

    @Test
    fun `repeated upserts never duplicate a photo`() {
        var list = emptyList<Entry>()
        list = PendingChangePolicy.upsert(list, Entry("a", "keep"), pathOf)
        list = PendingChangePolicy.upsert(list, Entry("a", "delete"), pathOf)
        list = PendingChangePolicy.upsert(list, Entry("a", "keep"), pathOf)
        assertEquals(1, list.size)
        assertEquals("keep", list.single().action)
    }

    @Test
    fun `upsertAll merges batches with last wins`() {
        val existing = listOf(Entry("a", "keep"), Entry("b", "keep"))
        val incoming = listOf(Entry("b", "delete"), Entry("c", "keep"))
        val result = PendingChangePolicy.upsertAll(existing, incoming, pathOf)
        assertEquals(listOf("a", "b", "c"), result.map { it.path })
        assertEquals("delete", result.first { it.path == "b" }.action)
    }

    @Test
    fun `upsertAll with an empty batch is a no-op`() {
        val existing = listOf(Entry("a", "keep"))
        assertEquals(existing, PendingChangePolicy.upsertAll(existing, emptyList(), pathOf))
    }

    @Test
    fun `deduplicate keeps the last entry per photo`() {
        val restored = listOf(
            Entry("a", "keep"),
            Entry("b", "delete"),
            Entry("a", "delete")
        )
        val result = PendingChangePolicy.deduplicate(restored, pathOf)
        assertEquals(listOf("b", "a"), result.map { it.path })
        assertEquals("delete", result.first { it.path == "a" }.action)
    }

    @Test
    fun `deduplicate leaves a clean list untouched`() {
        val clean = listOf(Entry("a", "keep"), Entry("b", "delete"))
        assertEquals(clean, PendingChangePolicy.deduplicate(clean, pathOf))
    }

    @Test
    fun `deduplicate handles short lists`() {
        assertEquals(emptyList<Entry>(), PendingChangePolicy.deduplicate(emptyList(), pathOf))
        val single = listOf(Entry("a", "keep"))
        assertEquals(single, PendingChangePolicy.deduplicate(single, pathOf))
    }

    @Test
    fun `removeByPath drops only the requested photo`() {
        val changes = listOf(Entry("a", "keep"), Entry("b", "delete"))
        val result = PendingChangePolicy.removeByPath(changes, "a", pathOf)
        assertEquals(listOf("b"), result.map { it.path })
    }

    @Test
    fun `removeByPath for a missing photo returns the same list`() {
        val changes = listOf(Entry("a", "keep"))
        assertTrue(changes === PendingChangePolicy.removeByPath(changes, "zzz", pathOf))
    }

    @Test
    fun `removeByPaths drops a whole set in one pass`() {
        val changes = listOf(Entry("a", "keep"), Entry("b", "delete"), Entry("c", "move"))
        val result = PendingChangePolicy.removeByPaths(changes, setOf("a", "c"), pathOf)
        assertEquals(listOf("b"), result.map { it.path })
    }

    @Test
    fun `replace keeps the position of the entry`() {
        val changes = listOf(Entry("a", "keep"), Entry("b", "delete"), Entry("c", "keep"))
        val result = PendingChangePolicy.replace(changes, Entry("b", "keep"), pathOf)
        assertEquals(listOf("a", "b", "c"), result.map { it.path })
        assertEquals("keep", result[1].action)
    }

    @Test
    fun `replace appends an unknown photo`() {
        val result = PendingChangePolicy.replace(emptyList(), Entry("a", "keep"), pathOf)
        assertEquals(listOf("a"), result.map { it.path })
    }

    @Test
    fun `findByPath returns the pending entry`() {
        val changes = listOf(Entry("a", "keep"), Entry("b", "delete"))
        assertNotNull(PendingChangePolicy.findByPath(changes, "b", pathOf))
        assertNull(PendingChangePolicy.findByPath(changes, "c", pathOf))
    }

    @Test
    fun `containsAnyPath detects overlap`() {
        val changes = listOf(Entry("a", "keep"))
        assertTrue(PendingChangePolicy.containsAnyPath(changes, setOf("a", "b"), pathOf))
        assertFalse(PendingChangePolicy.containsAnyPath(changes, setOf("b"), pathOf))
        assertFalse(PendingChangePolicy.containsAnyPath(changes, emptySet(), pathOf))
    }

    @Test
    fun `distinctCount counts photos not entries`() {
        val changes = listOf(Entry("a", "keep"), Entry("a", "delete"), Entry("b", "keep"))
        assertEquals(2, PendingChangePolicy.distinctCount(changes, pathOf))
    }
}
