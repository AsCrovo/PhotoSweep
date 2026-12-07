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

package com.cleansweep.data.media

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Watches the MediaStore image + video collections and turns bursts of provider changes
 * into a single debounced "the album changed" tick.
 *
 * Every collector gets its own [ContentObserver] registration that is torn down in
 * [awaitClose], so a destroyed screen can never leak an observer into the resolver.
 *
 * The ticks are intentionally *hints*: consumers re-scan the album folders themselves,
 * so a missed notification only costs a refresh, never correctness.
 */
@Singleton
class MediaStoreChangeObserver @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Extra wake-up channel used by code paths that already know the library changed
     * (our own file operations, a manual refresh, an app resume) and want the same
     * downstream pipeline to run without waiting for the provider callback.
     */
    private val manualTicks = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** Emits once per debounced burst of MediaStore changes. */
    fun observe(): Flow<Unit> = merge(observeContentProvider(), manualTicks)
        .debounce(DEBOUNCE_MS)
        .conflate()
        .onEach { Log.d(logTag, "MediaStore change burst accepted.") }

    /** Fires a tick as if MediaStore had reported a change. */
    fun notifyChanged() {
        manualTicks.tryEmit(Unit)
    }

    private fun observeContentProvider(): Flow<Unit> = callbackFlow {
        val resolver: ContentResolver = context.applicationContext.contentResolver
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                trySend(Unit)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?, flags: Int) {
                trySend(Unit)
            }
        }

        var registered = false
        try {
            resolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            resolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            registered = true
            Log.d(logTag, "MediaStore content observer registered.")
        } catch (e: Exception) {
            Log.e(logTag, "Could not register MediaStore content observer.", e)
        }

        awaitClose {
            if (registered) {
                try {
                    resolver.unregisterContentObserver(observer)
                    Log.d(logTag, "MediaStore content observer unregistered.")
                } catch (e: Exception) {
                    Log.e(logTag, "Could not unregister MediaStore content observer.", e)
                }
            }
        }
    }

    companion object {
        private const val logTag = "MediaStoreChangeObserver"

        /** MediaStore often fires 3-5 callbacks for a single save; collapse them. */
        const val DEBOUNCE_MS = 600L
    }
}
