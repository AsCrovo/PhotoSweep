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
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalRemovalFilterTest {

    private val deletedInApp = "/storage/emulated/0/DCIM/Camera/1.jpg"
    private val movedInApp = "/storage/emulated/0/DCIM/Camera/2.jpg"
    private val trashedPath = "/storage/emulated/0/DCIM/.PhotoSweepTrash/3.jpg"
    private val externallyGone = "/storage/emulated/0/DCIM/Camera/4.jpg"

    @Test
    fun `a photo the app deleted itself is silent`() {
        val vanished = listOf(deletedInApp)
        val trulyExternal = ExternalRemovalFilter.filterTrulyExternal(
            vanishedPaths = vanished,
            appRemovedPaths = listOf(deletedInApp),
            locallyDecidedPaths = emptyList(),
            trashedPaths = emptyList()
        )

        assertTrue(trulyExternal.isEmpty())
        assertEquals(
            vanished,
            ExternalRemovalFilter.filterSilentlyDropped(
                vanishedPaths = vanished,
                appRemovedPaths = listOf(deletedInApp),
                locallyDecidedPaths = emptyList(),
                trashedPaths = emptyList()
            )
        )
    }

    @Test
    fun `a photo the app moved to another album is silent`() {
        val trulyExternal = ExternalRemovalFilter.filterTrulyExternal(
            vanishedPaths = listOf(movedInApp),
            appRemovedPaths = emptyList(),
            locallyDecidedPaths = listOf(movedInApp),
            trashedPaths = emptyList()
        )

        assertTrue(trulyExternal.isEmpty())
    }

    @Test
    fun `a photo already in the app trash is silent`() {
        val trulyExternal = ExternalRemovalFilter.filterTrulyExternal(
            vanishedPaths = listOf(trashedPath),
            appRemovedPaths = emptyList(),
            locallyDecidedPaths = emptyList(),
            trashedPaths = listOf(trashedPath)
        )

        assertTrue(trulyExternal.isEmpty())
    }

    @Test
    fun `a photo another app removed still warns`() {
        val trulyExternal = ExternalRemovalFilter.filterTrulyExternal(
            vanishedPaths = listOf(externallyGone),
            appRemovedPaths = listOf(deletedInApp),
            locallyDecidedPaths = listOf(movedInApp),
            trashedPaths = listOf(trashedPath)
        )

        assertEquals(listOf(externallyGone), trulyExternal)
        assertTrue(
            ExternalRemovalFilter.filterSilentlyDropped(
                vanishedPaths = listOf(externallyGone),
                appRemovedPaths = listOf(deletedInApp),
                locallyDecidedPaths = listOf(movedInApp),
                trashedPaths = listOf(trashedPath)
            ).isEmpty()
        )
    }

    @Test
    fun `a mixed batch keeps only the genuinely external paths`() {
        val vanished = listOf(deletedInApp, movedInApp, trashedPath, externallyGone)

        assertEquals(
            listOf(externallyGone),
            ExternalRemovalFilter.filterTrulyExternal(
                vanishedPaths = vanished,
                appRemovedPaths = listOf(deletedInApp),
                locallyDecidedPaths = listOf(movedInApp),
                trashedPaths = listOf(trashedPath)
            )
        )
    }

    @Test
    fun `nothing vanished means nothing to report`() {
        assertTrue(
            ExternalRemovalFilter.filterTrulyExternal(
                vanishedPaths = emptyList(),
                appRemovedPaths = listOf(deletedInApp),
                locallyDecidedPaths = emptyList(),
                trashedPaths = emptyList()
            ).isEmpty()
        )
    }

    @Test
    fun `with no local record every vanished photo is external`() {
        assertEquals(
            listOf(deletedInApp, externallyGone),
            ExternalRemovalFilter.filterTrulyExternal(
                vanishedPaths = listOf(deletedInApp, externallyGone),
                appRemovedPaths = emptyList(),
                locallyDecidedPaths = emptyList(),
                trashedPaths = emptyList()
            )
        )
    }

    @Test
    fun `the two halves never overlap and cover the input`() {
        val vanished = listOf(deletedInApp, movedInApp, externallyGone)
        val external = ExternalRemovalFilter.filterTrulyExternal(
            vanished, listOf(deletedInApp), listOf(movedInApp), emptyList()
        )
        val silent = ExternalRemovalFilter.filterSilentlyDropped(
            vanished, listOf(deletedInApp), listOf(movedInApp), emptyList()
        )

        assertTrue(external.none { it in silent })
        assertEquals(vanished.toSet(), (external + silent).toSet())
    }

    @Test
    fun `a path inside the app trash folder is recognised as ours`() {
        assertTrue(ExternalRemovalFilter.isInAppTrashDirectory(trashedPath, ".PhotoSweepTrash"))
        assertFalse(ExternalRemovalFilter.isInAppTrashDirectory(deletedInApp, ".PhotoSweepTrash"))
        assertFalse(ExternalRemovalFilter.isInAppTrashDirectory(trashedPath, ""))
    }
}
