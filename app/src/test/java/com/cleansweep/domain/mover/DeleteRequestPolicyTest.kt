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
import com.cleansweep.domain.mover.DeleteRequestPolicy.RequestKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers how a delete batch is split between "the platform deletes this" and "only the file system
 * can".
 *
 * Both halves of the split are user-visible promises:
 *  - an indexed item goes through one `createDeleteRequest` / `createTrashRequest` dialog, which is
 *    what stops a cloud-synced album from restoring the photo;
 *  - an item with no MediaStore row is deleted at the file level and verified, instead of taking the
 *    whole batch down - both request builders reject a batch with no media item in it.
 */
class DeleteRequestPolicyTest {

    private fun candidate(path: String, isIndexed: Boolean) =
        DeleteRequestPolicy.Candidate(path = path, isIndexed = isIndexed)

    private val indexed = listOf(
        candidate("/storage/emulated/0/DCIM/Camera/IMG_1.jpg", isIndexed = true),
        candidate("/storage/emulated/0/DCIM/Camera/IMG_2.jpg", isIndexed = true)
    )

    private val unindexed = listOf(
        candidate("/sdcard/DCIM/Camera/local_only.jpg", isIndexed = false)
    )

    // ------------------------------------------------------- permanent delete plan

    @Test
    fun `permanent delete on Android 11 uses the delete request for indexed items`() {
        val plan = DeleteRequestPolicy.plan(indexed, DeleteMode.PERMANENT, sdkInt = 34)
        assertEquals(RequestKind.PERMANENT_DELETE, plan.kind)
        assertEquals(2, plan.requestPaths.size)
        assertTrue(plan.needsSystemRequest)
        assertFalse(plan.hasDirectFileWork)
    }

    @Test
    fun `permanent delete separates the unindexed files from the request`() {
        val plan = DeleteRequestPolicy.plan(indexed + unindexed, DeleteMode.PERMANENT, sdkInt = 34)
        assertEquals(RequestKind.PERMANENT_DELETE, plan.kind)
        assertEquals(
            listOf(
                "/storage/emulated/0/DCIM/Camera/IMG_1.jpg",
                "/storage/emulated/0/DCIM/Camera/IMG_2.jpg"
            ),
            plan.requestPaths
        )
        assertEquals(listOf("/sdcard/DCIM/Camera/local_only.jpg"), plan.directFilePaths)
        assertTrue(plan.hasDirectFileWork)
    }

    @Test
    fun `a purely unindexed permanent batch raises no request at all`() {
        // Both request builders reject a batch with no media item, so a dialog here could only fail;
        // the file path is the whole plan.
        val plan = DeleteRequestPolicy.plan(unindexed, DeleteMode.PERMANENT, sdkInt = 34)
        assertEquals(RequestKind.NONE, plan.kind)
        assertTrue(plan.requestPaths.isEmpty())
        assertFalse(plan.needsSystemRequest)
        assertEquals(listOf("/sdcard/DCIM/Camera/local_only.jpg"), plan.directFilePaths)
    }

    @Test
    fun `API 29 permanent delete has no request and takes the file path`() {
        val plan = DeleteRequestPolicy.plan(indexed, DeleteMode.PERMANENT, sdkInt = 29)
        assertEquals(RequestKind.NONE, plan.kind)
        assertFalse(plan.needsSystemRequest)
        assertEquals(2, plan.directFilePaths.size)
        // The API 29 branch still needs to know the items; they are listed as direct file work here
        // because the pipeline resolves their URIs itself for the resolver-delete branch.
        assertTrue(plan.allPaths.containsAll(indexed.map { it.path }))
    }

    @Test
    fun `API 30 is the first level with a permanent delete request`() {
        assertEquals(RequestKind.PERMANENT_DELETE, DeleteRequestPolicy.plan(indexed, DeleteMode.PERMANENT, 30).kind)
        assertEquals(RequestKind.NONE, DeleteRequestPolicy.plan(indexed, DeleteMode.PERMANENT, 30 - 1).kind)
    }

    // ---------------------------------------------------------- system trash plan

    @Test
    fun `system trash on Android 11 uses the trash request`() {
        val plan = DeleteRequestPolicy.plan(indexed, DeleteMode.SYSTEM_TRASH, sdkInt = 34)
        assertEquals(RequestKind.SYSTEM_TRASH, plan.kind)
        assertEquals(2, plan.requestPaths.size)
        assertTrue(plan.needsSystemRequest)
    }

    @Test
    fun `system trash separates unindexed files instead of failing the batch`() {
        val plan = DeleteRequestPolicy.plan(indexed + unindexed, DeleteMode.SYSTEM_TRASH, sdkInt = 34)
        assertEquals(RequestKind.SYSTEM_TRASH, plan.kind)
        assertEquals(2, plan.requestPaths.size)
        assertEquals(1, plan.directFilePaths.size)
        // The indexed ones still go to the bin; the unindexed one must not be silently dropped.
        assertTrue(plan.allPaths.contains("/sdcard/DCIM/Camera/local_only.jpg"))
    }

