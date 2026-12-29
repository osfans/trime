/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.prefs

import android.content.SharedPreferences

abstract class PreferenceDelegateOwner(
    protected val sharedPreferences: SharedPreferences,
) : PreferenceDelegateProvider() {
    protected fun int(
        key: String,
        defaultValue: Int,
    ) = PreferenceDelegate(sharedPreferences, key, defaultValue).apply { register() }

    protected fun long(
        key: String,
        defaultValue: Long,
    ) = PreferenceDelegate(sharedPreferences, key, defaultValue).apply { register() }

    protected fun float(
        key: String,
        defaultValue: Float,
    ) = PreferenceDelegate(sharedPreferences, key, defaultValue).apply { register() }

    protected fun bool(
        key: String,
        defaultValue: Boolean,
    ): PreferenceDelegate<Boolean> = PreferenceDelegate(sharedPreferences, key, defaultValue).apply { register() }

    protected fun string(
        key: String,
        defaultValue: String,
    ): PreferenceDelegate<String> = PreferenceDelegate(sharedPreferences, key, defaultValue).apply { register() }

    protected inline fun <reified T> enum(
        key: String,
        defaultValue: T,
    ): PreferenceDelegate.SerializableDelegate<T> where T : Enum<T>, T : PreferenceDelegateEnum {
        val serializer =
            object : PreferenceDelegate.Serializer<T> {
                override fun serialize(t: T) = t.name

                override fun deserialize(raw: String) = enumValueOf<T>(raw.uppercase())
            }
        return PreferenceDelegate.SerializableDelegate(sharedPreferences, key, defaultValue, serializer).apply { register() }
    }
}
