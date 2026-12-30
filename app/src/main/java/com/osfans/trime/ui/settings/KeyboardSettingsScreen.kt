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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.soundeffect.SoundEffectManager
import com.osfans.trime.ime.candidates.compact.CompactCandidateMode
import com.osfans.trime.ui.preference.IntPreference
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SingleChoiceDialog
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.ui.preference.rememberPreferenceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun KeyboardSettingsScreen(modifier: Modifier = Modifier) {
    val prefs = remember { AppPrefs.defaultInstance().keyboard }
    val horizontalCandidateMode = rememberPreferenceState(prefs.horizontalCandidateMode).value
    val soundOnKeyPress = rememberPreferenceState(prefs.soundOnKeyPress).value
    val useCustomSoundEffect = rememberPreferenceState(prefs.useCustomSoundEffect).value
    val vibrateOnKeyPress = rememberPreferenceState(prefs.vibrateOnKeyPress).value
    var showSoundPicker by rememberSaveable { mutableStateOf(false) }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "keyboard-layout", contentType = "settings-section") {
                KeyboardLayoutSection(
                    prefs = prefs,
                    horizontalCandidateMode = horizontalCandidateMode,
                )
            }
            item(key = "keyboard-indicators", contentType = "settings-section") {
                KeyboardIndicatorsSection(prefs)
            }
            item(key = "keyboard-gestures", contentType = "settings-section") {
                KeyboardGesturesSection(prefs)
            }
            item(key = "keyboard-key-hooks", contentType = "settings-section") {
                KeyboardKeyHooksSection(prefs)
            }
            item(key = "keyboard-sound", contentType = "settings-section") {
                KeyboardSoundSection(
                    prefs = prefs,
                    soundOnKeyPress = soundOnKeyPress,
                    useCustomSoundEffect = useCustomSoundEffect,
                    onPickSound = { showSoundPicker = true },
                )
            }
            item(key = "keyboard-vibration", contentType = "settings-section") {
                KeyboardVibrationSection(
                    prefs = prefs,
                    vibrateOnKeyPress = vibrateOnKeyPress,
                )
            }
            item(key = "keyboard-speech", contentType = "settings-section") {
                KeyboardSpeechSection(prefs)
            }
        }
    }

    if (showSoundPicker) {
        SoundEffectPickerDialog(onDismiss = { showSoundPicker = false })
    }
}

@Composable
private fun KeyboardLayoutSection(
    prefs: AppPrefs.Keyboard,
    horizontalCandidateMode: CompactCandidateMode,
) {
    val landscapeModes = remember { AppPrefs.Keyboard.LandscapeMode.entries }
    val landscapeLabels = landscapeModes.map { stringResource(it.stringRes) }
    val candidateModes = remember { CompactCandidateMode.entries }
    val candidateLabels = candidateModes.map { stringResource(it.stringRes) }
    val usesMaxSpanCount =
        horizontalCandidateMode == CompactCandidateMode.AUTO_FILL ||
            horizontalCandidateMode == CompactCandidateMode.EQUAL_WIDTH

    PreferenceSection(title = stringResource(R.string.section_layout)) {
        ListPreference(
            delegate = prefs.landscapeMode,
            title = stringResource(R.string.enable_landscape_mode),
            values = landscapeModes,
            labels = landscapeLabels,
            icon = R.drawable.ic_sym_screen_rotation_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.splitSpacePercent,
            title = stringResource(R.string.split_space_percent),
            min = 0,
            max = 200,
            unit = "%",
            icon = R.drawable.ic_sym_space_bar_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.expandKeypressArea,
            title = stringResource(R.string.expand_keypress_area_to_edge),
            icon = R.drawable.ic_sym_open_in_full_24,
        )
        PreferenceDivider()
        ListPreference(
            delegate = prefs.horizontalCandidateMode,
            title = stringResource(R.string.horizontal_candidate_style),
            values = candidateModes,
            labels = candidateLabels,
            icon = R.drawable.ic_sym_view_carousel_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.maxSpanCount,
            title = stringResource(R.string.max_span_count),
            min = 1,
            max = 10,
            icon = R.drawable.ic_sym_grid_view_24,
            enabled = usesMaxSpanCount,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.maxSpanCountLandscape,
            title = stringResource(R.string.max_span_count_landscape),
            min = 4,
            max = 12,
            icon = R.drawable.ic_sym_grid_view_24,
            enabled = usesMaxSpanCount,
        )
    }
}

