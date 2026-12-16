/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.content.Context

/**
 * 手写识别的本地配置：百度智能云手写 OCR 的 AK/SK。
 *
 * 单独存一份，不塞进 AppPrefs，避免和主题/键盘配置混在一起。
 * AK/SK 在百度智能云控制台「文字识别 → 应用列表」里创建应用后得到。
 */
object HandwritingPrefs {
    private const val NAME = "trime_handwriting"
    private const val KEY_AK = "baidu_ak"
    private const val KEY_SK = "baidu_sk"
    private const val KEY_AUTO = "auto_commit"
    private const val KEY_DELAY = "recognize_delay_ms"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun ak(ctx: Context): String = sp(ctx).getString(KEY_AK, "").orEmpty()

    fun sk(ctx: Context): String = sp(ctx).getString(KEY_SK, "").orEmpty()

    /** 识别出第一个字后是否直接上屏。 */
    fun autoCommit(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AUTO, true)

    /** 抬手后等待多久再识别，毫秒。 */
    fun recognizeDelay(ctx: Context): Long = sp(ctx).getLong(KEY_DELAY, 600L)

    fun isConfigured(ctx: Context): Boolean = ak(ctx).isNotBlank() && sk(ctx).isNotBlank()

    fun save(ctx: Context, ak: String, sk: String, autoCommit: Boolean) {
        sp(ctx).edit()
            .putString(KEY_AK, ak.trim())
            .putString(KEY_SK, sk.trim())
            .putBoolean(KEY_AUTO, autoCommit)
            .apply()
    }

    fun setAutoCommit(ctx: Context, auto: Boolean) {
        sp(ctx).edit().putBoolean(KEY_AUTO, auto).apply()
    }
}
