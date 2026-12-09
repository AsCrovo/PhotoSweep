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

import java.util.Locale

/**
 * Turns the app's internal media URI into one another app can actually resolve.
 *
 * Every [com.cleansweep.data.model.MediaItem] built from MediaStore carries the *generic* files
 * collection URI `content://media/external/file/<id>`. That row exists in `MediaStore.Files`, but
 * gallery apps such as the MIUI / HyperOS Gallery only look up their own table: handed a `files`
 * URI they cannot find the row, fall back to "some image of the album", and the user sees a
 * completely different picture than the one they asked to open.
 *
 * The fix is to hand out the concrete collection URI instead -
 * `content://media/external/images/media/<id>` for photos and
 * `content://media/external/video/media/<id>` for videos - together with a real MIME type, because
 * `getType()` on the generic collection frequently answers `null` or `application/octet-stream`.
 *
 * Everything here is pure string handling on purpose: no `android.net.Uri`, no `Context`, so the
 * tricky cases are covered by fast JVM unit tests instead of an emulator run.
 */
object MediaShareUriResolver {

    /** Placeholder MIME type MediaStore returns for rows it cannot classify; never share it. */
    const val UNKNOWN_MIME_TYPE = "application/octet-stream"

    /** Authority of every MediaStore URI. */
    const val MEDIA_AUTHORITY = "media"

    /** Collection path segment of the generic table, the one galleries cannot resolve. */
    const val FILES_COLLECTION = "file"

    /** Collection path segment of the photo table. */
    const val IMAGES_COLLECTION = "images"

    /** Collection path segment of the video table. */
    const val VIDEO_COLLECTION = "video"

    /** Collection path segment that follows the collection name in a concrete media URI. */
    const val MEDIA_COLLECTION = "media"

    /** Volume used when the incoming URI does not name one. */
    const val DEFAULT_VOLUME = "external"

    private const val CONTENT_PREFIX = "content://"
    private const val FILE_PREFIX = "file://"

    private const val IMAGE_WILDCARD = "image/*"
    private const val VIDEO_WILDCARD = "video/*"

    /** Volume, collection and row id parsed out of one `content://media/...` URI. */
    data class MediaUriParts(
        val volume: String,
        val collection: String,
        val id: Long
    ) {
        /** True for `content://media/<volume>/file/<id>`, the URI galleries mishandle. */
        val isGenericFileCollection: Boolean get() = collection == FILES_COLLECTION

        /** True for `content://media/<volume>/images/media/<id>` and its video twin. */
        val isConcreteMediaCollection: Boolean
            get() = collection == IMAGES_COLLECTION || collection == VIDEO_COLLECTION
    }

    // ------------------------------------------------------------------ parsing

    /**
     * Splits a `content://media/...` URI into volume, collection and id.
     *
     * Both shapes the app can meet are understood:
     * `content://media/external/file/<id>` (generic) and
     * `content://media/external/images/media/<id>` (concrete, already fine). Query parameters and
     * fragments are ignored, and a missing or non-numeric id yields `null` rather than a bogus
     * `0L` that would silently open the wrong row.
     */
    fun parseMediaUri(rawUri: String?): MediaUriParts? {
        val trimmed = rawUri?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith(CONTENT_PREFIX, ignoreCase = true)) return null

        val withoutTail = trimmed.substringBefore('?').substringBefore('#')
        val segments = withoutTail.substringAfter("://", "")
            .split('/')
            .filter { it.isNotEmpty() }
        if (segments.size < 4) return null
        if (!segments[0].equals(MEDIA_AUTHORITY, ignoreCase = true)) return null

