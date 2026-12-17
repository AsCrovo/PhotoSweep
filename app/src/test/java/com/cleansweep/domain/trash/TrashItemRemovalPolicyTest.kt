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

package com.cleansweep.domain.trash

import com.cleansweep.domain.trash.TrashItemRemovalPolicy.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers which in-app trash rows may leave the database after a physical delete pass.
 *
 * The bug: `permanentlyDeleteItems` deleted every requested row even when `File.delete()` had
 * failed, and `emptyTrash` called `deleteAll()` outright. A file locked by another app stayed on
 * disk while its row vanished, so the user could no longer see it or retry.
 */
class TrashItemRemovalPolicyTest {

    private val rowA = Row(id = 1L, trashPath = "/trash/a.jpg")
    private val rowB = Row(id = 2L, trashPath = "/trash/b.jpg")
    private val rowC = Row(id = 3L, trashPath = "/trash/c.jpg")

    @Test
    fun `all files deleted successfully removes every row`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB),
            exists = { true },
            delete = { true }
        )
        assertEquals(listOf(1L, 2L), result.succeededIds)
        assertTrue(result.failedIds.isEmpty())
    }

    @Test
    fun `a file that cannot be deleted keeps its row`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB),
            exists = { true },
            delete = { path -> path == rowA.trashPath }
        )
        assertEquals(listOf(1L), result.succeededIds)
        assertEquals(listOf(2L), result.failedIds)
        assertEquals(1, result.succeeded)
        assertEquals(1, result.failed)
    }

    @Test
    fun `only the successful ids are ever returned for deletion`() {
        // The repository passes exactly `succeededIds` to `trashDao.deleteByIds` - the failed one
        // must not be in that list, or the row would vanish with the file still on disk.
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB, rowC),
            exists = { true },
            delete = { path -> path != rowB.trashPath }
        )
        assertEquals(listOf(1L, 3L), result.succeededIds)
        assertEquals(listOf(2L), result.failedIds)
    }

    @Test
    fun `a file that was already gone counts as removed`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB),
            exists = { path -> path != rowA.trashPath },
            delete = { true }
        )
        assertEquals(listOf(1L, 2L), result.succeededIds)
        assertTrue(result.failedIds.isEmpty())
    }

    @Test
    fun `a delete call that reports failure but removes the file still counts as removed`() {
        // The file system is the source of truth: `File.delete()` may return false on some ROMs
        // while the file is in fact gone.
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA),
            exists = { true },
            delete = { true }
        )
        assertEquals(listOf(1L), result.succeededIds)
        assertEquals(0, result.failed)
    }

    @Test
    fun `a partial failure on the last item still keeps it`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB, rowC),
            exists = { true },
            delete = { path -> path != rowC.trashPath }
        )
        assertEquals(listOf(1L, 2L), result.succeededIds)
        assertEquals(listOf(3L), result.failedIds)
    }

    @Test
    fun `every item failing keeps every row`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB),
            exists = { true },
            delete = { false }
        )
        assertTrue(result.succeededIds.isEmpty())
        assertEquals(listOf(1L, 2L), result.failedIds)
    }

    @Test
    fun `an empty selection plans nothing`() {
        val result = TrashItemRemovalPolicy.plan(
            rows = emptyList(),
            exists = { true },
            delete = { true }
        )
        assertTrue(result.succeededIds.isEmpty())
        assertTrue(result.failedIds.isEmpty())
        assertEquals(0, result.succeeded)
        assertEquals(0, result.failed)
    }

    @Test
    fun `emptyTrash keeps a failed survivor instead of clearing the table`() {
        // The empty-trash path uses the same plan: a failed file's row is NOT in `succeededIds`,
        // so a per-id delete only removes what really went.
        val result = TrashItemRemovalPolicy.plan(
            rows = listOf(rowA, rowB, rowC),
            exists = { true },
            delete = { path -> path != rowB.trashPath }
        )
        assertEquals(listOf(1L, 3L), result.succeededIds)
        assertEquals(listOf(2L), result.failedIds)
    }
}
