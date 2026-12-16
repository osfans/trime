/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.sync.CloudBackup
import timber.log.Timber
import java.util.concurrent.TimeUnit

class BackgroundSyncWork(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result {
        try {
            Timber.i("Starting background sync ...")
            return doBackgroundSync()
        } catch (e: Exception) {
            Timber.e(e, "Background sync job failed.")
            return Result.retry()
        }
    }

    private suspend fun doBackgroundSync(): Result {
        if (!enable) {
            return Result.failure()
        }
        if (!UserDataManager.isStorageAvailable()) {
            Timber.w("Background sync skipped: storage not available")
            return Result.retry()
        }
        val rime = RimeDaemon.connect(javaClass.name)
        try {
            lastSyncStatus = rime.runOnReady { syncUserData() }
            lastSyncTime = System.currentTimeMillis()
            if (lastSyncStatus && cloudAutoBackup) {
                CloudBackup.backup(applicationContext)?.let { Timber.w("Cloud backup failed: %s", it) }
            }
            return if (lastSyncStatus) Result.success() else Result.retry()
        } finally {
            RimeDaemon.disconnect(javaClass.name)
        }
    }

    companion object {
        private const val PERIODIC_BACKGROUND_SYNC_KEY = "periodic_background_sync"

        private val prefs = AppPrefs.defaultInstance().profile
        private val enable by prefs.periodicBackgroundSync
        private val interval by prefs.periodicBackgroundSyncInterval
        private var lastSyncStatus by prefs.lastBackgroundSyncStatus
        private var lastSyncTime by prefs.lastBackgroundSyncTime
        private val cloudAutoBackup by AppPrefs.defaultInstance().cloud.autoBackup

        fun start(context: Context) {
            Timber.i("BackgroundSyncWork scheduled!")
            internalStart(context, ExistingPeriodicWorkPolicy.UPDATE)
        }

        fun forceStart(context: Context) {
            internalStart(context, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
        }

        private fun internalStart(
            context: Context,
            policy: ExistingPeriodicWorkPolicy,
        ) {
            // WorkManager is initialized on demand by TrimeApplication (a Configuration.Provider).
            // Calling WorkManager.initialize() here would throw if it is already initialized.
            val instance = WorkManager.getInstance(context)
            if (!enable) {
                instance.cancelUniqueWork(PERIODIC_BACKGROUND_SYNC_KEY)
                Timber.i("BackgroundSyncWork canceled!")
                return
            }
            val constraints =
                Constraints
                    .Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build()

            val workRequest =
                PeriodicWorkRequestBuilder<BackgroundSyncWork>(
                    interval.toLong(),
                    TimeUnit.MINUTES,
                    5,
                    TimeUnit.MINUTES,
                ).setConstraints(constraints)
                    .build()
            instance.enqueueUniquePeriodicWork(
                PERIODIC_BACKGROUND_SYNC_KEY,
                policy,
                workRequest,
            )
        }
    }
}