    @Test
    fun `a purely unindexed system trash batch raises no request`() {
        val plan = DeleteRequestPolicy.plan(unindexed, DeleteMode.SYSTEM_TRASH, sdkInt = 34)
        assertEquals(RequestKind.NONE, plan.kind)
        assertFalse(plan.needsSystemRequest)
        assertEquals(listOf("/sdcard/DCIM/Camera/local_only.jpg"), plan.directFilePaths)
    }

    @Test
    fun `API 29 system trash cannot raise a request`() {
        val plan = DeleteRequestPolicy.plan(indexed, DeleteMode.SYSTEM_TRASH, sdkInt = 29)
        assertEquals(RequestKind.NONE, plan.kind)
        // API 29 normalises SYSTEM_TRASH to the app bin before it reaches this policy, so the paths
        // are reported as file-level work.
        assertEquals(2, plan.directFilePaths.size)
    }

    // --------------------------------------------------------------- app trash plan

    @Test
    fun `app trash never raises a request on any API level`() {
        listOf(29, 30, 34).forEach { sdk ->
            val plan = DeleteRequestPolicy.plan(indexed + unindexed, DeleteMode.APP_TRASH, sdk)
            assertEquals("sdk $sdk", RequestKind.NONE, plan.kind)
            assertFalse("sdk $sdk", plan.needsSystemRequest)
            assertEquals("sdk $sdk", 3, plan.directFilePaths.size)
        }
    }

    // -------------------------------------------------------------------- edge cases

    @Test
    fun `an empty batch plans nothing`() {
        DeleteMode.entries.forEach { mode ->
            val plan = DeleteRequestPolicy.plan(emptyList(), mode, sdkInt = 34)
            assertEquals(RequestKind.NONE, plan.kind)
            assertTrue(plan.isEmpty)
            assertFalse(plan.needsSystemRequest)
        }
    }

    @Test
    fun `blank and duplicate paths are collapsed`() {
        val plan = DeleteRequestPolicy.plan(
            listOf(
                candidate("/a/1.jpg", isIndexed = true),
                candidate("  /a/1.jpg  ", isIndexed = true),
                candidate("", isIndexed = true),
                candidate("   ", isIndexed = false)
            ),
            DeleteMode.PERMANENT,
            sdkInt = 34
        )
        assertEquals(listOf("/a/1.jpg"), plan.requestPaths)
        assertTrue(plan.directFilePaths.isEmpty())
    }

    @Test
    fun `allPaths covers both halves without duplicates`() {
        val plan = DeleteRequestPolicy.plan(indexed + unindexed, DeleteMode.PERMANENT, sdkInt = 34)
        assertEquals(3, plan.allPaths.size)
        assertEquals(plan.allPaths.size, plan.allPaths.distinct().size)
    }

    // ----------------------------------------------------------- effective mode

    @Test
    fun `system trash degrades to the app bin on API 29`() {
        assertEquals(DeleteMode.APP_TRASH, DeleteRequestPolicy.effectiveModeOn(DeleteMode.SYSTEM_TRASH, 29))
        assertEquals(DeleteMode.SYSTEM_TRASH, DeleteRequestPolicy.effectiveModeOn(DeleteMode.SYSTEM_TRASH, 30))
    }

    @Test
    fun `permanent delete is never rewritten by the API normalisation`() {
        // Unlike SYSTEM_TRASH, a permanent delete *can* be executed on API 29 (file system only), so
        // silently turning it into an app-bin move would change what the user asked for.
        assertEquals(DeleteMode.PERMANENT, DeleteRequestPolicy.effectiveModeOn(DeleteMode.PERMANENT, 29))
        assertEquals(DeleteMode.PERMANENT, DeleteRequestPolicy.effectiveModeOn(DeleteMode.PERMANENT, 34))
    }

    @Test
    fun `app trash is left alone on every API level`() {
        listOf(29, 30, 34).forEach { sdk ->
            assertEquals(DeleteMode.APP_TRASH, DeleteRequestPolicy.effectiveModeOn(DeleteMode.APP_TRASH, sdk))
        }
    }

    @Test
    fun `requestKindFor maps each mode to exactly one builder`() {
        assertEquals(RequestKind.NONE, DeleteRequestPolicy.requestKindFor(DeleteMode.APP_TRASH, 34))
        assertEquals(RequestKind.SYSTEM_TRASH, DeleteRequestPolicy.requestKindFor(DeleteMode.SYSTEM_TRASH, 34))
        assertEquals(RequestKind.PERMANENT_DELETE, DeleteRequestPolicy.requestKindFor(DeleteMode.PERMANENT, 34))
    }

    @Test
    fun `requestKindFor refuses below Android 11 for every mode`() {
        DeleteMode.entries.forEach { mode ->
            assertEquals("mode $mode", RequestKind.NONE, DeleteRequestPolicy.requestKindFor(mode, 29))
        }
    }
}
