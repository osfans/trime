/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.osfans.trime.R
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.ThemeItem
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.theme.ThemePrefs
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceAlertDialog
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SingleChoiceDialog
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.util.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ThemePickerMode { Theme, Color }

@Composable
fun ThemeSettingsScreen(
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = remember { ThemeManager.prefs }
    val navbarOptions = remember { ThemePrefs.NavbarBackground.entries }
    val navbarLabels = navbarOptions.map { stringResource(it.stringRes) }
    val scope = rememberCoroutineScope()
    val picker = remember { mutableStateOf<ThemePickerMode?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        ThemeManager.syncToDeviceEncryptedStorage()
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "theme-appearance", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_appearance)) {
                    Preference(
                        title = stringResource(R.string.selected_theme),
                        summary = stringResource(R.string.selected_theme_summary),
                        icon = R.drawable.ic_sym_palette_24,
                        showChevron = false,
                        onClick = { picker.value = ThemePickerMode.Theme },
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.normal_mode_color),
                        summary = stringResource(R.string.normal_mode_color_summary),
                        icon = R.drawable.ic_sym_invert_colors_24,
                        showChevron = false,
                        onClick = { picker.value = ThemePickerMode.Color },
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
            item(key = "theme-diagnostics", contentType = "settings-section") {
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

    ThemePickerHost(picker = picker, scope = scope)
}

@Composable
private fun ThemePickerHost(
    picker: MutableState<ThemePickerMode?>,
    scope: CoroutineScope,
) {
    when (picker.value) {
        ThemePickerMode.Theme -> ThemePickerDialog(
            scope = scope,
            onDismiss = { picker.value = null },
        )

        ThemePickerMode.Color -> ColorSchemePickerDialog(
            onDismiss = { picker.value = null },
        )

        null -> Unit
    }
}

@Composable
private fun ThemePickerDialog(
    scope: CoroutineScope,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var themes by remember { mutableStateOf<List<ThemeItem>?>(null) }
    val selected = ThemeManager.prefs.selectedTheme.getValue()

    LaunchedEffect(Unit) {
        themes = runCatching {
            withContext(Dispatchers.IO) { ThemeManager.getAllThemes() }
        }.getOrDefault(emptyList())
    }

    val loaded = themes
    if (loaded == null) {
        PreferenceAlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.selected_theme)) },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
        return
    }

    SingleChoiceDialog(
        title = stringResource(R.string.selected_theme),
        entries = loaded.map { it.name },
        selectedIndex = loaded.indexOfFirst { it.configId == selected },
        emptyMessage = stringResource(R.string.no_theme_to_select),
        onSelect = { index ->
            val newItem = loaded[index]
            onDismiss()
            scope.launch {
                runCatching {
                    UserDataManager.sync()
                    ThemeManager.selectTheme(newItem.configId)
                }.onSuccess { resolvedThemeId ->
                    if (resolvedThemeId != newItem.configId) {
                        val fallbackName =
                            loaded.firstOrNull { it.configId == resolvedThemeId }?.name
                                ?: resolvedThemeId
                        context.toast(
                            resources.getString(
                                R.string.theme_unavailable_fallback,
                                newItem.name,
                                fallbackName,
                            ),
                            Toast.LENGTH_LONG,
                        )
                    }
                }.onFailure {
                    context.toast(it)
                }
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ColorSchemePickerDialog(onDismiss: () -> Unit) {
    val presetSchemes = ThemeManager.activeTheme.presetColorSchemes.entries.toList()
    val currentScheme = ColorManager.activeColorScheme
    val currentIndex = presetSchemes.indexOfFirst { it.value == currentScheme }

    SingleChoiceDialog(
        title = stringResource(R.string.normal_mode_color),
        entries = presetSchemes.map { it.value["name"] ?: it.key },
        selectedIndex = currentIndex,
        emptyMessage = stringResource(R.string.no_color_to_select),
        onSelect = { index ->
            if (index != currentIndex) {
                ColorManager.setColorScheme(presetSchemes[index].key)
            }
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}
