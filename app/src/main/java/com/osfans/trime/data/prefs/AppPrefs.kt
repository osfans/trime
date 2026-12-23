/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.Keep
import androidx.core.content.edit
import com.osfans.trime.R
import com.osfans.trime.core.data.DataStorageMode
import com.osfans.trime.ime.candidates.compact.CompactCandidateMode
import com.osfans.trime.ime.candidates.popup.PopupCandidatesLayout
import com.osfans.trime.ime.candidates.popup.PopupCandidatesMode
import com.osfans.trime.ime.composition.PopupPosition
import com.osfans.trime.ime.core.InlinePreeditMode
import com.osfans.trime.ime.keyboard.FloatingKeyboardPrefs
import com.osfans.trime.util.InputMethodUtils
import com.osfans.trime.util.appContext
import com.osfans.trime.util.defaultSharedPreferences
import java.lang.ref.WeakReference

/**
 * Helper class for an organized access to the shared preferences.
 */
class AppPrefs(
    private val shared: SharedPreferences,
) {
    private val applicationContext: WeakReference<Context> = WeakReference(appContext)

    private val providers = mutableListOf<PreferenceDelegateProvider>()

    fun <T : PreferenceDelegateProvider> registerProvider(providerF: (SharedPreferences) -> T): T {
        val provider = providerF(shared)
        providers.add(provider)
        return provider
    }

    private fun <T : PreferenceDelegateProvider> T.register() = this.apply {
        registerProvider { this }
    }

    val internal = Internal(shared)
    val general = General(shared).register()
    val profile = Profile(shared).register()
    val keyboard = Keyboard(shared).register()
    val floatingKeyboard = registerProvider(::FloatingKeyboardPrefs)
    val candidates = Candidates(shared).register()
    val clipboard = Clipboard(shared).register()
    val advanced = Advanced(shared).register()

    @Keep
    private val onSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null) return@OnSharedPreferenceChangeListener
            providers.forEach {
                it.notifyChange(key)
            }
        }

    companion object {
        private var defaultInstance: AppPrefs? = null

        fun initDefault(sharedPreferences: SharedPreferences): AppPrefs {
            val instance = AppPrefs(sharedPreferences)
            defaultInstance = instance
            sharedPreferences.registerOnSharedPreferenceChangeListener(
                defaultInstance().onSharedPreferenceChangeListener,
            )
            return instance
        }

        fun defaultInstance(): AppPrefs = defaultInstance
            ?: throw UninitializedPropertyAccessException(
                """
                    Default preferences not initialized! Make sure to call initDefault()
                    before accessing the default preferences.
                """.trimIndent(),
            )
    }

    class Internal(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {
        companion object {
            const val PID = "general__pid"
        }

        val pid = int(PID, 0)
    }

    class General(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared, R.string.general) {
        companion object {
            const val INLINE_PREEDIT_MODE = "inline_preedit_mode"
            const val ASCII_SWITCH_TIPS = "ascii_switch_tips"
            const val INLINE_SUGGESTIONS = "inline_suggestions"
            const val PREFERRED_VOICE_INPUT = "preferred_voice_input"
            const val SHARED_INPUT_STATE = "shared_input_state"
            const val RESPECT_PRIVATE_INPUT = "respect_private_input"
        }

        enum class SharedInputState(override val stringRes: Int) : PreferenceDelegateEnum {
            GLOBAL(R.string.shared_input_state_global),
            PER_APP(R.string.shared_input_state_per_app),
            ;

            fun isPerApp() = this == PER_APP
        }

        val inlinePreeditMode = enum(
            R.string.inline_preedit_mode,
            INLINE_PREEDIT_MODE,
            InlinePreeditMode.DISABLE,
            icon = R.drawable.ic_sym_edit_note_24,
            section = R.string.section_typing,
        )
        val asciiSwitchTips = switch(
            R.string.ascii_switch_tips,
            ASCII_SWITCH_TIPS,
            true,
            icon = R.drawable.ic_sym_chat_bubble_24,
            section = R.string.section_typing,
        )
        val inlineSuggestions = switch(
            R.string.inline_suggestions,
            INLINE_SUGGESTIONS,
            true,
            icon = R.drawable.ic_sym_lightbulb_24,
            section = R.string.section_typing,
        )
        val respectPrivateInput = switch(
            R.string.respect_private_input,
            RESPECT_PRIVATE_INPUT,
            true,
            R.string.respect_private_input_summary,
            icon = R.drawable.ic_sym_visibility_off_24,
            section = R.string.section_typing,
        )
        val sharedInputState = enum(
            R.string.shared_input_state,
            SHARED_INPUT_STATE,
            SharedInputState.GLOBAL,
            icon = R.drawable.ic_sym_sync_alt_24,
            section = R.string.section_sharing,
        )

        val preferredVoiceInput = list(
            R.string.preferred_voice_input,
            PREFERRED_VOICE_INPUT,
            "",
            { InputMethodUtils.voiceInputMethods().map { it.first.packageName } },
            { ctx ->
                InputMethodUtils.voiceInputMethods().map { it.first.loadLabel(ctx.packageManager) }
            },
            icon = R.drawable.ic_sym_mic_24,
            section = R.string.section_voice_input,
        )
    }

    /**
     *  Wrapper class of keyboard settings.
     */
    class Keyboard(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared, R.string.virtual_keyboard) {
        companion object {
            const val LANDSCAPE_MODE = "keyboard_landscape_mode"
            const val SPLIT_SPACE_PERCENT = "keyboard_split_space"

            const val USE_SOFT_CURSOR = "use_soft_cursor"
            const val HIDE_INPUT_BAR = "hide_input_bar"
            const val HIDE_KEY_SYMBOL = "hide_key_symbol"
            const val HIDE_KEY_HINT = "hide_key_hint"

            const val SOUND_ON_KEYPRESS = "sound_on_keypress"
            const val KEY_SOUND_VOLUME = "sound_volume"
            const val USE_CUSTOM_SOUND_EFFECT = "custom_sound_effect_enabled"
            const val CUSTOM_SOUND_EFFECT = "custom_sound_effect_name"
            const val VIBRATE_ON_KEY_PRESS = "vibrate_on_key_press"
            const val VIBRATE_ON_KEY_RELEASE = "vibrate_on_key_release"
            const val VIBRATE_ON_KEY_REPEAT = "vibrate_on_key_repeat"
            const val VIBRATION_DURATION = "vibration_duration"
            const val VIBRATION_AMPLITUDE = "vibration_amplitude"
            const val SPEAK_ON_KEYPRESS = "speak_on_keypress"
            const val SPEAK_ON_COMMIT = "speak_on_commit"
            const val POPUP_ON_KEY_PRESS = "show_key_popup"
            const val EXPAND_KEYPRESS_AREA = "expand_keypress_area"
            const val SWIPE_TRAVEL = "key_swipe_travel"
            const val SWIPE_VELOCITY = "key_swipe_velocity"
            const val LONG_PRESS_TIMEOUT = "key_long_press_timeout"
            const val REPEAT_INTERVAL = "key_repeat_interval"
            const val DOUBLE_TAP_TIMEOUT = "key_double_tap_timeout"
            const val SLIDE_STEP_SIZE = "key_slide_step_size"

            const val HOOK_CTRL_A = "hook_ctrl_a"
            const val HOOK_CTRL_CV = "hook_ctrl_cv"
            const val HOOK_CTRL_LR = "hook_ctrl_lr"
            const val HOOK_CTRL_ZY = "hook_ctrl_zy"
            const val HOOK_SHIFT_SPACE = "hook_shift_space"
            const val HOOK_SHIFT_NUM = "hook_shift_num"
            const val HOOK_SHIFT_SYMBOL = "hook_shift_symbol"
            const val HOOK_SHIFT_ARROW = "hook_shift_arrow"

            const val MAX_SPAN_COUNT = "max_span_count"
            const val MAX_SPAN_COUNT_LANDSCAPE = "max_span_count_landscape"
            const val HORIZONTAL_CANDIDATE_MODE = "horizontal_candidate_mode"
        }

        enum class LandscapeMode(override val stringRes: Int) : PreferenceDelegateEnum {
            NEVER(R.string.never),
            LANDSCAPE(R.string.landscape_only),
            WIDE(R.string.wide_or_landscape),
            ALWAYS(R.string.always),
        }

        val landscapeMode =
            enum(
                R.string.enable_landscape_mode,
                LANDSCAPE_MODE,
                LandscapeMode.NEVER,
                icon = R.drawable.ic_sym_screen_rotation_24,
                section = R.string.section_layout,
            )
        val splitSpacePercent =
            int(
                R.string.split_space_percent,
                SPLIT_SPACE_PERCENT,
                100,
                0,
                200,
                "%",
                icon = R.drawable.ic_sym_space_bar_24,
                section = R.string.section_layout,
            )

        val expandKeypressArea = switch(
            R.string.expand_keypress_area_to_edge,
            EXPAND_KEYPRESS_AREA,
            false,
            icon = R.drawable.ic_sym_open_in_full_24,
            section = R.string.section_layout,
        )

        val horizontalCandidateMode =
            enum(
                R.string.horizontal_candidate_style,
                HORIZONTAL_CANDIDATE_MODE,
                CompactCandidateMode.NEVER_FILL,
                icon = R.drawable.ic_sym_view_carousel_24,
                section = R.string.section_layout,
            )

        val maxSpanCount =
            int(
                R.string.max_span_count,
                MAX_SPAN_COUNT,
                6,
                1,
                10,
                icon = R.drawable.ic_sym_grid_view_24,
                section = R.string.section_layout,
                enableUiOn = {
                    shared.getString(HORIZONTAL_CANDIDATE_MODE, null) ==
                        CompactCandidateMode.AUTO_FILL.name
                },
            )

        val maxSpanCountLandscape =
            int(
                R.string.max_span_count_landscape,
                MAX_SPAN_COUNT_LANDSCAPE,
                8,
                4,
                12,
                icon = R.drawable.ic_sym_grid_view_24,
                section = R.string.section_layout,
                enableUiOn = {
                    shared.getString(HORIZONTAL_CANDIDATE_MODE, null) ==
                        CompactCandidateMode.AUTO_FILL.name
                },
            )

        val useSoftCursor = switch(
            R.string.use_soft_cursor,
            USE_SOFT_CURSOR,
            true,
            icon = R.drawable.ic_sym_edit_24,
            section = R.string.section_indicators,
        )

        val hideInputBar = switch(
            R.string.hide_input_bar,
            HIDE_INPUT_BAR,
            false,
            icon = R.drawable.ic_sym_visibility_off_24,
            section = R.string.section_indicators,
        )
        val hideKeySymbol = switch(
            R.string.hide_key_symbol,
            HIDE_KEY_SYMBOL,
            false,
            icon = R.drawable.ic_sym_text_fields_24,
            section = R.string.section_indicators,
        )
        val hideKeyHint = switch(
            R.string.hide_key_hint,
            HIDE_KEY_HINT,
            false,
            icon = R.drawable.ic_sym_keyboard_24,
            section = R.string.section_indicators,
        )
        val popupOnKeyPress = switch(
            R.string.popup_on_key_press,
            POPUP_ON_KEY_PRESS,
            false,
            icon = R.drawable.ic_sym_chat_bubble_24,
            section = R.string.section_indicators,
        )

        val soundOnKeyPress = switch(
            R.string.sound_on_keypress,
            SOUND_ON_KEYPRESS,
            false,
            icon = R.drawable.ic_sym_volume_up_24,
            section = R.string.section_sound,
        )
        val soundVolume = int(
            R.string.sound_volume,
            KEY_SOUND_VOLUME,
            10,
            0,
            100,
            "%",
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_graphic_eq_24,
            section = R.string.section_sound,
        ) { soundOnKeyPress.getValue() }
        val useCustomSoundEffect = switch(
            R.string.custom_sound_effect_enabled,
            USE_CUSTOM_SOUND_EFFECT,
            false,
            icon = R.drawable.ic_sym_music_note_24,
            section = R.string.section_sound,
        ) { soundOnKeyPress.getValue() }
        val customSoundEffect = string(
            R.string.custom_sound_effect_name,
            CUSTOM_SOUND_EFFECT,
            "",
            icon = R.drawable.ic_sym_library_music_24,
            section = R.string.section_sound,
        ) { soundOnKeyPress.getValue() && useCustomSoundEffect.getValue() }

        val vibrateOnKeyPress = switch(
            R.string.vibrate_on_key_press,
            VIBRATE_ON_KEY_PRESS,
            false,
            icon = R.drawable.ic_sym_vibration_24,
            section = R.string.section_vibration,
        )
        val vibrateOnKeyRelease = switch(
            R.string.vibrate_on_key_release,
            VIBRATE_ON_KEY_RELEASE,
            false,
            icon = R.drawable.ic_sym_vibration_24,
            section = R.string.section_vibration,
        ) { vibrateOnKeyPress.getValue() }
        val vibrateOnKeyRepeat = switch(
            R.string.vibrate_on_key_repeat,
            VIBRATE_ON_KEY_REPEAT,
            false,
            icon = R.drawable.ic_sym_vibration_24,
            section = R.string.section_vibration,
        ) { vibrateOnKeyPress.getValue() }
        val vibrationDuration = int(
            R.string.vibration_duration,
            VIBRATION_DURATION,
            0,
            0,
            100,
            "ms",
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_timer_24,
            section = R.string.section_vibration,
        ) { vibrateOnKeyPress.getValue() }
        val vibrationAmplitude = int(
            R.string.vibration_amplitude,
            VIBRATION_AMPLITUDE,
            0,
            0,
            255,
            defaultLabel = R.string.system_default,
            icon = R.drawable.ic_sym_tune_24,
            section = R.string.section_vibration,
        ) { vibrateOnKeyPress.getValue() }

        val speakOnKeyPress = switch(
            R.string.speak_on_keypress,
            SPEAK_ON_KEYPRESS,
            false,
            icon = R.drawable.ic_sym_record_voice_over_24,
            section = R.string.section_speech,
        )
        val speakOnCommit = switch(
            R.string.speak_on_commit,
            SPEAK_ON_COMMIT,
            false,
            icon = R.drawable.ic_sym_record_voice_over_24,
            section = R.string.section_speech,
        )

        val swipeTravel = int(
            R.string.key_swipe_travel,
            SWIPE_TRAVEL,
            60,
            0,
            400,
            "dp",
            10,
            R.string.disable,
            useMinAsDefault = true,
            icon = R.drawable.ic_sym_swipe_24,
            section = R.string.section_gestures,
        )

        val swipeVelocity = int(
            R.string.key_swipe_velocity,
            SWIPE_VELOCITY,
            0,
            0,
            10000,
            "dp/s",
            100,
            R.string.disable,
            icon = R.drawable.ic_sym_speed_24,
            section = R.string.section_gestures,
        )

        val slideStepSize = int(
            R.string.key_slide_step_size,
            SLIDE_STEP_SIZE,
            24,
            1,
            100,
            "dp",
            icon = R.drawable.ic_sym_open_with_24,
            section = R.string.section_gestures,
        )

        val longPressTimeout = int(
            R.string.key_long_press_timeout,
            LONG_PRESS_TIMEOUT,
            300,
            100,
            1000,
            "ms",
            10,
            icon = R.drawable.ic_sym_timer_24,
            section = R.string.section_gestures,
        )

        val repeatInterval = int(
            R.string.key_repeat_interval,
            REPEAT_INTERVAL,
            30,
            10,
            100,
            "ms",
            10,
            icon = R.drawable.ic_sym_repeat_24,
            section = R.string.section_gestures,
        )

        val doubleTapTimeout = int(
            R.string.key_double_tap_timeout,
            DOUBLE_TAP_TIMEOUT,
            300,
            100,
            1000,
            "ms",
            10,
            icon = R.drawable.ic_sym_timer_24,
            section = R.string.section_gestures,
        )

        val hookCtrlA = switch(
            R.string.hook_ctrl_a,
            HOOK_CTRL_A,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookCtrlCV = switch(
            R.string.hook_ctrl_cv,
            HOOK_CTRL_CV,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookCtrlLR = switch(
            R.string.hook_ctrl_lr,
            HOOK_CTRL_LR,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookCtrlZY = switch(
            R.string.hook_ctrl_zy,
            HOOK_CTRL_ZY,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookShiftSpace = switch(
            R.string.hook_shift_space,
            HOOK_SHIFT_SPACE,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookShiftNum = switch(
            R.string.hook_shift_num,
            HOOK_SHIFT_NUM,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookShiftSymbol = switch(
            R.string.hook_shift_symbol,
            HOOK_SHIFT_SYMBOL,
            false,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
        val hookShiftArrow = switch(
            R.string.hook_shift_arrow,
            HOOK_SHIFT_ARROW,
            true,
            icon = R.drawable.ic_sym_link_24,
            section = R.string.section_key_hooks,
        )
    }

    class Candidates(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared, R.string.candidates_window) {
        companion object {
            const val MODE = "show_candidates_window"
            const val LAYOUT = "candidates_layout"
            const val POSITION = "candidates_window_position"
        }

        val mode = enum(
            R.string.show_candidates_window,
            MODE,
            PopupCandidatesMode.DISABLED,
            icon = R.drawable.ic_sym_view_agenda_24,
            section = R.string.section_display,
        )
        val layout = enum(
            R.string.candidates_layout,
            LAYOUT,
            PopupCandidatesLayout.AUTOMATIC,
            icon = R.drawable.ic_sym_dashboard_24,
            section = R.string.section_display,
        )
        val position = enum(
            R.string.candidates_window_position,
            POSITION,
            PopupPosition.BOTTOM_LEFT,
            icon = R.drawable.ic_sym_pin_drop_24,
            section = R.string.section_position,
        )
    }

    /**
     *  Wrapper class of profile settings.
     */
    class Profile(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {

        companion object {
            const val EXTERNAL_RIME_TREE_URI = "profile_external_rime_tree_uri"
            const val DATA_STORAGE_MODE = "profile_data_storage_mode"
            const val PERIODIC_BACKGROUND_SYNC = "periodic_background_sync"
            const val PERIODIC_BACKGROUND_SYNC_INTERVAL = "periodic_background_sync_interval"
            const val LAST_BACKGROUND_SYNC_STATUS = "last_background_sync_status"
            const val LAST_BACKGROUND_SYNC_TIME = "last_background_sync_time"
        }

        val dataStorageMode = enum(
            R.string.data_storage_mode,
            DATA_STORAGE_MODE,
            DataStorageMode.EXTERNAL_SYNC,
            icon = R.drawable.ic_sym_storage_24,
            section = R.string.storage,
        )
        val externalRimeTreeUri = string(EXTERNAL_RIME_TREE_URI, "")
        val periodicBackgroundSync = bool(PERIODIC_BACKGROUND_SYNC, false)
        val periodicBackgroundSyncInterval = int(PERIODIC_BACKGROUND_SYNC_INTERVAL, 30)
        val lastBackgroundSyncStatus = bool(LAST_BACKGROUND_SYNC_STATUS, false)
        val lastBackgroundSyncTime = long(LAST_BACKGROUND_SYNC_TIME, 0L)
    }

    class Clipboard(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared, R.string.clipboard) {
        companion object {
            const val CLIPBOARD_LISTENING = "clipboard_listening"
            const val CLIPBOARD_LIMIT = "clipboard_clipboard_limit"
            const val CLIPBOARD_COMPARE_RULES = "clipboard_clipboard_compare"
            const val CLIPBOARD_OUTPUT_RULES = "clipboard_clipboard_output"
            const val CLIPBOARD_SUGGESTION = "clipboard_suggestion"
            const val CLIPBOARD_SUGGESTION_TIMEOUT = "clipboard_suggestion_timeout"
            const val CLIPBOARD_RETURN_AFTER_PASTE = "clipboard_return_after_paste"
            const val CLIPBOARD_MASK_SENSITIVE = "clipboard_mask_sensitive"
        }
        val clipboardListening = switch(
            R.string.clipboard_listening,
            CLIPBOARD_LISTENING,
            true,
            icon = R.drawable.ic_sym_content_paste_24,
            section = R.string.section_capture,
        )
        val clipboardMaskSensitive = switch(
            R.string.clipboard_mask_sensitive,
            CLIPBOARD_MASK_SENSITIVE,
            true,
            icon = R.drawable.ic_sym_visibility_off_24,
            section = R.string.section_capture,
        ) { clipboardListening.getValue() }
        val clipboardLimit = int(
            R.string.clipboard_limit,
            CLIPBOARD_LIMIT,
            10,
            icon = R.drawable.ic_sym_numbers_24,
            section = R.string.section_history,
        ) { clipboardListening.getValue() }
        val clipboardSuggestion = switch(
            R.string.clipboard_suggestion,
            CLIPBOARD_SUGGESTION,
            true,
            icon = R.drawable.ic_sym_lightbulb_24,
            section = R.string.section_suggestions,
        ) { clipboardListening.getValue() }
        val clipboardSuggestionTimeout = int(
            R.string.clipboard_suggestion_timeout,
            CLIPBOARD_SUGGESTION_TIMEOUT,
            20,
            0,
            100,
            "s",
            icon = R.drawable.ic_sym_timer_24,
            section = R.string.section_suggestions,
        ) { clipboardListening.getValue() && clipboardSuggestion.getValue() }
        val clipboardReturnAfterPaste = switch(
            R.string.clipboard_return_after_paste,
            CLIPBOARD_RETURN_AFTER_PASTE,
            true,
            icon = R.drawable.ic_sym_keyboard_return_24,
            section = R.string.section_suggestions,
        ) { clipboardListening.getValue() }
        val clipboardCompareRules = editText(
            R.string.clipboard_compare_rules,
            CLIPBOARD_COMPARE_RULES,
            "",
            R.string.a_regular_expression_per_line,
            icon = R.drawable.ic_sym_rule_24,
            section = R.string.section_rules,
        ) { clipboardListening.getValue() }
        val clipboardOutputRules = editText(
            R.string.clipboard_output_rules,
            CLIPBOARD_OUTPUT_RULES,
            "",
            R.string.a_regular_expression_per_line,
            icon = R.drawable.ic_sym_output_24,
            section = R.string.section_rules,
        ) { clipboardListening.getValue() }
    }

    class Advanced(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared, R.string.advanced) {
        companion object {
            const val UI_MODE = "ui_mode"
            const val SHOW_APP_ICON = "show_app_icon"
            const val IGNORE_SYSTEM_GESTURE_INSETS = "ignore_system_gesture_insets"
            const val DYNAMIC_COLOR = "dynamic_color"
        }

        enum class UiMode(override val stringRes: Int) : PreferenceDelegateEnum {
            AUTO(R.string.automatic),
            LIGHT(R.string.light),
            DARK(R.string.dark),
        }

        val uiMode = enum(
            R.string.ui_mode,
            UI_MODE,
            UiMode.AUTO,
            icon = R.drawable.ic_sym_dark_mode_24,
            section = R.string.section_appearance,
        )
        val dynamicColor = switch(
            R.string.dynamic_color,
            DYNAMIC_COLOR,
            true,
            R.string.dynamic_color_summary,
            icon = R.drawable.ic_sym_palette_24,
            section = R.string.section_appearance,
        )
        val showAppIcon = switch(
            R.string.show_app_icon,
            SHOW_APP_ICON,
            true,
            R.string.only_available_on_some_roms,
            icon = R.drawable.ic_sym_apps_24,
            section = R.string.section_system,
        )
        val ignoreSystemGestureInsets = switch(
            R.string.ignore_system_gesture_insets,
            IGNORE_SYSTEM_GESTURE_INSETS,
            false,
            icon = R.drawable.ic_sym_gesture_24,
            section = R.string.section_system,
        )
    }

    fun syncToDeviceEncryptedStorage() {
        val ctx = appContext.createDeviceProtectedStorageContext()
        val sp = ctx.defaultSharedPreferences()
        sp.edit {
            listOf(
                keyboard,
                floatingKeyboard,
                candidates,
                clipboard,
            ).forEach { category ->
                category.preferenceDelegates.forEach {
                    it.value.putValueTo(this@edit)
                }
            }
        }
    }
}
