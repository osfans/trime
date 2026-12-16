/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.content.Context

/**
 * 手写识别的本地配置。
 *
 * 识别引擎用 Google ML Kit Digital Ink（免费、可离线、支持中文手写），
 * 模型由 Play 服务在首次使用时下载，所以这里只存语言与上屏习惯。
 */
object HandwritingPrefs {
    private const val NAME = "trime_handwriting"
    private const val KEY_LANG = "language_tag"
    private const val KEY_AUTO = "auto_commit"
    private const val KEY_DELAY = "recognize_delay_ms"

    /** 可选识别语言，值是 ML Kit 的 BCP-47 语言标签。 */
    val languages = listOf(
        "zh-Hans" to "简体中文",
        "zh-Hant" to "繁體中文",
        "en-US" to "English",
    )

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun languageTag(ctx: Context): String = sp(ctx).getString(KEY_LANG, "zh-Hans") ?: "zh-Hans"

    fun languageName(ctx: Context): String =
        languages.firstOrNull { it.first == languageTag(ctx) }?.second ?: languageTag(ctx)

    /** 识别出首选后是否直接上屏。 */
    fun autoCommit(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AUTO, true)

    /** 抬手后等待多久再识别，毫秒。 */
    fun recognizeDelay(ctx: Context): Long = sp(ctx).getLong(KEY_DELAY, 1000L)

    fun saveDelay(ctx: Context, ms: Long) {
        sp(ctx).edit().putLong(KEY_DELAY, ms).apply()
    }

    fun save(ctx: Context, languageTag: String, autoCommit: Boolean) {
        sp(ctx).edit()
            .putString(KEY_LANG, languageTag)
            .putBoolean(KEY_AUTO, autoCommit)
            .apply()
    }
}
