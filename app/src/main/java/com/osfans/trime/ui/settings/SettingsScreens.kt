/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.TrimeApplication
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.ui.common.SettingsClickItem
import com.osfans.trime.ui.common.SettingsSection
import com.osfans.trime.ui.main.settings.ColorPickerDialog
import com.osfans.trime.ui.main.settings.SoundEffectPickerDialog
import com.osfans.trime.ui.main.settings.ThemePickerDialog
import kotlinx.coroutines.launch

@Composable
fun GeneralSettingsScreen(modifier: Modifier = Modifier) {
    PreferencesScreen(provider = AppPrefs.defaultInstance().general, modifier = modifier)
}

@Composable
fun CandidatesSettingsScreen(modifier: Modifier = Modifier) {
    PreferencesScreen(provider = AppPrefs.defaultInstance().candidates, modifier = modifier)
}

@Composable
fun ClipboardSettingsScreen(modifier: Modifier = Modifier) {
    PreferencesScreen(provider = AppPrefs.defaultInstance().clipboard, modifier = modifier)
}

@Composable
fun KeyboardSettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope

    PreferencesScreen(
        provider = AppPrefs.defaultInstance().keyboard,
        modifier = modifier,
        onCustomClick = { key ->
            if (key == AppPrefs.Keyboard.CUSTOM_SOUND_EFFECT) {
                SoundEffectPickerDialog.build(lifecycleScope, context).show()
                true
            } else {
                false
            }
        },
    )
}

@Composable
fun ThemeSettingsScreen(
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        ThemeManager.syncToDeviceEncryptedStorage()
    }
    PreferencesScreen(
        provider = ThemeManager.prefs,
        modifier = modifier,
        onCustomClick = { key ->
            when (key) {
                ThemeManager.prefs.selectedTheme.key -> {
                    scope.launch {
                        ThemePickerDialog.build(lifecycleScope, context).show()
                    }
                    true
                }

                ThemeManager.prefs.normalModeColor.key -> {
                    ColorPickerDialog.build(lifecycleScope, context).show()
                    true
                }

                else -> false
            }
        },
        footer = {
            SettingsSection(title = stringResource(R.string.section_diagnostics)) {
                SettingsClickItem(
                    title = stringResource(R.string.theme_diagnostics),
                    summary = stringResource(R.string.theme_diagnostics_summary),
                    icon = R.drawable.ic_sym_troubleshoot_24,
                    onClick = onOpenDiagnostics,
                )
            }
        },
    )
}

@Composable
fun AdvancedSettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val advanced = remember { AppPrefs.defaultInstance().advanced }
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
    PreferencesScreen(provider = advanced, modifier = modifier)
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
