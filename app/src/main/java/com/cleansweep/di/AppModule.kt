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

package com.cleansweep.di

import android.content.Context
import android.os.Build
import androidx.work.WorkManager
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.cleansweep.domain.bus.FileModificationEventBus
import com.cleansweep.util.ProactiveIndexer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    // Define a custom qualifier for the application-wide coroutine scope
    @Retention(AnnotationRetention.BINARY)
    @Qualifier
    annotation class ApplicationScope

    // Qualifier for the GIF ImageLoader ---
    @Retention(AnnotationRetention.BINARY)
    @Qualifier
    annotation class GifImageLoader

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope {
        // Use SupervisorJob so that if one coroutine fails, it doesn't cancel the whole scope
        return CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @Provides
    @Singleton
    fun provideImageLoader(@ApplicationContext context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(coil.decode.VideoFrameDecoder.Factory())
                add(ImageDecoderDecoder.Factory())
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(context)
                    // Single shared memory cache (25% of available heap) across all screens
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(512L * 1024 * 1024) // 512MB
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .build()
    }

    // Reuses the single shared ImageLoader (which already includes ImageDecoderDecoder)
    // so animated GIFs do not allocate a second memory/disk cache.
    @Provides
    @Singleton
    @GifImageLoader
    fun provideGifImageLoader(sharedImageLoader: ImageLoader): ImageLoader = sharedImageLoader

    @Provides
    @Singleton
    fun provideFileModificationEventBus(): FileModificationEventBus {
        return FileModificationEventBus()
    }

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
        return WorkManager.getInstance(context)
    }

    @Provides
    @Singleton
    fun provideProactiveIndexer(@ApplicationContext context: Context): ProactiveIndexer {
        return ProactiveIndexer(context)
    }
}
