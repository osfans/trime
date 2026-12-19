/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

internal fun buildLogcatCommand(
    pid: Int?,
    vararg args: String,
): Array<String> {
    val pidArg = pid?.let { arrayOf("--pid=$it") } ?: emptyArray()
    return arrayOf("logcat", *pidArg, *args)
}
