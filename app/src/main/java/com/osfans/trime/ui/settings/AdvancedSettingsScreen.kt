/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.TrimeApplication
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference

@Composable
fun AdvancedSettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val advanced = remember { AppPrefs.defaultInstance().advanced }
    val uiModes = remember { AppPrefs.Advanced.UiMode.entries }
    val uiModeLabels = uiModes.map { stringResource(it.stringRes) }
    // Hold the listeners strongly in composition state; PreferenceDelegate stores
    // listeners in a WeakHashSet, so local references can be collected by R8/GC.
    val listeners = remember(advanced, context) {
        object {
            val onUiModeChange =
                PreferenceDelegate.OnChangeListener<AppPrefs.Advanced.UiMode> { _, value ->
                    TrimeApplication.applyAppNightMode(value)
                }
            val onShowAppIconChange = PreferenceDelegate.OnChangeListener<Boolean> { _, value ->
                showLauncherAlias(context, value)
            }
        }
    }
    DisposableEffect(advanced, listeners) {
        advanced.uiMode.registerOnChangeListener(listeners.onUiModeChange)
        advanced.showAppIcon.registerOnChangeListener(listeners.onShowAppIconChange)
        onDispose {
            advanced.uiMode.unregisterOnChangeListener(listeners.onUiModeChange)
            advanced.showAppIcon.unregisterOnChangeListener(listeners.onShowAppIconChange)
        }
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "advanced-appearance", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_appearance)) {
                    ListPreference(
                        delegate = advanced.uiMode,
                        title = stringResource(R.string.ui_mode),
                        values = uiModes,
                        labels = uiModeLabels,
                        icon = R.drawable.ic_sym_dark_mode_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = advanced.dynamicColor,
                        title = stringResource(R.string.dynamic_color),
                        summary = stringResource(R.string.dynamic_color_summary),
                        icon = R.drawable.ic_sym_palette_24,
                    )
                }
            }
            item(key = "advanced-system", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_system)) {
                    SwitchPreference(
                        delegate = advanced.showAppIcon,
                        title = stringResource(R.string.show_app_icon),
                        summary = stringResource(R.string.only_available_on_some_roms),
                        icon = R.drawable.ic_sym_apps_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = advanced.ignoreSystemGestureInsets,
                        title = stringResource(R.string.ignore_system_gesture_insets),
                        icon = R.drawable.ic_sym_gesture_24,
                    )
                }
            }
        }
    }
}

private fun showLauncherAlias(
    context: Context,
    enable: Boolean,
) {
    val state = if (enable) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
    context.packageManager.setComponentEnabledSetting(
        ComponentName(context, "com.osfans.trime.MainLauncherAlias"),
        state,
        PackageManager.DONT_KILL_APP,
    )
}
