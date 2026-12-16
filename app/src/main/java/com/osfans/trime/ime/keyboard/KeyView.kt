/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.popup.PopupAction
import com.osfans.trime.ime.popup.PopupDelegate
import com.osfans.trime.util.sp
import com.osfans.trime.voice.SherpaVoice
import splitties.dimensions.dp

@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
class KeyView(
    context: Context,
    private val theme: Theme,
    private val key: Key,
    private val keyboard: Keyboard,
    private val keyboardView: KeyboardView,
    private val keyboardActionListener: KeyboardActionListener,
) : GestureFrame(context) {

    private val service: TrimeInputMethodService
        get() = keyboardView.service

    private val popup: PopupDelegate
        get() = keyboardView.popup

    private val deletedTextBuffer = ArrayDeque<String>()

    private var keyPressed = false
    override fun isPressed(): Boolean = keyPressed

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val voiceIndicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val voiceStateListener: () -> Unit = { postInvalidate() }
    private val voiceTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // The voice action may be bound to any gesture of a key (tap, long press, double tap, swipe),
    // so themes can place it wherever they like, e.g. on a long press of the space bar.
    private val isVoiceKey: Boolean by lazy {
        voiceBehaviors.any { key.getAction(it)?.code == KeyEvent.KEYCODE_VOICE_ASSIST }
    }
    private var voiceIndicatorRegistered = false

    // Voice on a long press is hold-to-talk: it listens until the finger is lifted.
    private val isHoldVoiceKey: Boolean by lazy {
        key.getAction(KeyBehavior.LONG_CLICK)?.code == KeyEvent.KEYCODE_VOICE_ASSIST
    }
    private var voiceHolding = false

    private fun endVoiceHold() {
        if (!voiceHolding) return
        voiceHolding = false
        SherpaVoice.stop()
    }

    private var cachedIcon: IconicsDrawable? = null
    private var cachedIconName: String? = null

    private val cachedLocation = intArrayOf(0, 0)
    private val cachedBounds = Rect()

    private val labelFontMetrics = Paint.FontMetrics()
    private var labelMetricsSize = Float.NaN
    private val symbolFontMetrics = Paint.FontMetrics()
    private var symbolMetricsSize = Float.NaN
    private var cachedSymbolText: String? = null
    private var cachedSymbolLines: List<String> = emptyList()
    private var iconColorFilter: PorterDuffColorFilter? = null
    private var iconColorFilterColor = 0

    fun updateBounds() {
        val (x, y) = cachedLocation.also { getLocationInWindow(it) }
        cachedBounds.set(x + key.extraWidthLeft, y, x + width - key.extraWidthRight, y + height)
    }

    init {
        setWillNotDraw(false)
        isRepeatable = key.click?.isRepeatable ?: false
        isSlideCursor = key.click?.isSlideCursor ?: false
        isSlideDelete = key.click?.isSlideDelete ?: false
        hasLongPress = key.hasAction(KeyBehavior.LONG_CLICK)
        hasDouble = key.hasAction(KeyBehavior.DOUBLE_CLICK)
        hasLazyDouble = key.hasAction(KeyBehavior.LAZY_DOUBLE_CLICK)
        hasPopup = key.popup.isNotEmpty()

        onPress = {
            if (isVoiceKey) SherpaVoice.warmUp(service.applicationContext)
            if (keyboard.firstPressedKeyIndex == -1) keyboard.firstPressedKeyIndex = id
            setPressedState(true)
            key.getCode(KeyBehavior.CLICK).let { keyboardActionListener.onPress(it) }
            showPopupPreview()
        }

        onRelease = { behavior, isFromLongPress ->
            if (isFromLongPress) {
                endVoiceHold()
                if (hasPopup) {
                    val triggerAction = PopupAction.TriggerAction(id)
                    popup.listener.onPopupAction(triggerAction)
                    triggerAction.outAction?.let { action ->
                        keyboardActionListener.onAction(theme.resolveAction(action))
                        dismissPopupPreview()
                    }
                    setPressedState(false)
                } else if (isRepeatable) {
                    key.getAction(KeyBehavior.CLICK)?.let { processKeyAction(it, KeyBehavior.CLICK) }
                }
            } else {
                when (behavior) {
                    KeyBehavior.CLICK -> {
                        val pressedIdx = keyboard.firstPressedKeyIndex
                        val actionBehavior = if (pressedIdx != -1 && pressedIdx != id) KeyBehavior.COMBO else behavior
                        key.getAction(actionBehavior)?.let { processKeyAction(it, actionBehavior) }
                    }

                    KeyBehavior.DOUBLE_CLICK, KeyBehavior.LAZY_DOUBLE_CLICK,
                    KeyBehavior.SWIPE_UP, KeyBehavior.SWIPE_DOWN, KeyBehavior.SWIPE_LEFT, KeyBehavior.SWIPE_RIGHT,
                    ->
                        key.getAction(behavior)?.let { processKeyAction(it, behavior) }

                    else -> {}
                }

                setPressedState(false)
                dismissPopupPreview()
            }
            if (keyboard.firstPressedKeyIndex == id) keyboard.firstPressedKeyIndex = -1
        }

        onSwipe = { direction ->
            setPressedState(true)
            showPopupPreview(direction)
        }

        onSlide = { delta, _, _ ->
            if (isSlideCursor) {
                when {
                    delta > 0 -> keyboardActionListener.onAction(theme.resolveAction("Right"))
                    delta < 0 -> keyboardActionListener.onAction(theme.resolveAction("Left"))
                }
            } else if (isSlideDelete) {
                val ic = service.currentInputConnection
                when {
                    delta < 0 -> {
                        val beforeText = ic.getTextBeforeCursor(1, 0) ?: ""
                        if (beforeText.isNotEmpty()) {
                            deletedTextBuffer.addFirst(beforeText.toString())
                            ic.deleteSurroundingText(1, 0)
                        }
                    }

                    delta > 0 -> {
                        if (deletedTextBuffer.isNotEmpty()) {
                            ic.commitText(deletedTextBuffer.removeFirst(), 1)
                        }
                    }
                }
            }
        }

        onLongClick = {
            if (key.popup.isNotEmpty()) {
                dismissPopupPreview()
                showPopupKeyboard()
            } else if (hasLongPress) {
                key.getAction(KeyBehavior.LONG_CLICK)?.let {
                    if (isHoldVoiceKey) {
                        voiceHolding = true
                        SherpaVoice.requestHold()
                    }
                    processKeyAction(it, KeyBehavior.LONG_CLICK)
                    setPressedState(false)
                    dismissPopupPreview()
                }
            }
        }

        onMove = { x, y, isLongPress ->
            if (isLongPress && hasPopup) {
                popup.listener.onPopupAction(PopupAction.ChangeFocusAction(id, x, y))
            }
        }

        onCancel = {
            endVoiceHold()
            deletedTextBuffer.clear()
            setPressedState(false)
            dismissPopupPreview()
        }
    }

    fun setPressedState(pressed: Boolean) {
        if (keyPressed != pressed) {
            keyPressed = pressed
            if (pressed) {
                key.onPressed()
            } else {
                key.onReleased()
            }
            invalidate()
        }
    }

    private fun processKeyAction(action: KeyAction, behavior: KeyBehavior) {
        if (action.isModifierKey) {
            keyboard.clickModifierKey(
                action.isShiftLock xor (behavior == KeyBehavior.LONG_CLICK),
                action.modifierKeyOnMask,
            )
            keyboardView.invalidateAllKeys()
            return
        }

        keyboardActionListener.onAction(action)

        val hookArrow = if (keyboardView.hookShiftArrow) {
            when (action.code) {
                in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> true
                KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END -> true
                else -> false
            }
        } else {
            false
        }

        if (!hookArrow) {
            if (keyboard.refreshModifier()) {
                keyboardView.invalidateAllKeys()
            }
        }
    }

    private fun showPopupKeyboard() {
        val popupKeys = key.popup
        if (popupKeys.isEmpty()) return

        popup.listener.onPopupAction(
            PopupAction.ShowKeyboardAction(id, popupKeys, popupBounds()),
        )
    }

    private fun showPopupPreview(behavior: KeyBehavior = KeyBehavior.CLICK) {
        if (!keyboardView.popupOnKeyPress) return
        key.getPreviewText(behavior).takeIf { it.isNotEmpty() }?.let { previewText ->
            val context = if (previewText.isIconFont) {
                previewText
            } else {
                String(Character.toChars(previewText.codePointAt(0)))
            }
            popup.listener.onPopupAction(PopupAction.PreviewAction(id, context, popupBounds()))
        }
    }

    /**
     * Refreshes the bounds instead of reusing the last popup position: moving
     * the floating card translates an ancestor without laying the keys out
     * again.
     */
    private fun popupBounds(): Rect {
        updateBounds()
        return cachedBounds
    }

    private fun dismissPopupPreview() {
        popup.listener.onPopupAction(
            PopupAction.DismissAction(id),
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isVoiceKey) {
            SherpaVoice.addStateListener(voiceStateListener)
            SherpaVoice.indicatorAttached(true)
            voiceIndicatorRegistered = true
            // The keyboard just appeared: have the model loaded by the time the key is pressed.
            SherpaVoice.warmUp(service.applicationContext)
        }
    }

    override fun onDetachedFromWindow() {
        if (voiceIndicatorRegistered) {
            SherpaVoice.removeStateListener(voiceStateListener)
            SherpaVoice.indicatorAttached(false)
            voiceIndicatorRegistered = false
        }
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalWidth = key.width + key.extraWidthLeft + key.extraWidthRight
        val desiredWidth = totalWidth + paddingLeft + paddingRight
        val desiredHeight = key.height + paddingTop + paddingBottom

        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        drawBackground(canvas, key)

        val voiceActive = isVoiceKey && !voiceHolding && SherpaVoice.phase != SherpaVoice.Phase.IDLE
        if (!voiceActive) {
            val label = key.getLabel().let {
                if (it == "enter_labels") keyboardView.labelEnter else it
            }

            if (label.isNotEmpty()) {
                drawLabel(canvas, label)
            }

            val symbol = key.symbolLabel
            if (symbol.isNotEmpty()) {
                drawSymbol(canvas, symbol)
            }

            val hint = key.hint
            if (hint.isNotEmpty()) {
                drawSymbol(canvas, hint, isTop = false)
            }
        }

        drawVoiceListeningIndicator(canvas)
    }

    /**
     * Voice status shown inside the voice key itself (the space bar): while listening the label is
     * replaced by a live waveform that follows the microphone level; while preparing / finishing it
     * shows a short status word. The pulsing outline marks the key as the one to tap to stop.
     */
    private fun drawVoiceListeningIndicator(canvas: Canvas) {
        val state = SherpaVoice.phase
        if (!isVoiceKey || voiceHolding || state == SherpaVoice.Phase.IDLE) return

        val now = android.os.SystemClock.uptimeMillis()
        val t = (now % 1_600L) / 1_600f
        val pulse = (0.5f + 0.5f * kotlin.math.sin(t * 2f * Math.PI)).toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        val accent = Color.rgb(43, 112, 238)

        if (state == SherpaVoice.Phase.LISTENING) {
            voiceIndicatorPaint.apply {
                style = Paint.Style.FILL
                color = accent
                alpha = 240
            }
            val barW = dp(1.6f)
            val gap = dp(2.4f)
            val usable = w * 0.62f
            val count = ((usable + gap) / (barW + gap)).toInt().coerceAtLeast(9) or 1
            val total = count * barW + (count - 1) * gap
            val startX = (w - total) / 2f
            val mid = (count - 1) / 2f
            val level = SherpaVoice.level
            for (i in 0 until count) {
                val dist = kotlin.math.abs(i - mid) / mid
                val envelope = 1f - 0.65f * dist * dist
                val wobble =
                    0.55f + 0.45f * kotlin.math.abs(
                        kotlin.math.sin(t * 2f * Math.PI * 2f + i * 0.7f),
                    ).toFloat()
                val amp = (0.1f + 0.9f * level) * envelope * wobble
                val barH = maxOf(dp(2.5f), amp * h * 0.56f)
                val left = startX + i * (barW + gap)
                val top = (h - barH) / 2f
                canvas.drawRoundRect(left, top, left + barW, top + barH, barW / 2f, barW / 2f, voiceIndicatorPaint)
            }
        } else {
            voiceTextPaint.apply {
                color = accent
                textSize = sp(14f)
                alpha = (170 + pulse * 85).toInt()
            }
            val text = if (state == SherpaVoice.Phase.PREPARING) "准备中…" else "识别中…"
            val fm = voiceTextPaint.fontMetrics
            canvas.drawText(text, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, voiceTextPaint)
        }
        postInvalidateDelayed(50L)
    }

    private fun drawBackground(canvas: Canvas, k: Key) {
        val bg = k.getBackgroundDrawable() ?: return

        if (bg is GradientDrawable) {
            k.roundCorner.takeIf { it > 0f }?.let { bg.cornerRadius = dp(it) }
            k.keyBorder.takeIf { it > 0 }?.let { bg.setStroke(dp(it), k.getBorderColor()) }
        }

        bg.setBounds(
            paddingLeft,
            paddingTop,
            width - paddingRight,
            height - paddingBottom,
        )
        bg.draw(canvas)
    }

    private fun drawLabel(canvas: Canvas, label: String) {
        val textColor = key.getTextColor()
        val textSize = sp(key.keyTextSize.takeIf { it > 0 } ?: if (label.length > 1 && !label.isIconFont) keyboardView.keyLongTextSize else keyboardView.keyTextSize)

        if (label.isIconFont) {
            drawIcon(canvas, label, textSize.toInt(), textColor, key.keyTextOffsetX, key.keyTextOffsetY)
        } else {
            textPaint.apply {
                color = textColor
                this.textSize = textSize
                typeface =
                    if (label.length > 1 && !label.isIconFont) {
                        theme.fonts.longText
                    } else {
                        theme.fonts.key
                    }
                clearShadowLayer()
            }

            val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft
            val centerY = (height - paddingTop - paddingBottom) / 2f + paddingTop
            if (labelMetricsSize != textSize) {
                textPaint.getFontMetrics(labelFontMetrics)
                labelMetricsSize = textSize
            }
            val adjustmentY = -(labelFontMetrics.ascent + labelFontMetrics.descent) / 2f

            canvas.drawText(label, centerX + sp(key.keyTextOffsetX), centerY + adjustmentY + sp(key.keyTextOffsetY), textPaint)
        }
    }

    private fun drawIcon(
        canvas: Canvas,
        iconName: String,
        size: Int,
        color: Int,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        isTop: Boolean? = null,
    ) {
        val halfSize = size / 2

        val icon = if (cachedIconName == iconName) {
            cachedIcon!!
        } else {
            IconicsDrawable(context, iconName.toIconName()).apply {
                sizeDp = size
            }.also {
                cachedIcon = it
                cachedIconName = iconName
            }
        }

        if (iconColorFilterColor != color || iconColorFilter == null) {
            iconColorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            iconColorFilterColor = color
        }
        icon.colorFilter = iconColorFilter

        val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft + sp(offsetX)

        val centerY = when (isTop) {
            true -> paddingTop + halfSize + sp(offsetY)
            false -> height - paddingBottom - size + sp(offsetY)
            null -> (height - paddingTop - paddingBottom) / 2f + paddingTop + sp(offsetY)
        }

        icon.setBounds(
            (centerX - halfSize).toInt(),
            (centerY - halfSize).toInt(),
            (centerX + halfSize).toInt(),
            (centerY + halfSize).toInt(),
        )
        icon.draw(canvas)
    }

    private fun drawSymbol(canvas: Canvas, text: String, isTop: Boolean = true) {
        if (isTop && keyboardView.hideKeySymbol) return
        if (!isTop && keyboardView.hideKeyHint) return

        val textColor = key.getSymbolColor()
        val textSize = sp(key.symbolTextSize.takeIf { it > 0f } ?: keyboardView.symbolTextSize)
        val offsetX = if (isTop) key.keySymbolOffsetX else key.keyHintOffsetX
        val offsetY = if (isTop) key.keySymbolOffsetY else key.keyHintOffsetY

        if (text.isIconFont) {
            drawIcon(canvas, text, textSize.toInt(), textColor, offsetX, offsetY, isTop)
        } else {
            symbolPaint.apply {
                color = textColor
                this.textSize = textSize
                typeface = theme.fonts.symbol
            }

            if (cachedSymbolText != text) {
                cachedSymbolLines = text.split("\n")
                cachedSymbolText = text
            }
            val lines = cachedSymbolLines
            if (symbolMetricsSize != textSize) {
                symbolPaint.getFontMetrics(symbolFontMetrics)
                symbolMetricsSize = textSize
            }
            val fontMetrics = symbolFontMetrics
            val lineHeight = fontMetrics.descent - fontMetrics.ascent
            val totalHeight = lineHeight * lines.size

            val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft + sp(offsetX)
            val startY = if (isTop) {
                paddingTop - fontMetrics.top + sp(offsetY) - (totalHeight - lineHeight) / 2
            } else {
                height - paddingBottom - fontMetrics.bottom + sp(offsetY) - (totalHeight - lineHeight) / 2
            }

            for (i in lines.indices) {
                val lineY = startY + lineHeight * i
                canvas.drawText(lines[i], centerX, lineY, symbolPaint)
            }
        }
    }

    private companion object {
        val voiceBehaviors =
            listOf(
                KeyBehavior.CLICK,
                KeyBehavior.LONG_CLICK,
                KeyBehavior.DOUBLE_CLICK,
                KeyBehavior.SWIPE_UP,
                KeyBehavior.SWIPE_DOWN,
                KeyBehavior.SWIPE_LEFT,
                KeyBehavior.SWIPE_RIGHT,
            )
    }
}
