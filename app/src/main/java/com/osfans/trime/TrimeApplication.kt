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
            // The crash report activity is running in this process and will be killed
            // below. Re-post the pending report notification so it survives the restart.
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

    private var acraInitialized = false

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

    @SuppressLint("LogNotTimber") // Timber is not planted yet in attachBaseContext
    private fun initACRA() {
        // Debug builds keep Android's default uncaught exception handler.
        if (BuildConfig.DEBUG) return
        if (ACRA.isACRASenderServiceProcess()) return
        // ACRA's preferences and report files live in credential-encrypted storage.
        if (!UserManagerCompat.isUserUnlocked(this)) return
        try {
            val config =
                CoreConfigurationBuilder()
                    .withBuildConfigClass(BuildConfig::class.java)
                    .withReportFormat(StringFormat.JSON)
                    // Only the stack trace is used; avoid collecting/persisting logcat and
                    // other system data the user never shares.
                    .withReportContent(ReportField.STACK_TRACE)
                    .withAlsoReportToAndroidFramework(false)
                    .withSharedPreferencesName(ACRA_PREFS_NAME)
                    .build()
            // No deferred delivery is needed: the sender is fully local.
            ACRA.init(this, config, false)
            acraInitialized = ACRA.isInitialised && isAcraEnabledByPrefs()
        } catch (e: Exception) {
            acraInitialized = false
            // Timber is not planted yet at this point.
            Log.w("TrimeApplication", "failed to initialize ACRA", e)
        }
    }

    private fun isAcraEnabledByPrefs(): Boolean = try {
        val prefs = getSharedPreferences(ACRA_PREFS_NAME, Context.MODE_PRIVATE)
        val disabled = prefs.getBoolean("acra.disable", false)
        prefs.getBoolean("acra.enable", !disabled)
    } catch (_: Exception) {
        false
    }

    override fun onCreate() {
        super.onCreate()
        if (ACRA.isACRASenderServiceProcess()) {
            // ACRA declares AcraContentProvider in a separate ':acra' process, which
            // creates a second Application instance. Skip app initialization there.
            // Reports are delivered by the foreground sender in the crashing process.
            return
        }
        if (!userManager.isUserUnlocked) {
            isDirectBootMode = true
            registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED))
        }
        val ctx = directBootAwareContext

        if (!BuildConfig.DEBUG) {
            // ACRA installs its own uncaught exception handler in attachBaseContext.
            // Wrap it with the crash-loop guard instead of replacing it, so reports
            // are still collected while runaway restart loops are stopped.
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
                if (isDirectBootMode || !acraInitialized || acraHandler == null) {
                    // Show the report directly when ACRA is unavailable (direct boot,
                    // initialization failure, or disabled through preferences).
                    showLocalCrashReport(ctx, e)
                } else {
                    acraHandler.uncaughtException(thread, e)
                    // ACRA's ProcessFinisher normally terminates the process. Keep the
                    // exit below as a fallback if the handler ever returns.
                }
                exitProcess(10)
            }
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

    private fun showLocalCrashReport(
        context: Context,
        e: Throwable,
    ) {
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
