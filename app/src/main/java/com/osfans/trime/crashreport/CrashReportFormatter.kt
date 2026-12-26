/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

/**
 * Pure formatting helpers for the crash report, kept free of Android dependencies so they
 * can be covered by JVM unit tests.
 */
object CrashReportFormatter {
    /** Hard limit for a stack trace carried through an Intent or stored in preferences. */
    private const val MAX_STACK_TRACE_SIZE = 128_000

    /** GitHub rejects issue bodies longer than 65,536 characters; keep a safety margin. */
    private const val MAX_MARKDOWN_SIZE = 60_000

    private const val MAX_STACK_TRACE_IN_REPORT = 40_000
    private const val MAX_LOGCAT_IN_REPORT = 15_000
    private const val TRUNCATED = "<truncated>"

    fun truncate(
        text: String?,
        max: Int = MAX_STACK_TRACE_SIZE,
    ): String {
        val value = text.orEmpty()
        return if (value.length > max) {
            value.take(max) + TRUNCATED
        } else {
            value
        }
    }

    fun format(
        comment: String,
        appName: String,
        deviceInfo: String,
        logcat: String,
        stackTrace: String,
    ): String {
        val markdown =
            buildString {
                append("## Issue explanation (write below this line)\n\n")
                append(comment.trim()).append("\n\n")
                // DeviceInfo already carries package/version/OS/device/model/product, so the
                // header only adds the display name instead of repeating those fields.
                append("## Exception\n")
                append("* __App Name:__ ").append(appName).append("\n\n")
                append("## Device info\n```\n")
                append(deviceInfo)
                append("\n```\n\n")
                append("## Logcat\n```\n")
                append(truncate(logcat, MAX_LOGCAT_IN_REPORT))
                append("\n```\n\n")
                append("<details><summary><b>Crash log</b></summary><p>\n\n")
                append("```\n").append(truncate(stackTrace, MAX_STACK_TRACE_IN_REPORT)).append("\n```\n")
                append("</details>\n<hr>\n")
            }
        return limit(markdown)
    }

    fun limit(
        markdown: String,
        max: Int = MAX_MARKDOWN_SIZE,
    ): String = if (markdown.length > max) {
        markdown.take(max) + "\n\n> Report truncated to fit GitHub's 65536 character limit.\n"
    } else {
        markdown
    }
}
