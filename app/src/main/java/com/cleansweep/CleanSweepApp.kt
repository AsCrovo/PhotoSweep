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
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.cleansweep.data.repository.TrashRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

// WorkManager is initialised on demand (see the manifest), which is required so
// that HiltWorkerFactory can build @HiltWorker workers such as
// ProactiveIndexingWorker. Without this provider WorkManager falls back to its
// reflective factory and every worker fails with NoSuchMethodException.
@HiltAndroidApp
class CleanSweepApp : Application(), ImageLoaderFactory, Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    @Inject
    lateinit var sharedImageLoader: ImageLoader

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

    override fun newImageLoader(): ImageLoader = sharedImageLoader
}