@Composable
private fun KeyboardIndicatorsSection(prefs: AppPrefs.Keyboard) {
    PreferenceSection(title = stringResource(R.string.section_indicators)) {
        SwitchPreference(
            delegate = prefs.useSoftCursor,
            title = stringResource(R.string.use_soft_cursor),
            icon = R.drawable.ic_sym_edit_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hideInputBar,
            title = stringResource(R.string.hide_input_bar),
            icon = R.drawable.ic_sym_visibility_off_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hideKeySymbol,
            title = stringResource(R.string.hide_key_symbol),
            icon = R.drawable.ic_sym_text_fields_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hideKeyHint,
            title = stringResource(R.string.hide_key_hint),
            icon = R.drawable.ic_sym_keyboard_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.popupOnKeyPress,
            title = stringResource(R.string.popup_on_key_press),
            icon = R.drawable.ic_sym_chat_bubble_24,
        )
    }
}

@Composable
private fun KeyboardSoundSection(
    prefs: AppPrefs.Keyboard,
    soundOnKeyPress: Boolean,
    useCustomSoundEffect: Boolean,
    onPickSound: () -> Unit,
) {
    PreferenceSection(title = stringResource(R.string.section_sound)) {
        SwitchPreference(
            delegate = prefs.soundOnKeyPress,
            title = stringResource(R.string.sound_on_keypress),
            icon = R.drawable.ic_sym_volume_up_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.soundVolume,
            title = stringResource(R.string.sound_volume),
            min = 0,
            max = 100,
            unit = "%",
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_graphic_eq_24,
            enabled = soundOnKeyPress,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.useCustomSoundEffect,
            title = stringResource(R.string.custom_sound_effect_enabled),
            icon = R.drawable.ic_sym_music_note_24,
            enabled = soundOnKeyPress,
        )
        PreferenceDivider()
        Preference(
            title = stringResource(R.string.custom_sound_effect_name),
            icon = R.drawable.ic_sym_library_music_24,
            enabled = soundOnKeyPress && useCustomSoundEffect,
            showChevron = false,
            onClick = onPickSound,
        )
    }
}

