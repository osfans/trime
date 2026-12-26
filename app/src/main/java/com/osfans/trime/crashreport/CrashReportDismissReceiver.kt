/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Clears the pending crash report when the user dismisses its notification, so the report
 * does not keep reopening on every app launch after the user has explicitly ignored it.
 */
class CrashReportDismissReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        CrashReport.clearPending(context, commit = true)
    }
}
