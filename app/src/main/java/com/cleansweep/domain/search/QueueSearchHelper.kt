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

package com.cleansweep.domain.search

import com.cleansweep.domain.media.MediaTimestampNormalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The slice of a queue entry the search, the date grouping and the jump sheet need.
 *
 * Deliberately narrow and Android free so everything in [QueueSearchHelper] runs on a plain JVM
 * (see `QueueSearchHelperTest`). `MediaItem` implements it, so the swiper can hand its queue over
 * without any wrapping.
 */
interface QueueSearchable {
    /** Absolute path of the media; also the stable identity inside a queue. */
    val queuePath: String

    /** File name as shown to the user, e.g. `IMG_20261207_1201.jpg`. */
    val queueFileName: String

    /** Album the media came from, i.e. the name of its parent directory. */
    val queueAlbumName: String

    /** Capture time in milliseconds, falling back to [queueDateModified] when missing. */
    val queueDateTaken: Long

    /** Last modification time in milliseconds. */
    val queueDateModified: Long
}

/**
 * One queue entry that passed a filter.
 *
 * [index] is the position in the *original* queue, which is what the swiper has to jump to; the
 * filtered list itself must never be used as a source of indices.
 */
data class QueueItemMatch<T : QueueSearchable>(val index: Int, val item: T)

/**
 * A date that appears at least once in the queue, in the order it first shows up.
 *
 * @param dateLabel the day formatted as `yyyy-MM-dd`.
 * @param firstIndex position of the first photo of that day in the queue.
 * @param count how many photos of the queue belong to that day.
 */
data class QueueDateBucket(val dateLabel: String, val firstIndex: Int, val count: Int)

/**
 * Pure helpers behind the phase 4 jump/search sheet: date grouping, queue filtering and the
 * 1-based page input the user types.
 *
 * Nothing in here touches Android, the database or the view model state, so every rule can be
 * verified by a unit test instead of by swiping on a device.
 */
object QueueSearchHelper {

    /** Label used for entries that carry no usable timestamp at all. */
    private const val UNKNOWN_DATE = ""

    /**
     * Capture time to display and group by: the real capture time when MediaStore has one,
     * otherwise the modification time, otherwise nothing (`0`).
     *
     * Both inputs go through [com.cleansweep.domain.media.MediaTimestampNormalizer] first: photo
     * providers are not consistent about the unit of `DATE_TAKEN`, and a value in the wrong unit
     * used to render a capture year somewhere in the year 5xxxx.
     */
    fun effectiveTimestamp(dateTaken: Long, dateModified: Long): Long {
        val modifiedMillis = MediaTimestampNormalizer.normalizeToMillis(dateModified)
        return MediaTimestampNormalizer.normalizeToMillis(dateTaken, modifiedMillis)
    }

    /** `yyyy-MM-dd` for [dateTaken]/[dateModified], or an empty string when there is no date. */
    fun dateLabel(dateTaken: Long, dateModified: Long): String {
        val millis = effectiveTimestamp(dateTaken, dateModified)
        if (millis <= 0L) return UNKNOWN_DATE
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }

    /** `yyyyMMdd`, the compact form users also type when searching. */
    fun compactDateLabel(dateTaken: Long, dateModified: Long): String {
        val millis = effectiveTimestamp(dateTaken, dateModified)
        if (millis <= 0L) return UNKNOWN_DATE
        val date: LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        return String.format(Locale.US, "%04d%02d%02d", date.year, date.monthValue, date.dayOfMonth)
    }

