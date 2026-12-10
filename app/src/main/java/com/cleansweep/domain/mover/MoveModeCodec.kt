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

/**
 * Text codec for the persisted [MoveMode].
 *
 * DataStore only stores primitives, so the enum travels as its [Enum.name]. Two properties matter and
 * both are covered by unit tests:
 *
 *  - the value that is written is read back unchanged (a settings toggle that does not survive a
 *    restart is worse than no toggle), and
 *  - an unreadable value (a downgrade, a hand-edited preferences file, a renamed constant) never
 *    throws and never falls through to the noisy mode: it resolves to [defaultMode].
 *
 * This mirrors how every other preference in `PreferencesRepository` is decoded, but keeps the
 * default in one place so the settings screen, the swiper pipeline and the tests cannot disagree.
 */
object MoveModeCodec {

    /**
     * Mode used when nothing has been chosen yet.
     *
     * `MEDIA_STORE_ATOMIC` is the safe default: it is the only mode that cannot produce the
     * duplicate-copy cloud restore the user reported as a bug.
     */
    val defaultMode: MoveMode = MoveMode.MEDIA_STORE_ATOMIC

    /** Serialises [mode] for storage. */
    fun encode(mode: MoveMode): String = mode.name

    /**
     * Reads a stored value back.
     *
     * Returns [defaultMode] for `null`, blank or unknown input; matching is case-insensitive so a
     * value written by an older build with different casing still loads.
     */
    fun decode(rawValue: String?): MoveMode {
        val name = rawValue?.trim().orEmpty()
        if (name.isEmpty()) return defaultMode
        return MoveMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: defaultMode
    }
}
