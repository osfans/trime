/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit

object CrashReport {
    const val EXTRA_STACK_TRACE = "crash_stack_trace"
    const val EXTRA_PID = "crash_pid"
    const val GITHUB_ISSUE_URL = "https://github.com/osfans/trime/issues"
    const val NOTIFICATION_ID = 2337
    private const val MAX_STACKTRACE_SIZE = 128_000
    private const val PENDING_PREFS = "crash_report_pending"
    private const val KEY_STACK_TRACE = "stack_trace"
    private const val KEY_PID = "pid"

    data class Pending(
        val stackTrace: String,
        val pid: Int?,
    )

    fun truncate(stackTrace: String?): String {
        val trace = stackTrace.orEmpty()
        return if (trace.length > MAX_STACKTRACE_SIZE) {
            trace.take(MAX_STACKTRACE_SIZE) + "<truncated>"
        } else {
            trace
        }
    }

    fun createIntent(
        context: Context,
        stackTrace: String,
        pid: Int?,
    ): Intent = Intent(context, CrashReportActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        putExtra(EXTRA_STACK_TRACE, truncate(stackTrace))
        pid?.takeIf { it > 0 }?.let { putExtra(EXTRA_PID, it) }
    }

    fun deliver(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        val trace = truncate(stackTrace)
        savePending(context, trace, pid)
        val foreground = isAppInForeground()
        if (!foreground) {
            CrashNotification.show(context, trace, pid)
        }
        try {
            context.startActivity(createIntent(context, trace, pid))
        } catch (e: Exception) {
            Log.w("CrashReport", "Failed to show crash report activity", e)
            if (foreground) {
                CrashNotification.show(context, trace, pid)
            }
        }
    }

    private fun isAppInForeground(): Boolean = try {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance in 1..ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    } catch (_: Exception) {
        false
    }

    fun savePending(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        try {
            val prefs = pendingPrefs(context)
            prefs.edit(commit = true) {
                putString(KEY_STACK_TRACE, truncate(stackTrace))
                putInt(KEY_PID, pid)
            }
        } catch (_: Exception) {
            // Crash reporting must never throw.
        }
    }

    fun loadPending(context: Context): Pending? {
        return try {
            val prefs = pendingPrefs(context)
            val stackTrace = prefs.getString(KEY_STACK_TRACE, null)?.takeIf { it.isNotEmpty() } ?: return null
            val pid = prefs.getInt(KEY_PID, -1).takeIf { it > 0 }
            Pending(stackTrace, pid)
        } catch (_: Exception) {
            null
        }
    }

    fun clearPending(context: Context) {
        try {
            pendingPrefs(context).edit(commit = true) { clear() }
        } catch (_: Exception) {
            // Crash reporting must never throw.
        }
    }

    private fun pendingPrefs(context: Context) = context
        .createDeviceProtectedStorageContext()
        .getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
}
