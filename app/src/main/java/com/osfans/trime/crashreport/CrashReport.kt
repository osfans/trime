/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.core.os.UserManagerCompat
import org.acra.file.ReportLocator

object CrashReport {
    const val EXTRA_STACK_TRACE = "crash_stack_trace"
    const val EXTRA_PID = "crash_pid"
    const val GITHUB_ISSUE_URL = "https://github.com/osfans/trime/issues"

    /** Stable id so a newer crash report replaces the previous notification. */
    const val NOTIFICATION_ID = 2337
    private const val PENDING_PREFS = "crash_report_pending"
    private const val KEY_STACK_TRACE = "stack_trace"
    private const val KEY_PID = "pid"

    data class Pending(
        val stackTrace: String,
        val pid: Int?,
    )

    fun truncate(stackTrace: String?): String = CrashReportFormatter.truncate(stackTrace)

    fun createIntent(
        context: Context,
        stackTrace: String,
        pid: Int?,
    ): Intent = Intent(context, CrashReportActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        putExtra(EXTRA_STACK_TRACE, stackTrace)
        pid?.takeIf { it > 0 }?.let { putExtra(EXTRA_PID, it) }
    }

    @SuppressLint("LogNotTimber")
    fun deliver(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        val trace = truncate(stackTrace)
        savePending(context, trace, pid)
        // Post the notification before attempting the activity: it survives the process
        // being killed and is the only reliable way to reopen the report when a background
        // activity start is blocked or the process dies before the activity is shown.
        CrashNotification.show(context, trace, pid)
        try {
            context.startActivity(createIntent(context, trace, pid))
        } catch (e: Exception) {
            Log.w("CrashReport", "Failed to show crash report activity", e)
        }
    }

    fun savePending(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        try {
            val unlocked = UserManagerCompat.isUserUnlocked(context)
            // Prefer credential-encrypted storage. Device-protected storage is only used
            // before the first unlock, where CE storage does not exist yet; it is not
            // encrypted at rest, so the exposure window is kept as short as possible.
            val target = if (unlocked) cePrefs(context) else dePrefs(context)
            val stale = if (unlocked) dePrefs(context) else cePrefs(context)
            target.edit(commit = true) {
                putString(KEY_STACK_TRACE, stackTrace)
                putInt(KEY_PID, pid)
            }
            try {
                stale.edit(commit = true) { clear() }
            } catch (_: Exception) {
                // The other store may be unavailable, e.g. CE storage before unlock.
            }
        } catch (_: Exception) {
            // Crash reporting must never throw.
        }
    }

    fun loadPending(context: Context): Pending? = try {
        val unlocked = UserManagerCompat.isUserUnlocked(context)
        readPending(if (unlocked) cePrefs(context) else dePrefs(context))
            ?: if (unlocked) readPending(dePrefs(context)) else null
    } catch (_: Exception) {
        null
    }

    private fun readPending(prefs: SharedPreferences): Pending? {
        val stackTrace = prefs.getString(KEY_STACK_TRACE, null)?.takeIf { it.isNotEmpty() } ?: return null
        val pid = prefs.getInt(KEY_PID, -1).takeIf { it > 0 }
        return Pending(stackTrace, pid)
    }

    fun clearPending(
        context: Context,
        commit: Boolean = false,
    ) {
        // Both stores may hold a report depending on whether it was recorded before or
        // after the last unlock, so clear both. UI callers use apply() to stay off the
        // main thread's disk I/O path.
        try {
            cePrefs(context).edit(commit = commit) { clear() }
        } catch (_: Exception) {
            // CE storage may be unavailable before unlock.
        }
        try {
            dePrefs(context).edit(commit = commit) { clear() }
        } catch (_: Exception) {
            // Crash reporting must never throw.
        }
        // ACRA normally deletes its report file after handing it to the sender; this is a
        // safety net for the rare failure path, run when the user dismisses the report.
        clearAcraReports(context)
    }

    private fun clearAcraReports(context: Context) {
        try {
            val locator = ReportLocator(context)
            locator.approvedReports.forEach { it.delete() }
            locator.unapprovedReports.forEach { it.delete() }
        } catch (_: Exception) {
            // Crash reporting must never throw.
        }
    }

    private fun cePrefs(context: Context): SharedPreferences = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)

    private fun dePrefs(context: Context): SharedPreferences = context
        .createDeviceProtectedStorageContext()
        .getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
}
