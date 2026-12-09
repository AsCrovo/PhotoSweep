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

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/**
 * Turns an [AcgTraceIntentContract.Spec] into the real, Android-level intent.
 *
 * Kept separate from the pure contract so the decision logic stays testable on the JVM; this file
 * is deliberately nothing but the four lines of plumbing that cannot be avoided.
 *
 * `setPackage` is what makes the hand-off direct: it skips the system share sheet and lands in the
 * tracer immediately, which is the whole point of a "one tap from the swiper" entry point.
 */
object AcgTraceIntentFactory {

    fun buildSendIntent(spec: AcgTraceIntentContract.Spec): Intent {
        val uri = Uri.parse(spec.streamUri)
        return Intent(AcgTraceIntentContract.ACTION_SEND).apply {
            setPackage(AcgTraceIntentContract.TARGET_PACKAGE)
            type = spec.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(AcgTraceIntentContract.EXTRA_ORIGINAL_FILENAME, spec.originalFilename)
            putExtra(AcgTraceIntentContract.EXTRA_SOURCE_APP, AcgTraceIntentContract.SOURCE_APP_VALUE)
            // The URI has to travel in clipData as well: several receivers only look there, and on
            // Android 10+ a bare FLAG_GRANT_READ_URI_PERMISSION then leaves them with a URI they
            // cannot open.
            clipData = ClipData.newRawUri(spec.clipLabel, uri)
            addFlags(AcgTraceIntentContract.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
