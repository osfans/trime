/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

data class PendingReport(
    val stackTrace: String,
    val pid: Int?,
)

object PendingReportFormat {
    const val MAX_FILE_SIZE = CrashReportFormatter.MAX_STACK_TRACE_SIZE + 32

    fun encode(
        pid: Int,
        stackTrace: String,
    ): String = "$pid\n$stackTrace"

    fun decode(text: String): PendingReport? {
        val separator = text.indexOf('\n')
        if (separator <= 0) return null
        val pid = text.substring(0, separator).toIntOrNull()?.takeIf { it > 0 }
        val trace = text.substring(separator + 1)
        if (trace.isEmpty()) return null
        return PendingReport(trace, pid)
    }
}