    /**
     * Groups the queue by day while keeping the queue order.
     *
     * Buckets appear in the order their day first occurs, so a queue sorted by date reads
     * `2026-12-07`, `2026-12-06`, … exactly like the photos do. Entries without a usable
     * timestamp never produce a bucket, because there is no day to jump to.
     */
    fun <T : QueueSearchable> extractDateBuckets(queue: List<T>): List<QueueDateBucket> {
        if (queue.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, QueueDateBucket>()
        queue.forEachIndexed { index, item ->
            val label = dateLabel(item.queueDateTaken, item.queueDateModified)
            if (label == UNKNOWN_DATE) return@forEachIndexed
            val existing = buckets[label]
            buckets[label] = if (existing == null) {
                QueueDateBucket(dateLabel = label, firstIndex = index, count = 1)
            } else {
                existing.copy(count = existing.count + 1)
            }
        }
        return buckets.values.toList()
    }

    /**
     * Filters the queue without losing track of where each photo sits in it.
     *
     * The [query] is matched case-insensitively against the file name, the album (parent
     * directory) name and both date spellings (`2026-12-07` and `20261207`), so typing `2026-12`
     * already narrows the list down to December. An empty query keeps everything, which lets the
     * sheet use the same call for "no search" and "search" states.
     *
     * @param selectedDate when not null/blank, only photos of exactly that `yyyy-MM-dd` day match.
     * @param onlyExternalNew when true, only photos flagged as added outside the app match.
     * @param newExternalPaths the paths the task currently flags as "NEW"; kept as a parameter so
     *        the rule stays testable and the helper never reaches into the view model.
     */
    fun <T : QueueSearchable> filterQueue(
        queue: List<T>,
        query: String = "",
        selectedDate: String? = null,
        onlyExternalNew: Boolean = false,
        newExternalPaths: Collection<String> = emptyList()
    ): List<QueueItemMatch<T>> {
        if (queue.isEmpty()) return emptyList()
        val needle = query.trim().lowercase(Locale.ROOT)
        val dateFilter = selectedDate?.trim()?.takeIf { it.isNotEmpty() }
        val external = newExternalPaths.toSet()

        val matches = ArrayList<QueueItemMatch<T>>(queue.size)
        queue.forEachIndexed { index, item ->
            if (onlyExternalNew && item.queuePath !in external) return@forEachIndexed

            val label = dateLabel(item.queueDateTaken, item.queueDateModified)
            if (dateFilter != null && !label.equals(dateFilter, ignoreCase = true)) {
                return@forEachIndexed
            }
            if (needle.isNotEmpty() && !matchesQuery(item, label, needle)) return@forEachIndexed
            matches += QueueItemMatch(index = index, item = item)
        }
        return matches
    }

    /** True when [needle] (already trimmed and lower-cased) occurs in one of the searchable texts. */
    private fun matchesQuery(item: QueueSearchable, dateLabel: String, needle: String): Boolean {
        if (item.queueFileName.lowercase(Locale.ROOT).contains(needle)) return true
        if (item.queueAlbumName.lowercase(Locale.ROOT).contains(needle)) return true
        if (dateLabel.isNotEmpty() && dateLabel.contains(needle)) return true
        val compact = compactDateLabel(item.queueDateTaken, item.queueDateModified)
        return compact.isNotEmpty() && compact.contains(needle)
    }

    /** Position of [mediaPath] inside [queue], or `-1` when it is not part of it (any more). */
    fun <T : QueueSearchable> indexOfPath(queue: List<T>, mediaPath: String): Int {
        if (queue.isEmpty() || mediaPath.isEmpty()) return -1
        return queue.indexOfFirst { it.queuePath == mediaPath }
    }

    /**
     * Turns the 1-based number the user typed into a 0-based queue index.
     *
     * Out-of-range input is clamped instead of rejected: `0` and negatives land on the first
     * photo, anything past the end lands on the last one, and an empty queue stays at `0` so no
     * caller ever has to guard the result.
     */
    fun clampTargetIndex(inputOneBased: Int, totalCount: Int): Int {
        if (totalCount <= 0) return 0
        return (inputOneBased - 1).coerceIn(0, totalCount - 1)
    }

    /** Progress shown above the queue, as a 0f..1f fraction, safe for an empty queue. */
    fun progressFraction(positionOneBased: Int, totalCount: Int): Float {
        if (totalCount <= 0) return 0f
        return (positionOneBased.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
    }
}
