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

package com.cleansweep.domain.trace

import java.util.Locale

/**
 * The wire contract between this app and *ACG Image Tracer* (`com.ascrovo.acgtracer`).
 *
 * The two apps stay completely independent: no shared module, no shared dependency, no GPL
 * code crossing the boundary - only a standard `ACTION_SEND` intent with well-known extras.
 * That keeps PhotoSweep 100% offline (it never asks for `INTERNET`) while still allowing a
 * one-tap "organise this photo, then trace where it came from" flow.
 *
 * Everything in this file is plain string handling on purpose: no `Intent`, no `Uri`, no
 * `Context`. The tricky parts - which media may be traced, what the receiving app is told, how a
 * file name is cleaned before it travels - are therefore covered by fast JVM unit tests, and the
 * Android plumbing lives in [AcgTraceIntentFactory].
 */
object AcgTraceIntentContract {

    /** Package of the receiving app. Also has to be listed in the manifest `<queries>` block. */
    const val TARGET_PACKAGE = "com.ascrovo.acgtracer"

    /** Value of [android.content.Intent.ACTION_SEND], repeated here so unit tests stay Android-free. */
    const val ACTION_SEND = "android.intent.action.SEND"

    /**
     * Carries the photo's real file name (for example `151703767_p0.png`).
     *
     * A `FileProvider` / MediaStore URI does not reliably preserve it, and the tracer's
     * filename parser turns that name into an instant local hit, so it travels as its own extra.
     */
    const val EXTRA_ORIGINAL_FILENAME = "com.ascrovo.acgtracer.EXTRA_ORIGINAL_FILENAME"

    /** Identifies the app that started the trace, so the tracer can offer a way back. */
    const val EXTRA_SOURCE_APP = "com.ascrovo.acgtracer.EXTRA_SOURCE_APP"

    /** The value sent in [EXTRA_SOURCE_APP]. */
    const val SOURCE_APP_VALUE = "com.photosweep"

    /** [android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION]; repeated for the unit tests. */
    const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001

    /** Fallback MIME type when the media row cannot name one. */
    const val IMAGE_WILDCARD = "image/*"

    /** MediaStore placeholder that must never be sent as an intent type. */
    private const val UNKNOWN_MIME_TYPE = "application/octet-stream"

    /** Longest file name worth forwarding; a longer one is a broken DB row, not a real name. */
    private const val MAX_FILENAME_LENGTH = 255

    // ------------------------------------------------------------------ planning

    /** Everything needed to materialise the intent, minus the Android types. */
    data class Spec(
        val mimeType: String,
        val streamUri: String,
        val clipLabel: String,
        val originalFilename: String
    )

    /** Outcome of [planTrace]; [Ready] is the only one that can actually be launched. */
    sealed interface Plan {
        data class Ready(val spec: Spec) : Plan
        data object NotAnImage : Plan
        data object MissingShareUri : Plan
    }

    /** Why a [Plan] could not be handed to the tracer, for the toast shown to the user. */
    enum class Failure {
        NOT_AN_IMAGE,
        MISSING_URI,
        TARGET_NOT_INSTALLED
    }

    /**
     * True for media the tracer can work with.
     *
     * Videos are out: image trace engines index still pictures, so sending a video would only
     * waste the user's time and the tracer's bandwidth. Anything that is not a video and does not
     * declare a non-image type counts as a photo - MediaStore reports `application/octet-stream`
     * for perfectly good photos, and refusing those would hide the button for no reason.
     */
    fun isTraceableImage(isVideo: Boolean, mimeType: String?): Boolean {
        if (isVideo) return false
        val type = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (type.isEmpty()) return true
        if (type == UNKNOWN_MIME_TYPE) return true
        val slash = type.indexOf('/')
        if (slash <= 0) return true
        return type.startsWith("image/")
    }

    /**
     * The file name to send, or `null` when nothing safe survives.
     *
     * The receiver writes this value into its own cache, so a name carrying `../` and a directory
     * separator could otherwise be used to place a file outside it. Only the last path segment is
     * kept, path separators and `..` are stripped, and a value that is empty afterwards is
     * rejected - the tracer then falls back to the `ContentResolver` display name it already
     * trusts.
     */
    fun sanitizeOriginalFilename(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lastSegment = trimmed
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[\r\n\t\u0000]+"""), "")
            .replace("..", "")
            .trim()
        if (lastSegment.isEmpty()) return null
        if (lastSegment == ".") return null
        return lastSegment.take(MAX_FILENAME_LENGTH)
    }

    /**
     * Builds the plan for handing [streamUri] over to the tracer.
     *
     * Returns a sealed result rather than throwing, because the caller has to show a different
     * message for "this is a video" and "this photo has no shareable URI".
     */
    fun planTrace(
        displayName: String?,
        streamUri: String?,
        mimeType: String?,
        isVideo: Boolean
    ): Plan {
        if (!isTraceableImage(isVideo, mimeType)) return Plan.NotAnImage

        val uri = streamUri?.trim().orEmpty()
        if (uri.isEmpty()) return Plan.MissingShareUri

        val type = mimeType?.trim()?.takeIf { isUsableMimeType(it) } ?: IMAGE_WILDCARD
        // The clip label is what some receivers show in their own UI; the sanitised file name is
        // the best available description of the picture.
        val label = sanitizeOriginalFilename(displayName) ?: uri.substringAfterLast('/')

        return Plan.Ready(
            Spec(
                mimeType = type.lowercase(Locale.ROOT),
                streamUri = uri,
                clipLabel = label,
                originalFilename = sanitizeOriginalFilename(displayName).orEmpty()
            )
        )
    }

    /**
     * The reason the user has to be told about, or `null` when the hand-off can go ahead.
     *
     * The install check is passed in as a boolean so the "tracer is not installed" path stays a
     * unit test instead of an emulator run: the caller resolves the intent through
     * `PackageManager` and hands the answer here.
     */
    fun failureFor(plan: Plan, targetResolvable: Boolean): Failure? = when (plan) {
        Plan.NotAnImage -> Failure.NOT_AN_IMAGE
        Plan.MissingShareUri -> Failure.MISSING_URI
        is Plan.Ready -> if (targetResolvable) null else Failure.TARGET_NOT_INSTALLED
    }

    /** Same rule as [com.cleansweep.domain.media.MediaShareUriResolver.isUsableMimeType]. */
    private fun isUsableMimeType(raw: String): Boolean {
        if (raw.isEmpty()) return false
        if (raw.equals(UNKNOWN_MIME_TYPE, ignoreCase = true)) return false
        val slash = raw.indexOf('/')
        return slash > 0 && slash != raw.length - 1
    }
}
