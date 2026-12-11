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

/**
 * Text codec and API-aware default for the persisted [DeleteMode].
 *
 * The move path learned this lesson first (see [MoveModeCodec]): the default has to live in exactly
 * one place, because a default that is spelled out again in a ViewModel's `stateIn` initial value
 * silently disagrees with the repository the moment somebody changes their mind.
 *
 * ## Why the default depends on the API level
 *
 * `APP_TRASH` moves the bytes into a hidden `.PhotoSweepTrash/` folder with a plain `renameTo`. To a
 * cloud-synced album (Xiaomi / HyperOS Gallery, Google Photos camera upload) that is
 * indistinguishable from "the local file was lost", so the sync engine pulls the photo back down:
 * the user deletes a photo and finds it in the album again a minute later. That is the very bug this
 * whole change set exists for.
 *
 * `SYSTEM_TRASH` hands the batch to `MediaStore.createTrashRequest`, so MediaProvider itself moves
 * the row into the platform recycle bin. The sync engine sees a normal deletion and does not
 * restore anything. That is the only mode that is safe on a cloud-synced folder, which is why it is
 * the default from Android 11 on - the first release that has the API.
 *
 * API 29 has no `createTrashRequest`, so the safe default there stays `APP_TRASH`. Note that
 * `PERMANENT` is *not* the API 29 default even though it also avoids the app bin: below Android 11
 * it can only delete through `ContentResolver.delete`/`File.delete`, which needs no dialog and is
 * unrecoverable, so it must stay an explicit choice.
 */
object DeleteModeCodec {

    /** API level of Android 11, the first release with `createTrashRequest`/`createDeleteRequest`. */
    const val ANDROID_11: Int = 30

    /**
     * The mode a fresh install uses on [sdkInt].
     *
     * `SYSTEM_TRASH` on Android 11+ (cloud-safe, recoverable), `APP_TRASH` on API 29 (no system bin).
     */
    fun defaultModeFor(sdkInt: Int): DeleteMode =
        if (sdkInt >= ANDROID_11) DeleteMode.SYSTEM_TRASH else DeleteMode.APP_TRASH

    /** The default for a platform that is allowed to hand deletes to the system recycle bin. */
    val platformDefaultMode: DeleteMode get() = DeleteMode.SYSTEM_TRASH

    /** Serialises [mode] for storage. */
    fun encode(mode: DeleteMode): String = mode.name

    /**
     * Reads a stored value back.
     *
     * A missing value means "the user never chose", so the API-aware default applies. An unknown
     * value (renamed constant, hand-edited preferences file, downgrade) resolves to the same default
     * instead of throwing inside the settings screen or the swiper pipeline; matching is
     * case-insensitive so an older build that wrote different casing still loads.
     *
     * A value the user really did pick - including `APP_TRASH` on Android 11+ - is returned as it is:
     * the point of changing the default is not to override a deliberate choice.
     */
    fun decode(rawValue: String?, sdkInt: Int): DeleteMode {
        val name = rawValue?.trim().orEmpty()
        if (name.isEmpty()) return defaultModeFor(sdkInt)
        return DeleteMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: defaultModeFor(sdkInt)
    }
}
