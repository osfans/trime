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
            CompactCandidateMode.fromLegacy(
                sharedPreferences.getString(Keyboard.HORIZONTAL_CANDIDATE_MODE, null),
            )?.let { mode ->
                sharedPreferences.edit {
                    putString(Keyboard.HORIZONTAL_CANDIDATE_MODE, mode.name)
                }
            }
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
    ) : PreferenceDelegateOwner(shared) {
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

        val inlinePreeditMode = enum(INLINE_PREEDIT_MODE, InlinePreeditMode.DISABLE)
        val asciiSwitchTips = bool(ASCII_SWITCH_TIPS, true)
        val inlineSuggestions = bool(INLINE_SUGGESTIONS, true)
        val respectPrivateInput = bool(RESPECT_PRIVATE_INPUT, true)
        val sharedInputState = enum(SHARED_INPUT_STATE, SharedInputState.GLOBAL)
        val preferredVoiceInput = string(PREFERRED_VOICE_INPUT, "")
    }

    /**
     *  Wrapper class of keyboard settings.
     */
    class Keyboard(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {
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

        val landscapeMode = enum(LANDSCAPE_MODE, LandscapeMode.NEVER)
        val splitSpacePercent = int(SPLIT_SPACE_PERCENT, 100)
        val expandKeypressArea = bool(EXPAND_KEYPRESS_AREA, false)
        val horizontalCandidateMode = enum(HORIZONTAL_CANDIDATE_MODE, CompactCandidateMode.NEVER_FILL)
        val maxSpanCount = int(MAX_SPAN_COUNT, 6)
        val maxSpanCountLandscape = int(MAX_SPAN_COUNT_LANDSCAPE, 8)

        val useSoftCursor = bool(USE_SOFT_CURSOR, true)
        val hideInputBar = bool(HIDE_INPUT_BAR, false)
        val hideKeySymbol = bool(HIDE_KEY_SYMBOL, false)
        val hideKeyHint = bool(HIDE_KEY_HINT, false)
        val popupOnKeyPress = bool(POPUP_ON_KEY_PRESS, false)

        val soundOnKeyPress = bool(SOUND_ON_KEYPRESS, false)
        val soundVolume = int(KEY_SOUND_VOLUME, 10)
        val useCustomSoundEffect = bool(USE_CUSTOM_SOUND_EFFECT, false)
        val customSoundEffect = string(CUSTOM_SOUND_EFFECT, "")

        val vibrateOnKeyPress = bool(VIBRATE_ON_KEY_PRESS, false)
        val vibrateOnKeyRelease = bool(VIBRATE_ON_KEY_RELEASE, false)
        val vibrateOnKeyRepeat = bool(VIBRATE_ON_KEY_REPEAT, false)
        val vibrationDuration = int(VIBRATION_DURATION, 0)
        val vibrationAmplitude = int(VIBRATION_AMPLITUDE, 0)

        val speakOnKeyPress = bool(SPEAK_ON_KEYPRESS, false)
        val speakOnCommit = bool(SPEAK_ON_COMMIT, false)

        val swipeTravel = int(SWIPE_TRAVEL, 60)
        val swipeVelocity = int(SWIPE_VELOCITY, 0)
        val slideStepSize = int(SLIDE_STEP_SIZE, 24)
        val longPressTimeout = int(LONG_PRESS_TIMEOUT, 300)
        val repeatInterval = int(REPEAT_INTERVAL, 30)
        val doubleTapTimeout = int(DOUBLE_TAP_TIMEOUT, 300)

        val hookCtrlA = bool(HOOK_CTRL_A, false)
        val hookCtrlCV = bool(HOOK_CTRL_CV, false)
        val hookCtrlLR = bool(HOOK_CTRL_LR, false)
        val hookCtrlZY = bool(HOOK_CTRL_ZY, false)
        val hookShiftSpace = bool(HOOK_SHIFT_SPACE, false)
        val hookShiftNum = bool(HOOK_SHIFT_NUM, false)
        val hookShiftSymbol = bool(HOOK_SHIFT_SYMBOL, false)
        val hookShiftArrow = bool(HOOK_SHIFT_ARROW, true)
    }

    class Candidates(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {
        companion object {
            const val MODE = "show_candidates_window"
            const val LAYOUT = "candidates_layout"
            const val POSITION = "candidates_window_position"
        }

        val mode = enum(MODE, PopupCandidatesMode.DISABLED)
        val layout = enum(LAYOUT, PopupCandidatesLayout.AUTOMATIC)
        val position = enum(POSITION, PopupPosition.BOTTOM_LEFT)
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

        val dataStorageMode = enum(DATA_STORAGE_MODE, DataStorageMode.EXTERNAL_SYNC)
        val externalRimeTreeUri = string(EXTERNAL_RIME_TREE_URI, "")
        val periodicBackgroundSync = bool(PERIODIC_BACKGROUND_SYNC, false)
        val periodicBackgroundSyncInterval = int(PERIODIC_BACKGROUND_SYNC_INTERVAL, 30)
        val lastBackgroundSyncStatus = bool(LAST_BACKGROUND_SYNC_STATUS, false)
        val lastBackgroundSyncTime = long(LAST_BACKGROUND_SYNC_TIME, 0L)
    }

    class Clipboard(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {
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
        val clipboardListening = bool(CLIPBOARD_LISTENING, true)
        val clipboardMaskSensitive = bool(CLIPBOARD_MASK_SENSITIVE, true)
        val clipboardLimit = int(CLIPBOARD_LIMIT, 10)
        val clipboardSuggestion = bool(CLIPBOARD_SUGGESTION, true)
        val clipboardSuggestionTimeout = int(CLIPBOARD_SUGGESTION_TIMEOUT, 20)
        val clipboardReturnAfterPaste = bool(CLIPBOARD_RETURN_AFTER_PASTE, true)
        val clipboardCompareRules = string(CLIPBOARD_COMPARE_RULES, "")
        val clipboardOutputRules = string(CLIPBOARD_OUTPUT_RULES, "")
    }

    class Advanced(
        shared: SharedPreferences,
    ) : PreferenceDelegateOwner(shared) {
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

        val uiMode = enum(UI_MODE, UiMode.AUTO)
        val dynamicColor = bool(DYNAMIC_COLOR, true)
        val showAppIcon = bool(SHOW_APP_ICON, true)
        val ignoreSystemGestureInsets = bool(IGNORE_SYSTEM_GESTURE_INSETS, false)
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