@Composable
private fun SoundEffectPickerDialog(onDismiss: () -> Unit) {
    val effects by produceState<List<String>?>(initialValue = null) {
        value =
            withContext(Dispatchers.IO) {
                runCatching { SoundEffectManager.getAllSoundEffects().map { it.name } }
                    .getOrDefault(emptyList())
            }
    }
    val current = SoundEffectManager.activeSoundEffect?.name ?: ""
    val loaded = effects
    val options = loaded.orEmpty()
    val currentIndex = options.indexOf(current)
    SingleChoiceDialog(
        title = stringResource(R.string.custom_sound_effect_name),
        entries = options,
        selectedIndex = if (loaded != null) currentIndex else -1,
        emptyMessage = stringResource(
            if (loaded == null) R.string.loading else R.string.no_effect_to_select,
        ),
        onSelect = { index ->
            if (loaded != null && index != currentIndex) {
                SoundEffectManager.switchEffect(options[index])
            }
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun KeyboardVibrationSection(
    prefs: AppPrefs.Keyboard,
    vibrateOnKeyPress: Boolean,
) {
    PreferenceSection(title = stringResource(R.string.section_vibration)) {
        SwitchPreference(
            delegate = prefs.vibrateOnKeyPress,
            title = stringResource(R.string.vibrate_on_key_press),
            icon = R.drawable.ic_sym_vibration_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.vibrateOnKeyRelease,
            title = stringResource(R.string.vibrate_on_key_release),
            icon = R.drawable.ic_sym_vibration_24,
            enabled = vibrateOnKeyPress,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.vibrateOnKeyRepeat,
            title = stringResource(R.string.vibrate_on_key_repeat),
            icon = R.drawable.ic_sym_vibration_24,
            enabled = vibrateOnKeyPress,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.vibrationDuration,
            title = stringResource(R.string.vibration_duration),
            min = 0,
            max = 100,
            unit = "ms",
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_timer_24,
            enabled = vibrateOnKeyPress,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.vibrationAmplitude,
            title = stringResource(R.string.vibration_amplitude),
            min = 0,
            max = 255,
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_tune_24,
            enabled = vibrateOnKeyPress,
        )
    }
}

@Composable
private fun KeyboardSpeechSection(prefs: AppPrefs.Keyboard) {
    PreferenceSection(title = stringResource(R.string.section_speech)) {
        SwitchPreference(
            delegate = prefs.speakOnKeyPress,
            title = stringResource(R.string.speak_on_keypress),
            icon = R.drawable.ic_sym_record_voice_over_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.speakOnCommit,
            title = stringResource(R.string.speak_on_commit),
            icon = R.drawable.ic_sym_record_voice_over_24,
        )
    }
}

@Composable
private fun KeyboardGesturesSection(prefs: AppPrefs.Keyboard) {
    PreferenceSection(title = stringResource(R.string.section_gestures)) {
        IntPreference(
            delegate = prefs.swipeTravel,
            title = stringResource(R.string.key_swipe_travel),
            min = 0,
            max = 400,
            unit = "dp",
            step = 10,
            defaultLabel = R.string.disable,
            useMinAsDefault = true,
            icon = R.drawable.ic_sym_swipe_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.swipeVelocity,
            title = stringResource(R.string.key_swipe_velocity),
            min = 0,
            max = 10000,
            unit = "dp/s",
            step = 100,
            defaultLabel = R.string.disable,
            icon = R.drawable.ic_sym_speed_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.slideStepSize,
            title = stringResource(R.string.key_slide_step_size),
            min = 1,
            max = 100,
            unit = "dp",
            icon = R.drawable.ic_sym_open_with_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.longPressTimeout,
            title = stringResource(R.string.key_long_press_timeout),
            min = 100,
            max = 1000,
            unit = "ms",
            step = 10,
            icon = R.drawable.ic_sym_timer_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.repeatInterval,
            title = stringResource(R.string.key_repeat_interval),
            min = 10,
            max = 100,
            unit = "ms",
            step = 10,
            icon = R.drawable.ic_sym_repeat_24,
        )
        PreferenceDivider()
        IntPreference(
            delegate = prefs.doubleTapTimeout,
            title = stringResource(R.string.key_double_tap_timeout),
            min = 100,
            max = 1000,
            unit = "ms",
            step = 10,
            icon = R.drawable.ic_sym_timer_24,
        )
    }
}

@Composable
private fun KeyboardKeyHooksSection(prefs: AppPrefs.Keyboard) {
    PreferenceSection(title = stringResource(R.string.section_key_hooks)) {
        SwitchPreference(
            delegate = prefs.hookCtrlA,
            title = stringResource(R.string.hook_ctrl_a),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookCtrlCV,
            title = stringResource(R.string.hook_ctrl_cv),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookCtrlLR,
            title = stringResource(R.string.hook_ctrl_lr),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookCtrlZY,
            title = stringResource(R.string.hook_ctrl_zy),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookShiftSpace,
            title = stringResource(R.string.hook_shift_space),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookShiftNum,
            title = stringResource(R.string.hook_shift_num),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookShiftSymbol,
            title = stringResource(R.string.hook_shift_symbol),
            icon = R.drawable.ic_sym_link_24,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.hookShiftArrow,
            title = stringResource(R.string.hook_shift_arrow),
            icon = R.drawable.ic_sym_link_24,
        )
    }
}
