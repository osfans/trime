/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime.data.prefs

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

sealed class PreferenceDelegateUi<T : Any>(
    val key: String,
    val delegate: PreferenceDelegate<T>,
    @DrawableRes val icon: Int? = null,
    @StringRes val section: Int? = null,
    private val enableUiOn: (() -> Boolean)? = null,
) {
    fun isEnabled() = enableUiOn?.invoke() ?: true

    class StringLike(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<String>,
        @StringRes val summary: Int? = null,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<String>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: String) = delegate.setValue(value)
    }

    class Switch(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<Boolean>,
        @StringRes val summary: Int? = null,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<Boolean>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: Boolean) = delegate.setValue(value)
    }

    class StringList<T : Any>(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate.SerializableDelegate<T>,
        val entryValues: List<T>,
        @StringRes val entryLabels: List<Int>,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<T>(key, delegate, icon, section, enableUiOn) {
        fun setSelectedIndex(index: Int) = delegate.setValue(entryValues[index])
    }

    class UniversalStringList(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<String>,
        val entryValues: () -> List<String>,
        val entryLabels: (Context) -> List<CharSequence>,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<String>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: String) = delegate.setValue(value)
    }

    class EditText(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<String>,
        @StringRes val message: Int? = null,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<String>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: String) = delegate.setValue(value)
    }

    class EditTextInt(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<Int>,
        val min: Int,
        val max: Int,
        val unit: String = "",
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<Int>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: Int) = delegate.setValue(value)
    }

    class SeekBarInt(
        @StringRes val title: Int,
        key: String,
        delegate: PreferenceDelegate<Int>,
        val min: Int,
        val max: Int,
        val unit: String = "",
        val step: Int = 1,
        @StringRes val defaultLabel: Int? = null,
        val useMinAsDefault: Boolean = false,
        @DrawableRes icon: Int? = null,
        @StringRes section: Int? = null,
        enableUiOn: (() -> Boolean)? = null,
    ) : PreferenceDelegateUi<Int>(key, delegate, icon, section, enableUiOn) {
        fun setValue(value: Int) = delegate.setValue(value)
    }
}
