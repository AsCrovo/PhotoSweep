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

package com.cleansweep.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSortOrderTest {

    private data class FakeMedia(
        override val sortId: String,
        override val dateTaken: Long,
        override val dateModified: Long,
        override val displayName: String,
        override val size: Long
    ) : SortableMedia

    // Deliberately declared in a "random" order so the assertions prove the sort actually reorders.
    private val a = FakeMedia("/p/a.jpg", dateTaken = 300L, dateModified = 30L, displayName = "a.jpg", size = 300L)
    private val b = FakeMedia("/p/b.jpg", dateTaken = 100L, dateModified = 40L, displayName = "b.jpg", size = 100L)
    private val c = FakeMedia("/p/c.jpg", dateTaken = 200L, dateModified = 20L, displayName = "c.jpg", size = 200L)
    private val d = FakeMedia("/p/d.jpg", dateTaken = 400L, dateModified = 10L, displayName = "d.jpg", size = 50L)

    private val items = listOf(a, d, b, c)

    private fun ids(result: List<FakeMedia>) = result.map { it.sortId }

    @Test
    fun `date taken desc puts newest first`() {
        assertEquals(
            listOf("/p/d.jpg", "/p/a.jpg", "/p/c.jpg", "/p/b.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.DATE_TAKEN_DESC))
        )
    }

    @Test
    fun `date taken asc puts oldest first`() {
        assertEquals(
            listOf("/p/b.jpg", "/p/c.jpg", "/p/a.jpg", "/p/d.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.DATE_TAKEN_ASC))
        )
    }

    @Test
    fun `date modified desc puts most recently modified first`() {
        assertEquals(
            listOf("/p/b.jpg", "/p/a.jpg", "/p/c.jpg", "/p/d.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.DATE_MODIFIED_DESC))
        )
    }

    @Test
    fun `date modified asc puts least recently modified first`() {
        assertEquals(
            listOf("/p/d.jpg", "/p/c.jpg", "/p/a.jpg", "/p/b.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.DATE_MODIFIED_ASC))
        )
    }

    @Test
    fun `name asc sorts a to z`() {
        assertEquals(
            listOf("/p/a.jpg", "/p/b.jpg", "/p/c.jpg", "/p/d.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.NAME_ASC))
        )
    }

    @Test
    fun `name desc sorts z to a`() {
        assertEquals(
            listOf("/p/d.jpg", "/p/c.jpg", "/p/b.jpg", "/p/a.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.NAME_DESC))
        )
    }

    @Test
    fun `size desc puts biggest first`() {
        assertEquals(
            listOf("/p/a.jpg", "/p/c.jpg", "/p/b.jpg", "/p/d.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.SIZE_DESC))
        )
    }

    @Test
    fun `size asc puts smallest first`() {
        assertEquals(
            listOf("/p/d.jpg", "/p/b.jpg", "/p/c.jpg", "/p/a.jpg"),
            ids(items.sortedByMediaOrder(MediaSortOrder.SIZE_ASC))
        )
    }

    @Test
    fun `name sorting is case insensitive`() {
        val lower = FakeMedia("/p/1", 0L, 0L, "banana.jpg", 1L)
        val upper = FakeMedia("/p/2", 0L, 0L, "Apple.jpg", 1L)
        val result = listOf(lower, upper).sortedByMediaOrder(MediaSortOrder.NAME_ASC)
        assertEquals(listOf("/p/2", "/p/1"), ids(result))
    }

    @Test
    fun `equal keys fall back to a stable path order`() {
        val x = FakeMedia("/p/x.jpg", dateTaken = 50L, dateModified = 0L, displayName = "same.jpg", size = 7L)
        val y = FakeMedia("/p/y.jpg", dateTaken = 50L, dateModified = 0L, displayName = "same.jpg", size = 7L)
        MediaSortOrder.entries.forEach { order ->
            assertEquals(
                "order $order must be deterministic",
                listOf("/p/x.jpg", "/p/y.jpg"),
                ids(listOf(x, y).sortedByMediaOrder(order))
            )
        }
    }

    @Test
    fun `sorting never drops or duplicates items`() {
        MediaSortOrder.entries.forEach { order ->
            val result = items.sortedByMediaOrder(order)
            assertEquals("order $order changed the item count", items.size, result.size)
            assertEquals("order $order lost items", items.toSet(), result.toSet())
        }
    }

    @Test
    fun `empty input stays empty`() {
        MediaSortOrder.entries.forEach { order ->
            assertTrue(emptyList<FakeMedia>().sortedByMediaOrder(order).isEmpty())
        }
    }

    @Test
    fun `default order is date taken desc`() {
        assertEquals(MediaSortOrder.DATE_TAKEN_DESC, MediaSortOrder.DEFAULT)
    }

    @Test
    fun `unknown persisted value falls back to the default order`() {
        assertEquals(MediaSortOrder.DEFAULT, MediaSortOrder.fromNameOrDefault("NOT_A_ORDER"))
        assertEquals(MediaSortOrder.DEFAULT, MediaSortOrder.fromNameOrDefault(null))
        assertNull(MediaSortOrder.fromNameOrNull("NOT_A_ORDER"))
        assertEquals(MediaSortOrder.SIZE_ASC, MediaSortOrder.fromNameOrDefault("SIZE_ASC"))
    }
}
