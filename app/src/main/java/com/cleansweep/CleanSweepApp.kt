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

package com.cleansweep

import android.app.Application
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cleansweep.data.repository.TrashRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CleanSweepApp : Application(), ImageLoaderFactory {

    /** Reads and prunes the app trash; safe to touch off the main thread. */
    @Inject
    lateinit var trashRepository: TrashRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Expired photos and rows whose file vanished are swept on every cold start, so the bin
        // never grows past its 30-day promise even if the user never opens the trash screen.
        appScope.launch {
            runCatching { trashRepository.purgeExpiredAndOrphans() }
                .onSuccess { purged ->
                    if (purged > 0) Log.i("CleanSweepApp", "Purged $purged expired trash entries on startup")
                }
                .onFailure { Log.w("CleanSweepApp", "Startup trash purge failed", it) }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    // 25% of available memory for cache
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(512L * 1024 * 1024) // 512MB
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false) // Don't rely on network response headers for caching
            .allowRgb565(true) // Use RGB_565 for better memory usage
            .build()
    }
}
