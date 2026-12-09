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

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log

/**
 * Answers "can the tracer take this intent right now?".
 *
 * On Android 11+ a package is invisible to `getPackageInfo` / `queryIntentActivities` unless it is
 * declared in the manifest `<queries>` block, so this deliberately checks the *intent* rather than
 * only the package name: what matters is whether an activity would actually be started, and an
 * installed-but-not-exported receiver is just as useless as a missing one.
 *
 * Does not throw: a `PackageManager` that is briefly unavailable during boot must not crash the
 * swiper, it should simply make the button report "not installed".
 */
object AcgTraceTargetResolver {

    private const val logTag = "AcgTraceTargetResolver"

    fun isTracerAvailable(
        context: Context,
        spec: AcgTraceIntentContract.Spec
    ): Boolean = runCatching {
        val intent = AcgTraceIntentFactory.buildSendIntent(spec)
        val candidates = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        candidates.any { it.activityInfo?.packageName == AcgTraceIntentContract.TARGET_PACKAGE }
    }.onFailure { error ->
        Log.w(logTag, "Could not resolve ${AcgTraceIntentContract.TARGET_PACKAGE}", error)
    }.getOrDefault(false)
}
