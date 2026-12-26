/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import android.util.Log
import androidx.core.os.UserManagerCompat
import org.acra.file.ReportLocator
import java.io.File
import java.io.FileOutputStream

object CrashReport {
    const val EXTRA_STACK_TRACE = "crash_stack_trace"
    const val EXTRA_PID = "crash_pid"
    const val GITHUB_ISSUE_URL = "https://github.com/osfans/trime/issues"

    /** Stable id so a newer crash report replaces the previous notification. */
    const val NOTIFICATION_ID = 2337

    @SuppressLint("LogNotTimber")
    fun deliver(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        val trace = truncate(stackTrace)
        savePending(context, trace, pid)
        // Notify before opening the activity: the notification is the reliable fallback.
        CrashNotification.show(context, trace, pid)
        try {
            context.startActivity(createIntent(context, trace, pid))
        } catch (e: Exception) {
            Log.w("CrashReport", "Failed to show crash report activity", e)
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

    fun truncate(stackTrace: String?): String = CrashReportFormatter.truncate(stackTrace)

    private fun savePending(
        context: Context,
        stackTrace: String,
        pid: Int,
    ) {
        try {
            val unlocked = UserManagerCompat.isUserUnlocked(context)
            // Only remove the other store after the new report is written.
            if (writePending(pendingFile(context, unlocked), stackTrace, pid)) {
                try {
                    deletePendingFile(pendingFile(context, !unlocked))
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    fun loadPending(context: Context): PendingReport? = try {
        val unlocked = UserManagerCompat.isUserUnlocked(context)
        readPending(pendingFile(context, unlocked))
            ?: if (unlocked) readPending(pendingFile(context, false)) else null
    } catch (_: Exception) {
        null
    }

    fun clearPending(context: Context) {
        try {
            deletePendingFile(pendingFile(context, true))
        } catch (_: Exception) {}
        try {
            deletePendingFile(pendingFile(context, false))
        } catch (_: Exception) {}
        clearAcraReports(context)
    }

    private fun readPending(file: File): PendingReport? {
        // .bak is included because AtomicFile may restore it.
        if (!file.exists() && !File("${file.path}.bak").exists()) return null
        val atomic = AtomicFile(file)
        val text =
            try {
                atomic.openRead().bufferedReader().use { reader ->
                    val builder = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        builder.append(buffer, 0, count)
                        if (builder.length > PendingReportFormat.MAX_FILE_SIZE) {
                            deletePendingFile(file)
                            return null
                        }
                    }
                    builder.toString()
                }
            } catch (_: Exception) {
                return null
            }
        val pending = PendingReportFormat.decode(text)
        if (pending == null) deletePendingFile(file)
        return pending
    }

    private fun writePending(
        file: File,
        stackTrace: String,
        pid: Int,
    ): Boolean {
        val atomic = AtomicFile(file)
        var out: FileOutputStream? = null
        return try {
            val stream = atomic.startWrite()
            out = stream
            stream.write(PendingReportFormat.encode(pid, stackTrace).toByteArray())
            atomic.finishWrite(stream)
            true
        } catch (_: Exception) {
            if (out != null) {
                try {
                    atomic.failWrite(out)
                } catch (_: Exception) {}
            }
            false
        }
    }

    private fun pendingFile(
        context: Context,
        unlocked: Boolean,
    ): File {
        val base =
            if (unlocked) {
                context.noBackupFilesDir
            } else {
                context.createDeviceProtectedStorageContext().noBackupFilesDir
            }
        return File(base, "crash/pending.txt").apply { parentFile?.mkdirs() }
    }

    private fun deletePendingFile(file: File) {
        try {
            // AtomicFile.delete() also removes .new and .bak.
            AtomicFile(file).delete()
        } catch (_: Exception) {}
    }

    private fun clearAcraReports(context: Context) {
        try {
            val locator = ReportLocator(context)
            locator.approvedReports.forEach { it.delete() }
            locator.unapprovedReports.forEach { it.delete() }
        } catch (_: Exception) {}
    }
}
