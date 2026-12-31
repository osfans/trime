/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.graphics.Rect
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.CompositionProto
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.InputBarDelegate
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.broadcast.InputBroadcaster
import com.osfans.trime.ime.candidates.CandidatePagingSession
import com.osfans.trime.ime.candidates.compact.CompactCandidateDelegate
import com.osfans.trime.ime.candidates.popup.PopupCandidatesMode
import com.osfans.trime.ime.composition.PreeditDelegate
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.FloatingKeyboardDelegate
import com.osfans.trime.ime.keyboard.FloatingKeyboardGeometry
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.ime.keyboard.KeyboardPage
import com.osfans.trime.ime.keyboard.KeyboardPrefs.isLandscapeMode
import com.osfans.trime.ime.page.InputHost
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputPageFactory
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.ime.page.TrimeInputPageFactory
import com.osfans.trime.ime.popup.PopupDelegate
import com.osfans.trime.ime.symbol.LiquidPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.allInstances
import org.kodein.di.bindInstance
import org.kodein.di.bindSingleton
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.bottomToTopOf
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerInParent
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToEndOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.startToStartOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.imageDrawable

/**
 * Successor of the old InputRoot
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class InputView(
    service: TrimeInputMethodService,
    rime: RimeConnection,
    scope: ThemeScope,
) : BaseInputView(service, rime, scope),
    DIAware {
    private val keyboardBackground =
        imageView {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
    private val placeholderListener = OnClickListener { }

    private val prefs = AppPrefs.defaultInstance()

    private var dockedBottomInset = 0

    private val navBarBottomInset: Int
        get() = if (floatingKeyboard.isActive) floatingKeyboard.systemInsets.bottom else dockedBottomInset

    private val bottomPaddingSpace =
        view(::View) {
            isFocusable = false
            setOnClickListener(placeholderListener)
        }

    private val hideBarByPreference by prefs.keyboard.hideInputBar

    private var lastKeyboardHeightPx = 0

    /** The bar height on pages that show it; hidden pages use the card controls instead. */
    private val barSlotHeightPx: Int
        get() {
            if (hideBarByPreference) return 0
            val base = dp(inputBar.themedHeight)
            return if (floatingKeyboard.isActive) floatingKeyboard.scaledPx(base) else base
        }

    private fun syncHostHeight() {
        if (lastKeyboardHeightPx <= 0) return
        val barHeight = if (pageHost.isBarVisible) barSlotHeightPx else 0
        pageHost.setTotalHeight(lastKeyboardHeightPx + barHeight)
    }

    /** Recomputes the card's fixed chrome after the visible top area changed. */
    private fun syncFloatingChromeHeight() {
        floatingKeyboard.setBaseFixedCardHeight(floatingBaseFixedHeightPx)
        syncHostHeight()
        floatingKeyboard.onChromeHeightChanged()
    }

    private val updateWindowViewHeightJob: Job

    override val di = DI {
        bindInstance<InputView> { this@InputView }
        bindInstance<ContextThemeWrapper> { themedContext }
        bindInstance<ThemeScope> { scope }
        bindInstance<Theme> { scope.theme }
        bindInstance<TrimeInputMethodService> { service }
        bindInstance<RimeConnection> { rime }
        bindSingleton { InputBroadcaster() }
        bindSingleton { FloatingKeyboardDelegate(di) }
        bindSingleton { PopupDelegate(di) }
        bindSingleton { EnterKeyDisplayDelegate(di) }
        bindSingleton { PreeditDelegate(di) }
        bindSingleton { CommonKeyboardActionListener(di) }
        bindSingleton { InputHost(di) }
        bindSingleton<InputPageFactory> { TrimeInputPageFactory(di) }
        bindSingleton { InputNavigator(di) }
        bindSingleton { InputBarDelegate(di) }
        bindSingleton { CandidatePagingSession(rime, service.lifecycleScope) }
        bindSingleton { CompactCandidateDelegate(di) }
        bindSingleton { KeyboardPage(di) }
        bindSingleton { LiquidPage(di) }
    }

    private val broadcaster: InputBroadcaster by instance()
    private val floatingKeyboard: FloatingKeyboardDelegate by instance()
    private val popup: PopupDelegate by instance()
    private val enterKeyDisplay: EnterKeyDisplayDelegate by instance()
    private val preedit: PreeditDelegate by instance()
    private val pageHost: InputHost by instance()
    private val candidateSession: CandidatePagingSession by instance()
    private val navigator: InputNavigator by instance()
    private val inputBar: InputBarDelegate by instance()
    private val keyboardPage: KeyboardPage by instance()
    private val liquidPage: LiquidPage by instance()

    private val candidatesMode by AppPrefs.defaultInstance().candidates.mode

    private val keyboardSidePadding = theme.style.keyboardPadding
    private val keyboardSidePaddingLandscape = theme.style.keyboardPaddingLand
    private val keyboardBottomPadding = theme.style.keyboardPaddingBottom
    private val keyboardBottomPaddingLandscape = theme.style.keyboardPaddingLandBottom

    private val keyboardSidePaddingPx: Int
        get() {
            // The floating card uses the portrait padding and zooms with it.
            val value =
                if (!floatingKeyboard.isActive && context.isLandscapeMode()) {
                    keyboardSidePaddingLandscape
                } else {
                    keyboardSidePadding
                }
            val base = dp(value)
            return if (floatingKeyboard.isActive) floatingKeyboard.scaledPx(base) else base
        }

    private var lastAppearanceState = Triple(false, false, false)
    private var lastFloatingState: Pair<Boolean, Boolean>? = null

    private var lastKeyboardWidth = 0
    private var lastKeyboardHeight = 0

    private fun broadcastKeyAppearanceUpdate() {
        val composing = rime.run { statusCached.isComposing }
        val hasMenu = rime.run { hasMenu }
        val paging = rime.run { paging }
        val current = Triple(composing, hasMenu, paging)
        if (current != lastAppearanceState) {
            lastAppearanceState = current
            broadcaster.onKeyAppearanceUpdate(current.first, current.second, current.third)
        }
    }

    private val keyboardBottomPaddingPx: Int
        get() {
            // The floating card uses the portrait padding and zooms with it.
            val value =
                if (!floatingKeyboard.isActive && context.isLandscapeMode()) {
                    keyboardBottomPaddingLandscape
                } else {
                    keyboardBottomPadding
                }
            val base = dp(value)
            return if (floatingKeyboard.isActive) floatingKeyboard.scaledPx(base) else base
        }

    /** The floating card's chrome height at 100%, before the key area. */
    private val floatingBaseFixedHeightPx: Int
        get() = FloatingKeyboardGeometry.fixedCardHeight(
            barVisible = pageHost.isBarVisible,
            barHeight = dp(inputBar.themedHeight),
            controlsHeight = floatingKeyboard.baseControlsHeight,
            bottomPadding = dp(keyboardBottomPadding),
        )

    val keyboardView: View

    /** Restyles colors after a scheme switch without rebuilding the view tree. */
    fun refreshColors() {
        refreshKeyboardBackground()
        floatingKeyboard.refreshColors()
        popup.refreshColors()
        inputBar.refreshColors()
        preedit.refreshColors()
        // Restyles every page that has a view, including the ones cached below
        // the current route; a page built later picks up the new scheme itself.
        pageHost.refreshColors()
    }

    /** Samples `keyboard_background` for the current keyboard size. */
    private fun refreshKeyboardBackground() {
        val width = keyboardView.width
        val height = keyboardView.height
        if (width <= 0 || height <= 0) return
        keyboardBackground.imageDrawable = scope.drawable("keyboard_background", width, height)
    }

    private var drawablesTrimmed = false

    /** Releases cached keyboards and, when hidden, image drawables and bitmap caches. */
    fun trimMemory(level: Int) {
        keyboardPage.trimCache()
        if (level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        drawablesTrimmed = true
        keyboardPage.releaseKeyDrawables()
        keyboardBackground.imageDrawable = null
        inputBar.releaseDrawables()
        ColorManager.trimMemory(level)
    }

    /** Rebuilds image drawables released by [trimMemory] when the window is shown again. */
    fun restoreDrawablesAfterTrim() {
        if (!drawablesTrimmed) return
        drawablesTrimmed = false
        inputBar.refreshColors()
        refreshKeyboardBackground()
    }

    init {
        floatingKeyboard.initialize()

        // MUST call before any operation. Pages manage their own subscription:
        // the host registers them when they are created.
        val receivers: List<InputBroadcastReceiver> by allInstances()
        receivers.filterNot { it is InputPage }
            .forEach { broadcaster.addReceiver(it) }

        pageHost.onPageChanged = { page ->
            inputBar.bindPage(page)
            floatingKeyboard.onPageChanged(page)
            floatingKeyboard.applyFloatingCollapsedState()
            syncFloatingChromeHeight()
        }
        pageHost.onBarVisibilityChanged = {
            floatingKeyboard.applyFloatingCollapsedState()
            syncFloatingChromeHeight()
        }
        pageHost.barEnabled = !hideBarByPreference
        // Show the keyboard first: building the bar evaluates the theme's
        // toolbar actions, which read `KeyboardPage.currentKeyboard`, and that
        // is only set once the keyboard page builds its view.
        navigator.start()
        pageHost.setBar(inputBar.view, dp(inputBar.themedHeight))

        keyboardView =
            constraintLayout {
                isMotionEventSplittingEnabled = true
                add(
                    keyboardBackground,
                    lParams(matchParent, matchParent) {
                        centerInParent()
                    },
                )
                add(
                    pageHost.view,
                    lParams {
                        startOfParent()
                        endOfParent()
                        below(floatingKeyboard.cardControls)
                        above(bottomPaddingSpace)
                    },
                )
                add(
                    bottomPaddingSpace,
                    lParams {
                        startOfParent()
                        endOfParent()
                        bottomOfParent()
                    },
                )
                add(
                    floatingKeyboard.cardControls,
                    lParams(matchParent, wrapContent) {
                        topOfParent()
                        endOfParent()
                    },
                )
            }

        // The background can only be sampled once the keyboard has a size, which
        // rotation and height changes alter.
        keyboardView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.width != lastKeyboardWidth || v.height != lastKeyboardHeight) {
                lastKeyboardWidth = v.width
                lastKeyboardHeight = v.height
                refreshKeyboardBackground()
            }
        }

        updateWindowViewHeightJob =
            service.lifecycleScope.launch {
                keyboardPage.currentKeyboardHeight.collect {
                    lastKeyboardHeightPx = it
                    syncHostHeight()
                }
            }

        add(
            keyboardView,
            lParams(matchParent, wrapContent) {
                centerHorizontally()
                bottomOfParent()
            },
        )

        add(
            preedit.ui.root,
            lParams(wrapContent, wrapContent) {
                startToStartOf(keyboardView)
                endToEndOf(keyboardView)
                bottomToTopOf(keyboardView)
                constrainedWidth = true
                horizontalBias = 0f
            },
        )
        preedit.onOverlayBoundsChanged = {
            floatingKeyboard.onOverlayGeometryChanged()
        }

        add(
            floatingKeyboard.heightLimitHint,
            lParams(wrapContent, wrapContent) {
                startOfParent()
                topOfParent()
            },
        )

        floatingKeyboard.attach(this, keyboardView) { updateKeyboardSize() }
        floatingKeyboard.setOnFloatingScaleChanged { applyFloatingChrome() }
        floatingKeyboard.setOnCollapsedChanged {
            syncFloatingState()
        }

        // Must run after keyboardView has layout params; it may reset the
        // floating geometry of the card.
        updateKeyboardSize()
        // The page area's height is dynamic and must survive the layout params
        // set when adding the host to this view.
        syncHostHeight()

        add(
            popup.root,
            lParams(matchParent, matchParent) {
                centerInParent()
            },
        )
    }

    val isFloatingKeyboardActive: Boolean
        get() = floatingKeyboard.isActive

    val isFloatingKeyboardCollapsed: Boolean
        get() = floatingKeyboard.isCollapsed

    fun getFloatingKeyboardBounds(out: Rect): Boolean = floatingKeyboard.getBounds(out)

    /** Re-applies the floating mode after the persisted preference changed. */
    fun updateFloatingMode() = floatingKeyboard.updateFloatingMode()

    /** Moves the keyboard into a floating window or back. */
    fun setFloatingMode(floating: Boolean) = floatingKeyboard.setFloatingMode(floating)

    fun setFloatingCollapsed(collapsed: Boolean) = floatingKeyboard.setCollapsed(collapsed)

    fun beginFloatingResize(rawX: Float): Boolean = floatingKeyboard.beginFloatingResize(rawX)

    fun updateFloatingResize(rawX: Float) = floatingKeyboard.updateFloatingResize(rawX)

    fun endFloatingResize() = floatingKeyboard.endFloatingResize()

    fun cancelFloatingResize() = floatingKeyboard.cancelFloatingResize()

    private enum class FloatingGesture { Drag, Resize }

    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop }
    private val barBounds = Rect()
    private val hitTestRect = Rect()
    private val cardLocation = intArrayOf(0, 0)
    private var pendingFloatingGesture: FloatingGesture? = null
    private var floatingGestureActive = false
    private var gestureDownRawX = 0f
    private var gestureDownRawY = 0f

    private fun findDeepestViewUnder(
        view: View,
        rawX: Float,
        rawY: Float,
    ): View? {
        if (view.visibility != View.VISIBLE) return null
        if (!view.getGlobalVisibleRect(hitTestRect) ||
            rawX < hitTestRect.left ||
            rawX >= hitTestRect.right ||
            rawY < hitTestRect.top ||
            rawY >= hitTestRect.bottom
        ) {
            return null
        }
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) {
                findDeepestViewUnder(view.getChildAt(index), rawX, rawY)?.let { return it }
            }
        }
        return view
    }

    private fun isPointInView(
        view: View,
        rawX: Float,
        rawY: Float,
    ): Boolean {
        if (view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) return false
        if (!view.getGlobalVisibleRect(hitTestRect)) return false
        return rawX >= hitTestRect.left &&
            rawX < hitTestRect.right &&
            rawY >= hitTestRect.top &&
            rawY < hitTestRect.bottom
    }

    private fun isScrollableTarget(target: View?): Boolean {
        var current = target
        while (current != null && current !== keyboardView) {
            if (current.canScrollHorizontally(-1) ||
                current.canScrollHorizontally(1) ||
                current.canScrollVertically(-1) ||
                current.canScrollVertically(1)
            ) {
                return true
            }
            current = current.parent as? View
        }
        return false
    }

    private fun isInteractiveTarget(target: View?): Boolean {
        var current = target
        while (current != null && current !== keyboardView) {
            if (current is GestureFrame ||
                current.isClickable ||
                current.isLongClickable ||
                current.canScrollHorizontally(-1) ||
                current.canScrollHorizontally(1) ||
                current.canScrollVertically(-1) ||
                current.canScrollVertically(1)
            ) {
                return true
            }
            current = current.parent as? View
        }
        return false
    }

    private fun isInBar(rawX: Float, rawY: Float): Boolean = pageHost.getBarBoundsOnScreen(barBounds) &&
        rawX >= barBounds.left &&
        rawX < barBounds.right &&
        rawY >= barBounds.top &&
        rawY < barBounds.bottom

    private fun detectFloatingGesture(event: MotionEvent): FloatingGesture? {
        if (!floatingKeyboard.isActive) return null
        val rawX = event.rawX
        val rawY = event.rawY
        if (isPointInView(preedit.ui.root, rawX, rawY)) return null
        val popupTarget = findDeepestViewUnder(popup.root, rawX, rawY)
        if (popupTarget != null && popupTarget !== popup.root) return null
        val cardWidth = keyboardView.width
        val cardHeight = keyboardView.height
        if (cardWidth <= 0 || cardHeight <= 0) return null
        keyboardView.getLocationOnScreen(cardLocation)
        val cardLeft = cardLocation[0]
        val cardTop = cardLocation[1]
        if (rawX < cardLeft || rawX >= cardLeft + cardWidth || rawY < cardTop || rawY >= cardTop + cardHeight) {
            return null
        }
        val localX = rawX - cardLeft
        val localY = rawY - cardTop
        if (!floatingKeyboard.isCollapsed) {
            val inBottomPadding = bottomPaddingSpace.height > 0 && localY >= bottomPaddingSpace.top
            if (inBottomPadding) return FloatingGesture.Resize
        }
        val target = findDeepestViewUnder(keyboardView, rawX, rawY)
        // Keep taps on toolbar buttons working, but let a drag that starts on
        // them move the card instead of being swallowed by the button.
        val inDragBorder = localY <= dp(DRAG_BORDER_ZONE_DP)
        val inBar = isInBar(rawX, rawY)
        if (inDragBorder || (inBar && !isScrollableTarget(target))) return FloatingGesture.Drag
        if (isInteractiveTarget(target)) return null
        if (!floatingKeyboard.isCollapsed) {
            val corner = floatingKeyboard.scaledPx(dp(RESIZE_CORNER_DP))
            val inCorner = localX >= cardWidth - corner && localY >= cardHeight - corner
            if (inCorner) return FloatingGesture.Resize
        }
        return null
    }

    private fun hasPassedTouchSlop(event: MotionEvent): Boolean {
        val dx = event.rawX - gestureDownRawX
        val dy = event.rawY - gestureDownRawY
        return dx * dx + dy * dy > touchSlop * touchSlop
    }

    private fun startFloatingGesture(
        gesture: FloatingGesture,
        event: MotionEvent,
    ): Boolean = when (gesture) {
        FloatingGesture.Drag -> floatingKeyboard.beginFloatingDrag(event.rawX, event.rawY)
        FloatingGesture.Resize -> floatingKeyboard.beginFloatingResize(event.rawX)
    }

    private fun updateFloatingGesture(
        gesture: FloatingGesture,
        event: MotionEvent,
    ) {
        when (gesture) {
            FloatingGesture.Drag -> floatingKeyboard.updateFloatingDrag(event.rawX, event.rawY)
            FloatingGesture.Resize -> floatingKeyboard.updateFloatingResize(event.rawX)
        }
    }

    private fun finishFloatingGesture(gesture: FloatingGesture) {
        when (gesture) {
            FloatingGesture.Drag -> floatingKeyboard.endFloatingDrag()
            FloatingGesture.Resize -> floatingKeyboard.endFloatingResize()
        }
    }

    private fun cancelFloatingGesture(gesture: FloatingGesture) {
        when (gesture) {
            FloatingGesture.Drag -> floatingKeyboard.cancelFloatingDrag()
            FloatingGesture.Resize -> floatingKeyboard.cancelFloatingResize()
        }
    }

    private fun resetFloatingGesture() {
        pendingFloatingGesture = null
        floatingGestureActive = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            pendingFloatingGesture = detectFloatingGesture(ev)
            floatingGestureActive = false
            gestureDownRawX = ev.rawX
            gestureDownRawY = ev.rawY
            return false
        }
        val gesture = pendingFloatingGesture ?: return false
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                if (floatingGestureActive) return true
                if (!hasPassedTouchSlop(ev)) return false
                floatingGestureActive = startFloatingGesture(gesture, ev)
                if (!floatingGestureActive) {
                    resetFloatingGesture()
                    return false
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (floatingGestureActive) return true
                resetFloatingGesture()
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val gesture = pendingFloatingGesture ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                floatingGestureActive = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!floatingGestureActive) {
                    if (!hasPassedTouchSlop(event)) return true
                    floatingGestureActive = startFloatingGesture(gesture, event)
                    if (!floatingGestureActive) {
                        resetFloatingGesture()
                        return false
                    }
                    return true
                }
                updateFloatingGesture(gesture, event)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (floatingGestureActive) finishFloatingGesture(gesture)
                resetFloatingGesture()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (floatingGestureActive) cancelFloatingGesture(gesture)
                resetFloatingGesture()
                return true
            }
        }
        return true
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        floatingKeyboard.onSizeChanged(w, h, oldw, oldh)
    }

    private fun updateBottomPaddingMargin() {
        bottomPaddingSpace.updateLayoutParams<LayoutParams> {
            // The floating card is lifted above the navigation bar by its own
            // bottom margin; the docked keyboard reserves the inset here.
            bottomMargin = if (floatingKeyboard.isActive) 0 else navBarBottomInset
        }
    }

    private fun syncFloatingState() {
        val state = floatingKeyboard.isActive to floatingKeyboard.isCollapsed
        inputBar.setFloatingState(state.first, state.second)
        if (lastFloatingState != state) {
            lastFloatingState = state
            broadcaster.onFloatingStateChanged(state.first, state.second)
        }
    }

    /** Scales the bar and paddings; the keys are rebuilt after the gesture. */
    private fun applyFloatingChrome() {
        floatingKeyboard.applyScale()
        floatingKeyboard.setBaseFixedCardHeight(floatingBaseFixedHeightPx)
        val inputBarHeight = barSlotHeightPx
        pageHost.setBarHeight(inputBarHeight)
        inputBar.setFloatingScale(floatingKeyboard.scalePercent)
        bottomPaddingSpace.updateLayoutParams {
            height = keyboardBottomPaddingPx
        }
        updateBottomPaddingMargin()
        val sidePadding = keyboardSidePaddingPx
        // The page content is inset by the side padding; the bar keeps its own
        // padding so its background still spans the full width.
        pageHost.setContentPadding(sidePadding, sidePadding)
        preedit.ui.root.setPadding(sidePadding, 0, sidePadding, 0)
        inputBar.view.setPadding(sidePadding, 0, sidePadding, 0)
        syncHostHeight()
    }

    private fun updateKeyboardSize() {
        applyFloatingChrome()
        floatingKeyboard.applyFloatingCollapsedState()
        syncFloatingState()
        if (floatingKeyboard.isActive) {
            floatingKeyboard.applyFloatingGeometry()
        } else {
            floatingKeyboard.resetFloatingGeometry()
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        dockedBottomInset = getNavBarBottomInset(insets)
        floatingKeyboard.onApplyWindowInsets(insets, dockedBottomInset)
        updateBottomPaddingMargin()
        return insets
    }

    fun startInput(
        info: EditorInfo,
        restarting: Boolean = false,
    ) {
        updateEnterKeyLabel(info)
        broadcaster.onStartInput(info)
        if (!restarting) {
            navigator.resetTo(InputRoute.Keyboard)
        }
        // A manual landscape dock only lasts while the card is visible.
        floatingKeyboard.onInputViewShown()
    }

    /**
     * The system back key collapses the expanded candidates instead of hiding
     * the whole input method. Other pages keep the old behaviour.
     */
    fun handleBackPressed(): Boolean = if (navigator.currentRoute is InputRoute.Candidates) navigator.back() else false

    /** Forgets a manual landscape dock once the input view is hidden. */
    fun onInputViewHidden() {
        if (floatingGestureActive) {
            pendingFloatingGesture?.let(::cancelFloatingGesture)
        }
        resetFloatingGesture()
        floatingKeyboard.onInputViewHidden()
        preedit.dismissTouchWindow()
    }

    fun updateEnterKeyLabel(info: EditorInfo) {
        enterKeyDisplay.updateLabelOnEditorInfo(info)
    }

    override fun handleRimeMessage(it: RimeMessage<*>) {
        when (it) {
            is RimeMessage.SchemaMessage -> {
                broadcaster.onRimeSchemaUpdated(it.data)

                navigator.resetTo(InputRoute.Keyboard)
            }

            is RimeMessage.OptionMessage -> {
                broadcaster.onRimeOptionUpdated(it.data)

                if (it.data.option == "_liquid_keyboard") {
                    ContextCompat.getMainExecutor(service).execute {
                        navigator.open(InputRoute.Liquid)
                        liquidPage.setDataByIndex(0)
                    }
                }
            }

            is RimeMessage.CompositionMessage -> {
                val data = if (candidatesMode == PopupCandidatesMode.ALWAYS_SHOW) {
                    CompositionProto()
                } else {
                    it.data
                }
                broadcaster.onCompositionUpdate(data)
            }

            is RimeMessage.BulkCandidatesMessage -> {
                broadcaster.onCandidateListUpdate(it.data)
            }

            else -> {}
        }
        broadcastKeyAppearanceUpdate()
    }

    fun updateSelection(
        start: Int,
        end: Int,
    ) {
        broadcaster.onSelectionUpdate(start, end)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleInlineSuggestions(response: InlineSuggestionsResponse): Boolean = inputBar.handleInlineSuggestions(response)

    override fun onDetachedFromWindow() {
        ViewCompat.setOnApplyWindowInsetsListener(this, null)
        // cancel the notification job and clear all broadcast receivers,
        // implies that InputView should not be attached again after detached.
        updateWindowViewHeightJob.cancel()
        navigator.disposeAll()
        candidateSession.dispose()
        popup.root.removeAllViews()
        broadcaster.clear()
        resetFloatingGesture()
        floatingKeyboard.onDetachedFromWindow()
        preedit.dismissTouchWindow()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val DRAG_BORDER_ZONE_DP = 12
        private const val RESIZE_CORNER_DP = 32
    }
}
