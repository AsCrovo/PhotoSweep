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

/**
 * Encodes the album/folder path list of a task into the single TEXT column
 * `organization_tasks.bucketPathsJson`.
 *
 * A tiny hand-rolled JSON array is used instead of pulling in a serialization
 * library: the payload is a flat list of strings, and decoding is written to be
 * forgiving (a truncated or legacy value yields an empty list rather than an
 * exception, because a broken task row must never crash the task list).
 */
object TaskBucketPathsCodec {

    fun encode(paths: List<String>): String {
        if (paths.isEmpty()) return "[]"
        return paths.joinToString(separator = ",", prefix = "[", postfix = "]") { escape(it) }
    }

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val trimmed = raw.trim()
        if (!trimmed.startsWith("[")) {
            // Legacy / hand-edited value: fall back to the plain separator format.
            return trimmed.split(LEGACY_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        }
        val body = trimmed.removePrefix("[").removeSuffix("]")
        if (body.isBlank()) return emptyList()

        val out = mutableListOf<String>()
        val current = StringBuilder()
        var inString = false
        var escaped = false

        for (ch in body) {
            when {
                escaped -> {
                    current.append(
                        when (ch) {
                            'n' -> '\n'
                            't' -> '\t'
                            'r' -> '\r'
                            else -> ch
                        }
                    )
                    escaped = false
                }

                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                ch == ',' && !inString -> {
                    if (current.isNotEmpty()) out.add(current.toString())
                    current.clear()
                }

                inString -> current.append(ch)
                ch.isWhitespace() -> Unit
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    private const val LEGACY_SEPARATOR = "|||---|||"

    private fun escape(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
