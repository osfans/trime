/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.ime.core.InlinePreeditMode
import com.osfans.trime.ui.preference.IntPreference
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.ui.preference.TextFieldPreference
import com.osfans.trime.ui.preference.rememberPreferenceState
import com.osfans.trime.util.InputMethodUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class VoiceInput(
    val value: String,
    val label: String,
)

@Composable
fun GeneralSettingsScreen(modifier: Modifier = Modifier) {
    val prefs = remember { AppPrefs.defaultInstance().general }
    val inlinePreeditModes = remember { InlinePreeditMode.entries }
    val inlinePreeditLabels = inlinePreeditModes.map { stringResource(it.stringRes) }
    val sharedInputStates = remember { AppPrefs.General.SharedInputState.entries }
    val sharedInputLabels = sharedInputStates.map { stringResource(it.stringRes) }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "general-typing", contentType = "settings-section") {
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
            item(key = "general-sharing", contentType = "settings-section") {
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
            item(key = "general-voice", contentType = "settings-section") {
                VoiceInputSection(prefs)
            }
        }
    }
}

@Composable
private fun VoiceInputSection(prefs: AppPrefs.General) {
    val context = LocalContext.current
    val voiceInputs by produceState(initialValue = emptyList<VoiceInput>(), context) {
        value =
            withContext(Dispatchers.IO) {
                InputMethodUtils.voiceInputMethods().map { (info, _) ->
                    VoiceInput(
                        value = info.packageName,
                        label = info.loadLabel(context.packageManager).toString(),
                    )
                }
            }
    }
    PreferenceSection(title = stringResource(R.string.section_voice_input)) {
        ListPreference(
            delegate = prefs.preferredVoiceInput,
            title = stringResource(R.string.preferred_voice_input),
            values = voiceInputs.map { it.value },
            labels = voiceInputs.map { it.label },
            icon = R.drawable.ic_sym_mic_24,
        )
    }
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
            item(key = "clipboard-capture", contentType = "settings-section") {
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
            item(key = "clipboard-history", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_history)) {
                    IntPreference(
                        delegate = prefs.clipboardLimit,
                        title = stringResource(R.string.clipboard_limit),
                        icon = R.drawable.ic_sym_numbers_24,
                        enabled = listeningEnabled,
                    )
                }
            }
            item(key = "clipboard-suggestions", contentType = "settings-section") {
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
            item(key = "clipboard-rules", contentType = "settings-section") {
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
