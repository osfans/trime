/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.content.Context
import android.view.KeyEvent
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.model.TextKeyboard
import com.osfans.trime.data.theme.model.orAbsent
import com.osfans.trime.ime.keyboard.KeyboardPrefs.isLandscapeMode
import splitties.bitflags.hasFlag
import splitties.dimensions.dp

/** 從YAML中加載鍵盤配置，包含多個[按鍵][Key]。  */
@Suppress("ktlint:standard:property-naming")
class Keyboard(
    private val context: Context,
    private val theme: Theme,
    internal val allowedWidth: Int,
    selfConfig: TextKeyboard? = null,
    private val floating: Boolean = false,
    private val floatingScalePercent: Int = 100,
) {

    /** 按鍵默認水平間距  */
    internal val horizontalGap: Int =
        resolvePositive(selfConfig?.horizontalGap, theme.style.horizontalGap) { context.dp(it) }

    /** 默認鍵高 (NOTE: 无需 dp 转换，会被 keyboardHeight 等比例缩放) */
    private val keyHeight: Int =
        resolvePositive(selfConfig?.height?.toInt(), theme.style.keyHeight)

    /** 默認行距  */
    internal val verticalGap: Int =
        resolvePositive(selfConfig?.verticalGap, theme.style.verticalGap) { context.dp(it) }

    /** 默認按鍵圓角半徑  */
    val roundCorner: Float =
        resolveNonNegative(selfConfig?.roundCorner, theme.style.roundCorner)

    /** 默認按鍵邊框寬度  */
    val keyBorder: Int =
        resolveNonNegative(selfConfig?.keyBorder, theme.style.keyBorder)

    /** 鍵盤的Shift鍵  */
    var mShiftKey: Key? = null
    var mCtrlKey: Key? = null
    var mAltKey: Key? = null
    var mMetaKey: Key? = null
    var mSymKey: Key? = null

    /** List of keys in this keyboard  */
    private val mKeys = mutableListOf<Key>()
    val appearanceStateKeys = mutableListOf<Key>()
    var modifier = 0
        private set

    var firstPressedKeyIndex: Int = -1

    /** Keyboard default ascii mode  */
    val asciiMode = selfConfig?.asciiMode == 1
    val resetAsciiMode = selfConfig?.resetAsciiMode ?: true
    var lastAsciiMode: Boolean = asciiMode

    val landscapeKeyboard: String? = selfConfig?.landscapeKeyboard
    private val preferredSplitPercent by AppPrefs.defaultInstance().keyboard.splitSpacePercent
    private val landscapePercent =
        resolvePositive(selfConfig?.landscapeSplitPercent, preferredSplitPercent)

    private val labelTransform = selfConfig?.labelTransform ?: TextKeyboard.LabelTransform.NONE
    val isLock = selfConfig?.lock ?: false // 切換程序時記憶鍵盤
    val asciiKeyboard: String? = selfConfig?.asciiKeyboard // 英文鍵盤

    /**
     * The floating card always uses the portrait variant, in both orientations,
     * so its default layout matches the docked portrait keyboard.
     */
    private val useLandscapeLayout = !floating && context.isLandscapeMode()

    private val resolvedKeyboardHeight: Int =
        resolvePositive(
            selfConfig?.let {
                pickLandscape(it.keyboardHeight, it.keyboardHeightLand, useLandscapeLayout)
            },
            pickLandscape(
                theme.style.keyboardHeight,
                theme.style.keyboardHeightLand,
                useLandscapeLayout,
            ),
        ) { context.dp(it) }

    /** Whether this keyboard was laid out for the floating card. */
    val isFloatingLayout: Boolean get() = floating

    /** Key area height before the floating scale is applied. */
    val unscaledKeyboardHeight: Int get() = resolvedKeyboardHeight

    val keyboardHeight: Int =
        if (floating) {
            FloatingKeyboardGeometry.floatingKeyHeight(
                keyboardHeight = resolvedKeyboardHeight,
                scalePercent = floatingScalePercent,
            )
        } else {
            resolvedKeyboardHeight
        }

    private val expandKeypressArea: Boolean by AppPrefs.defaultInstance().keyboard.expandKeypressArea

    private val keyDefs: List<TextKeyboard.TextKey> = selfConfig?.keys.orEmpty()
    private val keyboardKeyWidth: Float = selfConfig?.width?.takeIf { it > 0f } ?: theme.style.keyWidth
    private val maxColumns: Int = if (selfConfig?.columns == -1) Int.MAX_VALUE else selfConfig?.columns ?: Int.MAX_VALUE
    private val isSplit: Boolean = !floating && context.isLandscapeMode() && landscapePercent > 0
    private val splitRatio: Float = if (isSplit) landscapePercent / 100f else 0f

    internal fun computeLayout(): KeyboardLayoutResult = KeyboardLayout.compute(
        keyDefs = keyDefs,
        allowedWidth = allowedWidth,
        keyHeight = keyHeight,
        keyboardHeight = keyboardHeight,
        keyboardKeyWidth = keyboardKeyWidth,
        maxColumns = maxColumns,
        split = isSplit,
        splitRatio = splitRatio,
        expandKeypressArea = expandKeypressArea,
    )

    init {
        keyDefs.forEach { textKey ->
            if (textKey.click.orAbsent == null) return@forEach
            val key = Key(this, theme, textKey)
            key.keyTextOffsetX = resolveOffset(textKey.keyTextOffsetX, selfConfig?.keyTextOffsetX ?: 0f, theme.style.keyTextOffsetX)
            key.keyTextOffsetY = resolveOffset(textKey.keyTextOffsetY, selfConfig?.keyTextOffsetY ?: 0f, theme.style.keyTextOffsetY)
            key.keySymbolOffsetX = resolveOffset(textKey.keySymbolOffsetX, selfConfig?.keySymbolOffsetX ?: 0f, theme.style.keySymbolOffsetX)
            key.keySymbolOffsetY = resolveOffset(textKey.keySymbolOffsetY, selfConfig?.keySymbolOffsetY ?: 0f, theme.style.keySymbolOffsetY)
            key.keyHintOffsetX = resolveOffset(textKey.keyHintOffsetX, selfConfig?.keyHintOffsetX ?: 0f, theme.style.keyHintOffsetX)
            key.keyHintOffsetY = resolveOffset(textKey.keyHintOffsetY, selfConfig?.keyHintOffsetY ?: 0f, theme.style.keyHintOffsetY)
            key.keyPressOffsetX = resolveOffset(textKey.keyPressOffsetX, selfConfig?.keyPressOffsetX ?: 0f, theme.style.keyPressOffsetX)
            key.keyPressOffsetY = resolveOffset(textKey.keyPressOffsetY, selfConfig?.keyPressOffsetY ?: 0f, theme.style.keyPressOffsetY)
            mKeys.add(key)
        }
    }

    fun setModifierKey(
        c: Int,
        key: Key?,
    ) {
        when (c) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                mShiftKey = key
            }

            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> {
                mCtrlKey = key
            }

            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> {
                mMetaKey = key
            }

            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> {
                mAltKey = key
            }

            KeyEvent.KEYCODE_SYM -> {
                mSymKey = key
            }
        }
    }

    val keys: List<Key>
        get() = mKeys

    private fun setModifier(
        mask: Int,
        value: Boolean,
    ): Boolean {
        if (modifier.hasFlag(mask) == value) return false
        modifier = if (value) modifier or mask else modifier and mask.inv()
        return true
    }

    val isShifted: Boolean
        get() = modifier.hasFlag(KeyEvent.META_SHIFT_ON) || mShiftKey?.isOn == true

    val isOnlyShiftOn: Boolean
        get() =
            isShifted &&
                !modifier.hasFlag(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON or KeyEvent.META_SYM_ON or KeyEvent.META_META_ON)

    /** 方向键触发光标移动时是否暂时保持 Shift 状态（用于 hook_shift_arrow） */
    var isShiftHooked = false
        private set

    fun setShiftHooked(hooked: Boolean) {
        isShiftHooked = hooked
    }

    /**
     * 设置Shift键状态（用于自动大写）
     *
     * @param on 是否锁定Shift键
     * @param shifted 是否按下Shift键
     * @return Shift键状态是否改变
     */
    fun setShifted(
        on: Boolean,
        shifted: Boolean,
    ): Boolean {
        mShiftKey?.setOn(on)
        return setModifier(KeyEvent.META_SHIFT_ON, shifted)
    }

    /**
     * 设置修饰键的状态
     *
     * @param on 是否锁定修饰键
     * @param keycode 修饰键的 KeyEvent 掩码
     * @return 修饰键状态是否改变
     */
    fun clickModifierKey(
        on: Boolean,
        keycode: Int,
    ): Boolean {
        val keyDown = !modifier.hasFlag(keycode)
        val modifierKey =
            when (keycode) {
                KeyEvent.META_SHIFT_ON -> mShiftKey
                KeyEvent.META_ALT_ON -> mAltKey
                KeyEvent.META_CTRL_ON -> mCtrlKey
                KeyEvent.META_META_ON -> mMetaKey
                KeyEvent.KEYCODE_SYM -> mSymKey
                else -> null
            }
        val keepOn = modifierKey?.setOn(on) ?: on
        return if (on) setModifier(keycode, keepOn) else setModifier(keycode, keyDown)
    }

    fun resetShift() {
        mShiftKey?.setOn(false)
        setModifier(KeyEvent.META_SHIFT_ON, false)
        // A pending arrow hook must not outlive the Shift state it protected.
        setShiftHooked(false)
    }

    fun refreshModifier(): Boolean {
        // 这里改为了一次性重置全部修饰键状态并返回TRUE刷新UI，可能有bug
        var result = false
        if (mShiftKey != null && !mShiftKey!!.isOn) result = result || setModifier(KeyEvent.META_SHIFT_ON, false)
        if (mAltKey != null && !mAltKey!!.isOn) result = result || setModifier(KeyEvent.META_ALT_ON, false)
        if (mCtrlKey != null && !mCtrlKey!!.isOn) result = result || setModifier(KeyEvent.META_CTRL_ON, false)
        if (mMetaKey != null && !mMetaKey!!.isOn) result = result || setModifier(KeyEvent.META_META_ON, false)
        if (mSymKey != null && !mSymKey!!.isOn) result = result || setModifier(KeyEvent.KEYCODE_SYM, false)
        return result
    }

    val isLabelUppercase: Boolean
        get() = labelTransform == TextKeyboard.LabelTransform.UPPERCASE

    companion object {
        const val EDGE_LEFT = 0x01
        const val EDGE_RIGHT = 0x02
        const val EDGE_TOP = 0x04
        const val EDGE_BOTTOM = 0x08

        /** Number of key widths from current touch point to search for nearest keys.  */
        const val SEARCH_DISTANCE = 1.4f
    }
}

/** Positive-wins cascade for gaps and heights: `0`/null falls through to the style value. */
private fun resolvePositive(
    config: Int?,
    style: Int,
    unit: (Int) -> Int = { it },
): Int = if (config != null && config > 0) unit(config) else unit(style)

/** Non-negative-wins cascade; `-1` is the absent sentinel while `0` is a legal override. */
private fun resolveNonNegative(
    config: Float?,
    style: Float,
): Float = if (config != null && config >= 0f) config else style

/** Int overload of [resolveNonNegative]. */
private fun resolveNonNegative(
    config: Int?,
    style: Int,
): Int = if (config != null && config >= 0) config else style

/** Non-zero-wins cascade for offsets: key -> keyboard -> style, negatives kept. */
private fun resolveOffset(
    key: Float,
    keyboard: Float,
    style: Float,
): Float = if (key != 0f) {
    key
} else if (keyboard != 0f) {
    keyboard
} else {
    style
}

/** Landscape value when in landscape and the theme provides one, otherwise the portrait value. */
private fun pickLandscape(
    value: Int,
    landscapeValue: Int,
    landscape: Boolean,
): Int = if (landscape && landscapeValue > 0) landscapeValue else value
