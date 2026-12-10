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

package com.cleansweep.domain.media

/**
 * Collision-free naming for every operation that writes a photo into a directory it does not own.
 *
 * `IMG_001.jpg` becomes `IMG_001 (1).jpg`, then `IMG_001 (2).jpg`, and so on. The in-app recycle
 * bin restore path and the file-level move path both need exactly this rule: a plain
 * `File.renameTo` into a directory that already holds a file with the same name silently
 * **overwrites** it on Linux, which is how a move used to destroy an unrelated photo.
 *
 * Nothing here touches the file system: the caller passes the set of names already present in the
 * destination directory, which keeps the rule testable on a plain JVM.
 */
object UniqueFileNamePolicy {

    /** Upper bound of numbered probes before falling back to a timestamp suffix. */
    const val MAX_NUMBERED_ATTEMPTS = 999

    /** Splits `IMG_001.jpg` into `IMG_001` and `.jpg`; a leading dot is part of the name. */
    fun splitNameAndExtension(displayName: String): Pair<String, String> {
        if (displayName.isBlank()) return "media" to ""
        val dot = displayName.lastIndexOf('.')
        // A leading dot (".nomedia") is part of the name, not an extension.
        if (dot <= 0 || dot == displayName.length - 1) return displayName to ""
        return displayName.substring(0, dot) to displayName.substring(dot)
    }

    /** Case-insensitive membership test, because Android storage is case-insensitive. */
    fun isTaken(takenNames: Set<String>, candidate: String): Boolean =
        takenNames.any { it.equals(candidate, ignoreCase = true) }

    /**
     * Returns a name that collides with nothing in [takenNames].
     *
     * @param displayName the preferred name; a blank one is replaced by [blankFallback].
     * @param takenNames every name already present in the destination directory.
     * @param blankFallback name used when [displayName] is blank.
     * @param exhaustedFallback name used when all [MAX_NUMBERED_ATTEMPTS] suffixes are taken; it is
     *   returned verbatim, so pass something that carries a timestamp.
     */
    fun resolveUniqueName(
        displayName: String,
        takenNames: Set<String>,
        blankFallback: String = "media",
        exhaustedFallback: String = "media"
    ): String {
        if (displayName.isBlank()) return blankFallback
        if (!isTaken(takenNames, displayName)) return displayName

        val (base, extension) = splitNameAndExtension(displayName)
        var counter = 1
        while (counter <= MAX_NUMBERED_ATTEMPTS) {
            val candidate = "$base ($counter)$extension"
            if (!isTaken(takenNames, candidate)) return candidate
            counter++
        }
        return exhaustedFallback
    }
}
