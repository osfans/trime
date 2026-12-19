/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.annotation.SuppressLint
import android.content.Context
import android.os.Process
import android.util.Log
import org.acra.ReportField
import org.acra.data.CrashReportData
import org.acra.sender.ReportSender

/**
 * A local-only ACRA sender: instead of uploading anything, it hands the report to
 * [CrashReport.deliver] so the user can review it in [CrashReportActivity] and share it manually.
 *
 * UI and report format are adapted from Amaze File Manager's ErrorActivity, which is
 * itself adapted from NewPipe.
 */
class AcraReportSender : ReportSender {
    @SuppressLint("LogNotTimber") // Crash reporting may run before Timber is planted
    override fun send(
        context: Context,
        errorContent: CrashReportData,
    ) {
        try {
            val stackTrace = CrashReport.truncate(errorContent.getString(ReportField.STACK_TRACE))
            CrashReport.deliver(context, stackTrace, Process.myPid())
        } catch (e: Exception) {
            Log.w("AcraReportSender", "Failed to deliver crash report", e)
        }
    }

    override fun requiresForeground(): Boolean = true
}
