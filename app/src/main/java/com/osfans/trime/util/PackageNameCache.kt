/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.content.Context

/**
 * Resolves the package name owning a uid, and remembers the answer.
 *
 * Adapted from [fcitx5-android/PackageNameCache.kt](https://github.com/fcitx5-android/fcitx5-android/blob/master/app/src/main/java/org/fcitx/fcitx5/android/input/PackageNameCache.kt)
 *
 * [android.content.pm.PackageManager.getNameForUid] is a binder call, and for an
 * app with a shared uid it answers `sharedName:uid` instead of a package name,
 * so only the part before the last colon names the app.
 */
class PackageNameCache(
    private val context: Context,
) {
    private val cache = HashMap<Int, String>()

    /** Package name of [uid], or null when the system does not know it. */
    fun forUid(uid: Int): String? = cache[uid] ?: lookup(uid)?.also { cache[uid] = it }

    private fun lookup(uid: Int): String? = runCatching {
        context.packageManager.getNameForUid(uid)?.substringBeforeLast(':')?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
