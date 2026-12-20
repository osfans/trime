/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime

import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Process
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.os.UserManagerCompat
import androidx.preference.PreferenceManager
import com.osfans.trime.crashreport.CrashNotification
import com.osfans.trime.crashreport.CrashReport
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.receiver.RimeIntentReceiver
import com.osfans.trime.util.isNightMode
import com.osfans.trime.worker.BackgroundSyncWork
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.acra.ACRA
import org.acra.ReportField
import org.acra.config.CoreConfigurationBuilder
import org.acra.data.StringFormat
import splitties.systemservices.userManager
import timber.log.Timber
import java.io.File
import kotlin.system.exitProcess
import androidx.work.Configuration as WorkConfiguration

/**
 * Custom Application class.
 * Application class will only be created once when the app run,
 * so you can init a "global" class here, whose methods serve other
 * classes everywhere.
 */
class TrimeApplication :
    Application(),
    WorkConfiguration.Provider {
    val coroutineScope = MainScope() + CoroutineName("TrimeApplication")

    /**
     * WorkManager is initialized on demand instead of via its default startup initializer,
     * which is removed in AndroidManifest.xml. The default initializer runs even in direct
     * boot mode, where WorkManager cannot be initialized, so initialization is deferred until
     * the first real use (see [startWorkManager]).
     */
    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder().build()

    private val rimeIntentReceiver = RimeIntentReceiver()

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_UNLOCKED) return
            if (!isDirectBootMode) return
            Timber.d("Device unlocked, app will exit now and restart to normal mode")
            CrashReport.loadPending(this@TrimeApplication)?.let { pending ->
                CrashNotification.show(this@TrimeApplication, pending.stackTrace, pending.pid)
            }
            RimeDaemon.getFirstConnectionOrNull()?.also {
                // try to shutdown rime gracefully
                RimeDaemon.stopRime()
            }
            exitProcess(0)
        }
    }

    private fun registerBroadcastReceiver() {
        val intentFilter =
            IntentFilter().apply {
                addAction(RimeIntentReceiver.ACTION_DEPLOY)
                addAction(RimeIntentReceiver.ACTION_SYNC_USER_DATA)
            }
        ContextCompat.registerReceiver(
            this,
            rimeIntentReceiver,
            intentFilter,
            PERMISSION_TEST_INPUT_METHOD,
            null,
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    var isDirectBootMode = false
        private set

    private var acraReady = false

    val directBootAwareContext: Context
        get() = if (isDirectBootMode) {
            createDeviceProtectedStorageContext()
        } else {
            applicationContext
        }

    val externalFilesDir: File
        get() = with(directBootAwareContext) {
            getExternalFilesDir(null) ?: filesDir
        }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        initACRA()
    }

    @SuppressLint("LogNotTimber") // Timber is not planted yet in attachBaseContext.
    private fun initACRA() {
        if (BuildConfig.DEBUG) return
        // ACRA needs credential-encrypted storage.
        if (!UserManagerCompat.isUserUnlocked(this)) return
        try {
            val config =
                CoreConfigurationBuilder()
                    .withBuildConfigClass(BuildConfig::class.java)
                    .withReportFormat(StringFormat.JSON)
                    .withReportContent(ReportField.STACK_TRACE)
                    .withAlsoReportToAndroidFramework(false)
                    .withSharedPreferencesName(ACRA_PREFS_NAME)
                    .build()
            ACRA.init(this, config, false)
            acraReady = ACRA.isInitialised
        } catch (e: Exception) {
            acraReady = false
            Log.w("TrimeApplication", "failed to initialize ACRA", e)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (ACRA.isACRASenderServiceProcess()) {
            // ACRA starts a second Application in its ':acra' process.
            return
        }
        if (!userManager.isUserUnlocked) {
            isDirectBootMode = true
            registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED))
        }
        val ctx = directBootAwareContext

        val acraHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            val crashTime = System.currentTimeMillis()
            val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(ctx)
            val lastCrashTimePrefKey = "last_crash_time"
            val lastCrashTime = sharedPrefs.getLong(lastCrashTimePrefKey, -1L)
            sharedPrefs.edit(commit = true) {
                putLong(lastCrashTimePrefKey, crashTime)
            }
            if (crashTime - lastCrashTime <= 10_000L) {
                // continuous crashes within 10 seconds, maybe in a crash loop. just bail
                exitProcess(10)
            }
            if (isDirectBootMode || !acraReady || acraHandler == null) {
                showLocalCrashReport(ctx, e)
            } else {
                acraHandler.uncaughtException(thread, e)
            }
            exitProcess(10)
        }
        instance = this
        try {
            if (BuildConfig.DEBUG) {
                Timber.plant(
                    object : Timber.DebugTree() {
                        override fun createStackElementTag(element: StackTraceElement): String = "${super.createStackElementTag(element)}|${element.fileName}:${element.lineNumber}"

                        override fun log(
                            priority: Int,
                            tag: String?,
                            message: String,
                            t: Throwable?,
                        ) {
                            super.log(
                                priority,
                                "[${Thread.currentThread().name}] ${tag?.substringBefore('|')}",
                                "${tag?.substringAfter('|')}] $message",
                                t,
                            )
                        }
                    },
                )
            } else {
                Timber.plant(
                    object : Timber.Tree() {
                        override fun log(
                            priority: Int,
                            tag: String?,
                            message: String,
                            t: Throwable?,
                        ) {
                            if (priority < Log.INFO) return
                            Log.println(priority, "[${Thread.currentThread().name}]", message)
                        }
                    },
                )
            }
            val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(ctx)

            Timber.d("isDirectBootMode=$isDirectBootMode")

            val appPrefs = AppPrefs.initDefault(sharedPreferences)
            // Apply the user's night mode before any Activity is created, so every
            // entry point (Main, Setup, Log, CrashReport) shares one theme source.
            applyAppNightMode(appPrefs.advanced.uiMode.getValue())
            // record last pid for crash logs
            appPrefs.internal.pid.apply {
                val currentPid = Process.myPid()
                lastPid = getValue()
                Timber.d("Last pid is $lastPid. Set it to current pid: $currentPid")
                setValue(currentPid)
            }
            ClipboardHelper.init(ctx)
            FavoriteHelper.init(ctx)
            if (!isDirectBootMode) {
                AppPrefs.defaultInstance().syncToDeviceEncryptedStorage()
                ThemeManager.syncToDeviceEncryptedStorage()
            }
            registerBroadcastReceiver()
            startWorkManager()
        } catch (e: Exception) {
            e.fillInStackTrace()
            return
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            ColorManager.onSystemNightModeChange(newConfig.isNightMode())
        } catch (e: Exception) {
            Timber.w(e, "Something wrong on configuration changed")
        }
    }

    @SuppressLint("LogNotTimber")
    private fun showLocalCrashReport(
        context: Context,
        e: Throwable,
    ) {
        Log.e("TrimeApplication", "Uncaught exception", e)
        CrashReport.deliver(context, e.stackTraceToString(), Process.myPid())
    }

    private fun startWorkManager() {
        if (isDirectBootMode) return
        coroutineScope.launch {
            BackgroundSyncWork.start(directBootAwareContext)
        }
    }

    companion object {
        private var instance: TrimeApplication? = null
        private var lastPid: Int? = null

        fun getInstance() = instance ?: throw IllegalStateException("Trime application is not created!")

        fun getLastPid() = lastPid

        fun applyAppNightMode(mode: AppPrefs.Advanced.UiMode) {
            AppCompatDelegate.setDefaultNightMode(
                when (mode) {
                    AppPrefs.Advanced.UiMode.AUTO -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    AppPrefs.Advanced.UiMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                    AppPrefs.Advanced.UiMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                },
            )
        }

        /**
         * This permission is requested by com.android.shell, makes it possible to start
         * deploy from `adb shell am` command:
         * ```sh
         * adb shell am broadcast -a com.osfans.trime.action.DEPLOY
         * ```
         * https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-7.0.0_r1/packages/Shell/AndroidManifest.xml#67
         *
         * other candidate: android.permission.TEST_INPUT_METHOD requires Android 14
         * https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/packages/Shell/AndroidManifest.xml#628
         */
        const val PERMISSION_TEST_INPUT_METHOD = "android.permission.READ_INPUT_STATE"
        private const val ACRA_PREFS_NAME = "acra_crash_report"
    }
}
