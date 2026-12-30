/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import java.io.File

internal const val MAX_SAFE_NAME_LENGTH = 255

internal fun isValidSimpleName(name: String): Boolean {
    if (name.isEmpty() || name.length > MAX_SAFE_NAME_LENGTH) return false
    if (name == "." || name == "..") return false
    return name.none {
        it == '/' || it == '\\' || it == '\u0000' || it.code < 0x20 || it.code == 0x7F
    }
}

/** Resolves [name] inside [baseDir], rejecting traversal and symlink escapes. */
internal fun safeChildFile(baseDir: File, name: String, what: String = "file name"): File {
    val base = baseDir.canonicalFile
    val target = File(base, name).canonicalFile
    require(target.parentFile == base) { "$what must stay inside ${base.path}" }
    return target
}
