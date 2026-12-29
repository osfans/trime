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
import com.osfans.trime.TrimeApplication
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.ime.core.InlinePreeditMode
import com.osfans.trime.ui.common.SettingsClickItem
import com.osfans.trime.ui.common.SettingsSection
import com.osfans.trime.ui.main.settings.ColorPickerDialog
import com.osfans.trime.ui.main.settings.SoundEffectPickerDialog
import com.osfans.trime.ui.main.settings.ThemePickerDialog
import com.osfans.trime.ui.preference.IntPreference
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.ui.preference.TextFieldPreference
import com.osfans.trime.ui.preference.rememberPreferenceState
import com.osfans.trime.util.InputMethodUtils
import kotlinx.coroutines.launch

@Composable
fun GeneralSettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs.defaultInstance().general }
    val inlinePreeditModes = remember { InlinePreeditMode.entries }
    val inlinePreeditLabels = inlinePreeditModes.map { stringResource(it.stringRes) }
    val sharedInputStates = remember { AppPrefs.General.SharedInputState.entries }
    val sharedInputLabels = sharedInputStates.map { stringResource(it.stringRes) }
    val voiceInputs = remember { InputMethodUtils.voiceInputMethods() }
    val voiceInputValues = remember(voiceInputs) { voiceInputs.map { it.first.packageName } }
    val voiceInputLabels = remember(voiceInputs, context) {
        voiceInputs.map { it.first.loadLabel(context.packageManager).toString() }
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item {
                PreferenceSection(title = stringResource(R.string.section_typing)) {
                    ListPreference(
                        delegate = prefs.inlinePreeditMode,
                        title = stringResource(R.string.inline_preedit_mode),
                        values = inlinePreeditModes,
                        labels = inlinePreeditLabels,
                        icon = R.drawable.ic_sym_edit_note_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.asciiSwitchTips,
                        title = stringResource(R.string.ascii_switch_tips),
                        icon = R.drawable.ic_sym_chat_bubble_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.inlineSuggestions,
                        title = stringResource(R.string.inline_suggestions),
                        icon = R.drawable.ic_sym_lightbulb_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.respectPrivateInput,
                        title = stringResource(R.string.respect_private_input),
                        summary = stringResource(R.string.respect_private_input_summary),
                        icon = R.drawable.ic_sym_visibility_off_24,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_sharing)) {
                    ListPreference(
                        delegate = prefs.sharedInputState,
                        title = stringResource(R.string.shared_input_state),
                        values = sharedInputStates,
                        labels = sharedInputLabels,
                        icon = R.drawable.ic_sym_sync_alt_24,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_voice_input)) {
                    ListPreference(
                        delegate = prefs.preferredVoiceInput,
                        title = stringResource(R.string.preferred_voice_input),
                        values = voiceInputValues,
                        labels = voiceInputLabels,
                        icon = R.drawable.ic_sym_mic_24,
                    )
                }
            }
        }
    }
}

@Composable
fun CandidatesSettingsScreen(modifier: Modifier = Modifier) {
    PreferencesScreen(provider = AppPrefs.defaultInstance().candidates, modifier = modifier)
}

@Composable
fun ClipboardSettingsScreen(modifier: Modifier = Modifier) {
    val prefs = remember { AppPrefs.defaultInstance().clipboard }
    val listening = rememberPreferenceState(prefs.clipboardListening)
    val suggestion = rememberPreferenceState(prefs.clipboardSuggestion)
    val listeningEnabled = listening.value
    val suggestionEnabled = listeningEnabled && suggestion.value

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item {
                PreferenceSection(title = stringResource(R.string.section_capture)) {
                    SwitchPreference(
                        delegate = prefs.clipboardListening,
                        title = stringResource(R.string.clipboard_listening),
                        icon = R.drawable.ic_sym_content_paste_24,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.clipboardMaskSensitive,
                        title = stringResource(R.string.clipboard_mask_sensitive),
                        icon = R.drawable.ic_sym_visibility_off_24,
                        enabled = listeningEnabled,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_history)) {
                    IntPreference(
                        delegate = prefs.clipboardLimit,
                        title = stringResource(R.string.clipboard_limit),
                        icon = R.drawable.ic_sym_numbers_24,
                        enabled = listeningEnabled,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_suggestions)) {
                    SwitchPreference(
                        delegate = prefs.clipboardSuggestion,
                        title = stringResource(R.string.clipboard_suggestion),
                        icon = R.drawable.ic_sym_lightbulb_24,
                        enabled = listeningEnabled,
                    )
                    PreferenceDivider()
                    IntPreference(
                        delegate = prefs.clipboardSuggestionTimeout,
                        title = stringResource(R.string.clipboard_suggestion_timeout),
                        min = 0,
                        max = 100,
                        unit = "s",
                        icon = R.drawable.ic_sym_timer_24,
                        enabled = suggestionEnabled,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        delegate = prefs.clipboardReturnAfterPaste,
                        title = stringResource(R.string.clipboard_return_after_paste),
                        icon = R.drawable.ic_sym_keyboard_return_24,
                        enabled = listeningEnabled,
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.section_rules)) {
                    TextFieldPreference(
                        delegate = prefs.clipboardCompareRules,
                        title = stringResource(R.string.clipboard_compare_rules),
                        message = stringResource(R.string.a_regular_expression_per_line),
                        icon = R.drawable.ic_sym_rule_24,
                        enabled = listeningEnabled,
                    )
                    PreferenceDivider()
                    TextFieldPreference(
                        delegate = prefs.clipboardOutputRules,
                        title = stringResource(R.string.clipboard_output_rules),
                        message = stringResource(R.string.a_regular_expression_per_line),
                        icon = R.drawable.ic_sym_output_24,
                        enabled = listeningEnabled,
                    )
                }
            }
        }
    }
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
