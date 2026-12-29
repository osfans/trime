/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.theme.ThemePrefs
import com.osfans.trime.ui.main.settings.ColorPickerDialog
import com.osfans.trime.ui.main.settings.ThemePickerDialog
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference
import kotlinx.coroutines.launch

@Composable
fun ThemeSettingsScreen(
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope
    val scope = rememberCoroutineScope()
    val prefs = remember { ThemeManager.prefs }
    val navbarOptions = remember { ThemePrefs.NavbarBackground.entries }
    val navbarLabels = navbarOptions.map { stringResource(it.stringRes) }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        ThemeManager.syncToDeviceEncryptedStorage()
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item {
                PreferenceSection(title = stringResource(R.string.section_appearance)) {
                    Preference(
                        title = stringResource(R.string.selected_theme),
                        summary = stringResource(R.string.selected_theme_summary),
                        icon = R.drawable.ic_sym_palette_24,
                        showChevron = false,
                        onClick = {
                            scope.launch {
                                ThemePickerDialog.build(lifecycleScope, context).show()
                            }
                        },
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.normal_mode_color),
                        summary = stringResource(R.string.normal_mode_color_summary),
                        icon = R.drawable.ic_sym_invert_colors_24,
                        showChevron = false,
                        onClick = {
                            ColorPickerDialog.build(lifecycleScope, context).show()
                        },
                    )
                    PreferenceDivider()
                    ListPreference(
                        delegate = prefs.navbarBackground,
                        title = stringResource(R.string.navbar_background),
                        values = navbarOptions,
                        labels = navbarLabels,
                        icon = R.drawable.ic_sym_dock_to_bottom_24,
                        enabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.followSystemDayNight,
                        title = stringResource(R.string.follow_system_day_night_color),
                        icon = R.drawable.ic_sym_brightness_auto_24,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_diagnostics)) {
                    Preference(
                        title = stringResource(R.string.theme_diagnostics),
                        summary = stringResource(R.string.theme_diagnostics_summary),
                        icon = R.drawable.ic_sym_troubleshoot_24,
                        onClick = onOpenDiagnostics,
                    )
                }
            }
        }
    }
}