        val volume = segments[1]
        val collection = segments[2].lowercase(Locale.ROOT)
        // Generic table: [media, volume, file, id]. Concrete table: [media, volume, images, media, id].
        val idSegment = when {
            collection == FILES_COLLECTION && segments.size >= 4 -> segments[3]
            (collection == IMAGES_COLLECTION || collection == VIDEO_COLLECTION) && segments.size >= 5 -> segments[4]
            else -> return null
        }
        val id = idSegment.toLongOrNull() ?: return null
        if (id < 0L) return null
        return MediaUriParts(volume = volume, collection = collection, id = id)
    }

    /** True when [rawUri] points at the generic `files` table. */
    fun isGenericFileUri(rawUri: String?): Boolean = parseMediaUri(rawUri)?.isGenericFileCollection == true

    /** True when [rawUri] already points at the photo or video table. */
    fun isConcreteMediaUri(rawUri: String?): Boolean = parseMediaUri(rawUri)?.isConcreteMediaCollection == true

    /** Row id inside MediaStore, or `null` when [rawUri] is not a MediaStore URI. */
    fun mediaRowId(rawUri: String?): Long? = parseMediaUri(rawUri)?.id

    /** Volume named by [rawUri] (`external`, `external_primary`, a UUID volume, ...). */
    fun mediaVolume(rawUri: String?): String? = parseMediaUri(rawUri)?.volume

    // ------------------------------------------------------------------ building

    /** Collection segment for a media kind: `images` for photos, `video` for videos. */
    fun collectionFor(isVideo: Boolean): String = if (isVideo) VIDEO_COLLECTION else IMAGES_COLLECTION

    /** `content://media/<volume>/<images|video>/media/<id>`. */
    fun concreteMediaUri(volume: String?, isVideo: Boolean, id: Long): String {
        val safeVolume = volume?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_VOLUME
        return "$CONTENT_PREFIX$MEDIA_AUTHORITY/$safeVolume/${collectionFor(isVideo)}/$MEDIA_COLLECTION/$id"
    }

    /**
     * The URI to hand to another app, or `null` when nothing shareable can be derived.
     *
     * - generic `files` URI -> the concrete `images/media` or `video/media` URI for the same id;
     * - concrete `images/media` / `video/media` URI -> untouched, it already works;
     * - anything else (`file://`, a SAF tree URI, ...) -> `null`, the caller has to fall back to a
     *   FileProvider URI built from the absolute path.
     */
    fun resolveConcreteUri(rawUri: String?, isVideo: Boolean): String? {
        val trimmed = rawUri?.trim().orEmpty()
        val parts = parseMediaUri(trimmed) ?: return null
        return when {
            parts.isGenericFileCollection -> concreteMediaUri(parts.volume, isVideo, parts.id)
            parts.isConcreteMediaCollection -> trimmed
            else -> null
        }
    }

    // --------------------------------------------------------------- local path

    /**
     * Absolute file system path behind a `file://` URI, or behind a plain absolute path.
     *
     * Returns `null` for content URIs: what happens then is the caller's decision, because
     * resolving a MediaStore row back to a path needs a Context.
     */
    fun localFilePath(rawUri: String?): String? {
        val trimmed = rawUri?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith(FILE_PREFIX, ignoreCase = true)) {
            val path = trimmed.substringAfter("://", "")
            return path.takeIf { it.startsWith("/") }
        }
        // A bare path is accepted: MediaItem.id is the absolute path and some items are built from it.
        return trimmed.takeIf { it.startsWith("/") }
    }

    // -------------------------------------------------------------------- mime

    /**
     * True when [raw] may be handed to another app as-is.
     *
     * Blank values, the `application/octet-stream` placeholder and strings without a type/subtype
     * slash are all useless for an intent filter, so they count as "unknown".
     */
    fun isUsableMimeType(raw: String?): Boolean {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return false
        if (value.equals(UNKNOWN_MIME_TYPE, ignoreCase = true)) return false
        val slash = value.indexOf('/')
        if (slash <= 0 || slash == value.length - 1) return false
        return true
    }

    /**
     * Picks the MIME type for an outgoing intent.
     *
     * The item's declared type wins, then whatever the content resolver guessed, and only then the
     * image or video wildcard - never `null`, never `application/octet-stream`, both of which
     * make a gallery give up and show something unrelated.
     */
    fun normalizeMimeType(declared: String?, resolved: String?, isVideo: Boolean): String {
        if (isUsableMimeType(declared)) return declared!!.trim().lowercase(Locale.ROOT)
        if (isUsableMimeType(resolved)) return resolved!!.trim().lowercase(Locale.ROOT)
        return if (isVideo) VIDEO_WILDCARD else IMAGE_WILDCARD
    }
}
