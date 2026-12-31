// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.keyboard

import android.graphics.Point
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.osfans.trime.R
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.core.SchemaItem
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.model.TextKeyboard
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.KeyboardPrefs.isLandscapeMode
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.ime.page.PageRetention
import com.osfans.trime.ime.popup.PopupDelegate
import com.osfans.trime.util.isLandscape
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.runBlocking
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.systemservices.windowManager
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import timber.log.Timber

class KeyboardPage(di: DI) :
    InputPage(di),
    InputBroadcastReceiver {
    private val service: TrimeInputMethodService by instance()
    private val theme: Theme by instance()
    private val rime: RimeConnection by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()
    private val popup: PopupDelegate by instance()
    private val enterKeyDisplay: EnterKeyDisplayDelegate by instance()

    private val cursorCapsMode: Int
        get() =
            service.currentInputEditorInfo.run {
                if (inputType != InputType.TYPE_NULL) {
                    service.currentInputConnection?.getCursorCapsMode(inputType) ?: 0
                } else {
                    0
                }
            }

    private val _currentKeyboardHeight =
        MutableSharedFlow<Int>(
            replay = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val currentKeyboardHeight = _currentKeyboardHeight.asSharedFlow()

    /**
     * Unscaled key area height of the floating keyboard.
     *
     * Right after a mode switch the active keyboard is still the docked one,
     * so fall back to the base keyboard's configured height to keep the height
     * limit in effect until the floating keyboard is built.
     */
    val baseKeyboardHeightPx: Int
        get() {
            activeKeyboard?.takeIf { it.isFloatingLayout }?.unscaledKeyboardHeight?.let { return it }
            val config = theme.presetKeyboards[currentKeyboardBaseId] ?: theme.presetKeyboards["default"]
            val height = config?.keyboardHeight?.takeIf { it > 0 } ?: theme.style.keyboardHeight
            return context.dp(height)
        }

    private lateinit var keyboardView: FrameLayout

    /**
     * Whether the keyboard is laid out for the floating card.
     *
     * Set by the input view before this window is created: the service still
     * points at the previous view while the new one is being constructed.
     */
    var isFloating: Boolean = false

    /** Scale of the floating card's key area, chosen by the user. */
    var floatingScalePercent: Int = 100

    companion object {
        lateinit var currentKeyboard: Keyboard

        private const val MAX_CACHED_KEYBOARDS = 3
    }

    override val route: InputRoute
        get() = InputRoute.Keyboard

    override val retention: PageRetention
        get() = PageRetention.Retained

    override val observesWhileHidden: Boolean
        get() = true

    private val presetKeyboardIds = theme.presetKeyboards.keys.toList()
    private var currentKeyboardId = ""

    /**
     * The keyboard requested by the user, before the landscape variant is
     * applied for the current floating mode. It lets a mode change resolve the
     * layout again without losing the original selection.
     */
    private var currentKeyboardBaseId = ""
    private var lastKeyboardId = ""
    private var lastLockKeyboardId = ""

    /**
     * Built keyboards are expensive: one [Keyboard] with all its keys plus one [KeyboardView]
     * with a view per key. Keep a few of them so switching between the common layouts stays
     * instant, but never unbounded — a theme can define dozens of keyboards.
     *
     * Access order so the least recently used entry is evicted first; the current keyboard is
     * always the most recently used one and is additionally excluded from eviction.
     */
    private val cachedKeyboards =
        object : LinkedHashMap<String, Pair<Keyboard, KeyboardView>>(4, 0.75f, true) {}

    /** ASCII mode survives eviction, since a rebuilt keyboard would otherwise forget it. */
    private val lastAsciiModes = mutableMapOf<String, Boolean>()

    private val activeKeyboard: Keyboard? get() = cachedKeyboards[currentKeyboardId]?.first
    private val currentKeyboardView: KeyboardView? get() = cachedKeyboards[currentKeyboardId]?.second

    private val keyboardActionListener = commonKeyboardActionListener.listener

    private var lastIsPortrait: Boolean? = null
    private var containerWidth: Int = 0
    private var allowedWidth: Int = 0

    /**
     * While the floating card is being resized, its width changes on every
     * touch move. Building keys for each of those widths is expensive, so the
     * width is recorded but the rebuild is left to the caller's final refresh.
     */
    private var layoutRefreshSuspended = false

    private val onKeyboardViewLayoutChangeListener =
        View.OnLayoutChangeListener { v, left, _, right, _, _, _, _, _ ->
            val width = right - left
            if (width > 0 && allowedWidth != width) {
                val isPortrait = !context.resources.configuration.isLandscape()
                lastIsPortrait = isPortrait
                containerWidth = width
                allowedWidth = width
                // Cached keyboards were laid out for the old width, and the
                // floating flag applies to every cached layout.
                if (!layoutRefreshSuspended) v.post { refreshKeyboards() }
            }
        }

    override fun contentView(): View {
        keyboardView = context.frameLayout(R.id.keyboard_view)
        keyboardView.addOnLayoutChangeListener(onKeyboardViewLayoutChangeListener)
        val baseId = resolveBaseKeyboard(".default")
        attachKeyboard(resolveKeyboardId(baseId), baseId)
        return keyboardView
    }

    private fun detachCurrentView() {
        currentKeyboardView?.also {
            it.onDetach()
            keyboardView.removeView(it)
        }
        activeKeyboard?.lastAsciiMode = rime.run { statusCached }.isAsciiMode
        activeKeyboard?.setShiftHooked(false)
    }

    /** 计算键盘可用宽度：优先使用已测量的容器宽度，否则回退到系统窗口测量。 */
    private fun computeAllowedWidth(): Int {
        val isPortrait = !context.resources.configuration.isLandscape()

        if (containerWidth > 0 && lastIsPortrait == isPortrait) {
            return containerWidth
        }

        val padding = theme.style.run {
            // The floating card uses the portrait layout, so it also uses the
            // portrait side padding.
            if (!isFloating && context.isLandscapeMode()) keyboardPaddingLand else keyboardPadding
        }

        val safeWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowMetrics = context.windowManager.maximumWindowMetrics
            val insets = windowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            val displayWidth = context.resources.displayMetrics.widthPixels
            val windowWidth = windowMetrics.bounds.width() - insets.left - insets.right
            if (windowWidth < displayWidth - context.dp(1)) displayWidth else windowWidth
        } else {
            @Suppress("DEPRECATION")
            val size = Point()
            @Suppress("DEPRECATION")
            context.windowManager.defaultDisplay.getSize(size)
            size.x
        }

        val width = safeWidth - 2 * context.dp(padding)
        allowedWidth = width
        return width
    }

    private fun selectKeyboardConfig(name: String): TextKeyboard? {
        val config = theme.presetKeyboards[name] ?: theme.presetKeyboards["default"]
        val importPreset = config?.importPreset
        if (!importPreset.isNullOrEmpty()) {
            return selectKeyboardConfig(importPreset)
        }
        return config
    }

    private fun attachKeyboard(
        target: String,
        baseId: String = target,
        resetInputState: Boolean = true,
    ) {
        currentKeyboardId = target
        currentKeyboardBaseId = baseId
        lastKeyboardId = baseId

        val config = selectKeyboardConfig(target)
        val cached = cachedKeyboards[target]
        val keyboard =
            cached?.first
                ?: Keyboard(
                    context,
                    theme,
                    computeAllowedWidth(),
                    config,
                    floating = isFloating,
                    floatingScalePercent = floatingScalePercent,
                )
        val view =
            cached?.second
                ?: KeyboardView(context, theme, keyboard, popup, service, keyboardActionListener, enterKeyDisplay)

        if (cached == null) {
            keyboard.lastAsciiMode = lastAsciiModes[target] ?: keyboard.asciiMode
            cacheKeyboard(target, keyboard to view)
        }

        keyboard.also {
            runBlocking { _currentKeyboardHeight.emit(it.keyboardHeight) }
            if (it.isLock) lastLockKeyboardId = baseId
            dispatchCapsState(it::setShifted)

            // Only a real keyboard switch may reset ASCII mode. Rebuilding the
            // same keyboard for a width or floating-mode change must keep the
            // live mode and composition untouched.
            if (resetInputState) {
                val currentMode = rime.run { statusCached }.isAsciiMode
                val targetMode = if (it.resetAsciiMode) it.asciiMode else it.lastAsciiMode

                if (currentMode != targetMode) {
                    service.postRimeJob {
                        commitComposition()
                        setRuntimeOption("ascii_mode", targetMode)
                    }
                }
            }

            currentKeyboard = it
        }

        view.let {
            keyboardView.apply {
                (it.parent as? android.view.ViewGroup)?.removeView(it)
                add(it, lParams(matchParent, matchParent))
            }
        }
    }

    private fun smartMatchKeyboard(): String {
        // 主题的布局中包含方案id，直接采用
        val currentSchema = rime.run { statusCached }.schemaId
        if (presetKeyboardIds.contains(currentSchema)) {
            return currentSchema
        }
        val alphabet = rime.run { schemaCached }.alphabet
        val layout =
            when {
                alphabet.all { it.isLetter() } -> "qwerty"

                // 包含 26 个字母
                alphabet.all { it.isLetter() || ",./;".any(it::equals) } -> "qwerty_"

                // 包含 26 个字母和,./;
                alphabet.all { it.isLetterOrDigit() } -> "qwerty0"

                // 包含 26 个字母和数字键
                else -> "default"
            }
        return if (presetKeyboardIds.contains(layout)) layout else "default"
    }

    /** Keyboards that can be navigated to; landscape variants are not entries of their own. */
    private val baseKeyboardIds: List<String> by lazy {
        val variants = theme.presetKeyboards.values.mapNotNull { it.landscapeKeyboard }.toSet()
        presetKeyboardIds.filterNot { it in variants }.ifEmpty { presetKeyboardIds }
    }

    /** Resolves aliases such as `.next` to a keyboard's logical ID. */
    private fun resolveBaseKeyboard(id: String): String {
        val currentIdx = baseKeyboardIds.indexOf(currentKeyboardBaseId)
        val dot =
            when (id) {
                ".default" -> smartMatchKeyboard()

                ".prior" -> baseKeyboardIds.getOrNull(currentIdx - 1) ?: currentKeyboardBaseId

                ".next" -> baseKeyboardIds.getOrNull(currentIdx + 1) ?: currentKeyboardBaseId

                ".last" -> lastKeyboardId

                ".last_lock" -> lastLockKeyboardId

                ".ascii" -> {
                    var ascii = activeKeyboard?.asciiKeyboard
                    if (ascii.isNullOrEmpty()) {
                        ascii = lastLockKeyboardId
                    }
                    if (presetKeyboardIds.contains(ascii)) ascii else currentKeyboardBaseId
                }

                else -> {
                    id.ifEmpty {
                        if (activeKeyboard?.isLock == true) currentKeyboardBaseId else lastLockKeyboardId
                    }
                }
            }
        return dot.ifEmpty { smartMatchKeyboard() }
    }

    /** Applies the landscape variant only to the docked keyboard. */
    private fun resolveKeyboardId(baseId: String): String {
        var final = baseId
        // 切换到横屏布局；悬浮键盘始终使用竖屏布局。
        if (!isFloating && service.isLandscapeMode()) {
            val landscape =
                theme.presetKeyboards[final]?.landscapeKeyboard ?: ""
            if (landscape.isNotEmpty() && presetKeyboardIds.contains(landscape)) final = landscape
        }
        return final
    }

    private fun cacheKeyboard(id: String, entry: Pair<Keyboard, KeyboardView>) {
        cachedKeyboards[id] = entry
        while (cachedKeyboards.size > MAX_CACHED_KEYBOARDS) {
            val eldest = cachedKeyboards.entries.firstOrNull { it.key != currentKeyboardId } ?: break
            lastAsciiModes[eldest.key] = eldest.value.first.lastAsciiMode
            cachedKeyboards.remove(eldest.key)
        }
    }

    private fun clearKeyboardCache() {
        cachedKeyboards.forEach { (id, entry) -> lastAsciiModes[id] = entry.first.lastAsciiMode }
        cachedKeyboards.clear()
    }

    /**
     * Drops every built keyboard but the current one, e.g. when the system is short on memory.
     */
    fun trimCache() {
        val current = cachedKeyboards[currentKeyboardId] ?: return
        if (cachedKeyboards.size <= 1) return
        clearKeyboardCache()
        cachedKeyboards[currentKeyboardId] = current
    }

    /** Drops drawables cached by every built keyboard's keys. */
    fun releaseKeyDrawables() {
        cachedKeyboards.values.forEach { (keyboard, _) ->
            keyboard.keys.forEach { it.clearCachedDrawables() }
        }
    }

    fun switchKeyboard(to: String) {
        val baseId = resolveBaseKeyboard(to)
        val target = resolveKeyboardId(baseId)
        ContextCompat.getMainExecutor(service).execute {
            if (target == currentKeyboardId && baseId == currentKeyboardBaseId) return@execute
            detachCurrentView()
            attachKeyboard(target, baseId)
        }
        Timber.d("Switched to keyboard: $target")
    }

    /**
     * Suspends the rebuild triggered by the keyboard view's width changing.
     *
     * The floating card is resized on every touch move, but rebuilding all key
     * views for every intermediate width is wasteful. The caller must resume
     * the listener and call [refreshKeyboards] once the final width is laid
     * out.
     */
    fun setLayoutRefreshSuspended(suspended: Boolean) {
        layoutRefreshSuspended = suspended
    }

    /**
     * Drops every built keyboard and rebuilds the current one. Needed when the available width
     * changes, because keys are laid out with absolute pixel sizes: keeping the other entries
     * would leave them at the previous width.
     *
     * This is a geometry-only rebuild: it must not run the keyboard-switch ASCII reset.
     */
    fun refreshKeyboards() {
        val target = currentKeyboardId.ifEmpty { return }
        rebuildKeyboard(target, currentKeyboardBaseId.ifEmpty { target })
    }

    /**
     * Rebuilds the current keyboard after the floating mode changed.
     *
     * Scaled or docked keyboards use different dimensions depending on whether
     * they are floating, and the landscape variant must be re-evaluated while
     * keeping the user's original keyboard selection and input state.
     */
    fun refreshKeyboardsForFloatingMode() {
        val baseId = currentKeyboardBaseId.ifEmpty { currentKeyboardId.ifEmpty { return } }
        rebuildKeyboard(resolveKeyboardId(baseId), baseId)
    }

    private fun rebuildKeyboard(target: String, baseId: String) {
        val liveAsciiMode = rime.run { statusCached }.isAsciiMode
        detachCurrentView()
        clearKeyboardCache()
        // A landscape variant may not have been cached under the new target.
        // Carry the live mode over so the rebuilt keyboard starts in sync.
        lastAsciiModes[target] = liveAsciiMode
        attachKeyboard(target, baseId, resetInputState = false)
    }

    /** Repaints the keyboard after a color-scheme switch; keys re-resolve their colors. */
    override fun refreshColors() {
        currentKeyboardView?.invalidateAllKeys()
    }

    override fun onEnterKeyLabelUpdate(label: String) {
        cachedKeyboards.values.forEach { (_, view) -> view.invalidateAllKeys() }
    }

    override fun onStartInput(info: EditorInfo) {
        // A focus change can reuse the current keyboard (switchKeyboard returns
        // early for an unchanged ID), so detachCurrentView won't clear it here.
        // Drop the arrow-hook flag explicitly, otherwise dispatchCapsState keeps
        // returning early and suppresses auto-capitalization in the new editor.
        activeKeyboard?.setShiftHooked(false)
        val targetKeyboard =
            when (info.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII) {
                EditorInfo.IME_FLAG_FORCE_ASCII -> ".ascii"

                else -> {
                    when (info.inputType and InputType.TYPE_MASK_CLASS) {
                        InputType.TYPE_CLASS_NUMBER,
                        InputType.TYPE_CLASS_PHONE,
                        InputType.TYPE_CLASS_DATETIME,
                        -> "number"

                        InputType.TYPE_CLASS_TEXT -> {
                            when (info.inputType and InputType.TYPE_MASK_VARIATION) {
                                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                                -> ".ascii"

                                else -> ""
                            }
                        }

                        else -> ""
                    }
                }
            }
        switchKeyboard(targetKeyboard)
        if (targetKeyboard == ".ascii" || targetKeyboard == "number") {
            service.postRimeJob { forceAsciiMode() }
        } else {
            val resetMode =
                activeKeyboard
                    ?.takeIf { theme.style.resetAsciiModeOnFocusChange }
                    ?.let { if (it.resetAsciiMode) it.asciiMode else it.lastAsciiMode }
            service.postRimeJob {
                // Leaving an editor that forced ASCII puts its saved mode back;
                // otherwise the theme decides what this editor starts with.
                if (!restoreAsciiMode() && resetMode != null && getRuntimeOption("ascii_mode") != resetMode) {
                    setRuntimeOption("ascii_mode", resetMode)
                }
            }
        }
    }

    private fun dispatchCapsState(setShift: (Boolean, Boolean) -> Unit) {
        // Keep the Shift state that hook_shift_arrow preserved while the
        // arrow-key driven selection update is being applied. The flag is
        // consumed by onSelectionUpdate, so it cannot linger past that update.
        if (activeKeyboard?.isShiftHooked == true) return
        val status = rime.run { statusCached }
        if (theme.style.autoCaps == true && status.isAsciiMode && currentKeyboardView?.isCapsOn == false) {
            setShift(false, cursorCapsMode != 0)
        }
    }

    override fun onKeyAppearanceUpdate(composing: Boolean, menu: Boolean, paging: Boolean) {
        if (!rime.run { statusCached }.isAsciiMode) {
            activeKeyboard?.appearanceStateKeys?.forEach { key ->
                currentKeyboardView?.invalidateKeyByIndex(key.index)
            }
        }
    }

    override fun onSelectionUpdate(
        start: Int,
        end: Int,
    ) {
        val keyboard = activeKeyboard
        if (keyboard?.isShiftHooked == true) {
            // The hook exists only for the selection update caused by a
            // Shift+arrow key. Consume it here so later, unrelated cursor
            // moves still get normal auto-capitalization handling.
            keyboard.setShiftHooked(false)
            return
        }
        dispatchCapsState { on, shifted ->
            activeKeyboard?.setShifted(on, shifted)?.let { if (it) currentKeyboardView?.invalidateAllKeys() }
        }
    }

    override fun onRimeSchemaUpdated(schema: SchemaItem) {
        switchKeyboard(".default")
    }

    override fun onRimeOptionUpdated(value: RimeMessage.OptionMessage.Data) {
        val option = value.option
        when {
            option.startsWith("_keyboard_") -> {
                val target = option.removePrefix("_keyboard_")
                if (target.isNotEmpty()) {
                    switchKeyboard(target)
                }
            }

            option.startsWith("_key_") -> {
                val what = option.removePrefix("_key_")
                if (what.isNotEmpty() && value.value) {
                    commonKeyboardActionListener
                        .listener
                        .onAction(theme.resolveAction(what))
                }
            }

            option == "ascii_mode" && !value.value -> {
                // 回到中文时，释放 Shift 锁定
                activeKeyboard?.resetShift()
            }
        }
        currentKeyboardView?.invalidateAllKeys()
    }

    override fun onHidden() {
        currentKeyboardView?.onDetach()
    }
}
