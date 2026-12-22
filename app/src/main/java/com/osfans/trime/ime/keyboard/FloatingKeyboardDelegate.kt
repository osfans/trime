/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.composition.PreeditDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.page.InputHost
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.popup.PopupDelegate
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.systemservices.windowManager
import kotlin.math.roundToInt

/**
 * Runtime state and behaviour of the floating keyboard card.
 *
 * The input view owns the card's view tree and the docked layout; this delegate
 * owns the floating-only views, geometry, gestures and persisted state.
 */
class FloatingKeyboardDelegate(override val di: DI) : DIAware {
    private val service: TrimeInputMethodService by instance()
    private val context: ContextThemeWrapper by instance()
    private val scope: ThemeScope by instance()
    private val preedit: PreeditDelegate by instance()
    private val popup: PopupDelegate by instance()
    private val keyboardPage: KeyboardPage by instance()
    private val pageHost: InputHost by instance()

    private val prefs = AppPrefs.defaultInstance()

    /** Set by [attach] once the input view's tree exists. */
    private var host: ViewGroup? = null
    private var keyboardView: View? = null
    private var onKeyboardSizeChanged: (() -> Unit)? = null

    private val collapseButton =
        ImageView(context).apply {
            setImageResource(R.drawable.ic_sym_expand_less_24)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.floating_keyboard_collapse)
            imageTintList = ColorStateList.valueOf(scope.colors.keyTextColor)
            isClickable = true
            isFocusable = true
            setOnClickListener { setCollapsed(!floatingCollapsed) }
        }

    private val dockButton =
        ImageView(context).apply {
            setImageResource(R.drawable.ic_sym_dock_to_bottom_24)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.floating_keyboard_dock)
            imageTintList = ColorStateList.valueOf(scope.colors.keyTextColor)
            isClickable = true
            isFocusable = true
            setOnClickListener { setFloatingMode(false) }
        }

    val cardControls: View =
        LinearLayout(context).apply {
            id = View.generateViewId()
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            visibility = View.GONE
            addView(
                collapseButton,
                LinearLayout.LayoutParams(
                    context.dp(FLOATING_CARD_CONTROL_BUTTON_SIZE_DP),
                    context.dp(FLOATING_CARD_CONTROL_BUTTON_SIZE_DP),
                ),
            )
            addView(
                dockButton,
                LinearLayout.LayoutParams(
                    context.dp(FLOATING_CARD_CONTROL_BUTTON_SIZE_DP),
                    context.dp(FLOATING_CARD_CONTROL_BUTTON_SIZE_DP),
                ),
            )
        }

    val baseControlsHeight: Int
        get() = context.dp(FLOATING_CARD_CONTROLS_HEIGHT_DP)

    val controlsHeight: Int
        get() = scaledPx(baseControlsHeight)

    /** Shown when the resize gesture is stopped by the card's height limit. */
    val heightLimitHint =
        TextView(context).apply {
            setText(R.string.floating_keyboard_height_limit)
            setTextColor(scope.colors.keyTextColor)
            textSize = FLOATING_HINT_TEXT_SIZE_SP
            gravity = Gravity.CENTER
            maxLines = 2
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(
                context.dp(FLOATING_HINT_PADDING_HORIZONTAL_DP),
                context.dp(FLOATING_HINT_PADDING_VERTICAL_DP),
                context.dp(FLOATING_HINT_PADDING_HORIZONTAL_DP),
                context.dp(FLOATING_HINT_PADDING_VERTICAL_DP),
            )
            background =
                GradientDrawable().apply {
                    setColor(scope.colors.backColor)
                    cornerRadius = context.dp(FLOATING_HINT_CORNER_RADIUS_DP).toFloat()
                }
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }

    private var floatingCornerRadiusPx = context.dp(FLOATING_CARD_CORNER_RADIUS_DP)

    private val floatingOutlineProvider =
        object : ViewOutlineProvider() {
            override fun getOutline(
                view: View,
                outline: Outline,
            ) {
                outline.setRoundRect(
                    0,
                    0,
                    view.width,
                    view.height,
                    floatingCornerRadiusPx.toFloat(),
                )
            }
        }

    private val currentFloatingScale: Int
        get() = if (floatingActive) keyboardPage.floatingScalePercent else 100

    val scalePercent: Int
        get() = currentFloatingScale

    private val floatingKeyboardBoundsLocation = IntArray(2)
    private val floatingPreeditLocation = IntArray(2)
    private val floatingPopupBounds = Rect()

    private var floatingSystemInsets = Insets.NONE
    private var dockedBottomInset = 0
    private var baseFixedCardHeightPx = 0

    private var onFloatingScaleChanged: ((Int) -> Unit)? = null
    private var lastNotifiedScale = -1
    private var onCollapsedChanged: ((Boolean) -> Unit)? = null

    private var floatingActive = false

    /** A manual dock in landscape lasts until the view is hidden or rotated. */
    private var landscapeDockOverride = false
    private var pendingModeReevaluation = false

    private var lastWindowLandscape: Boolean? = null

    private var floatingCollapsed = false

    private var floatingDragging = false
    private var floatingResizing = false

    private var keyboardRefreshPosted = false

    /** Whether the posted rebuild also has to re-evaluate the landscape variant. */
    private var keyboardRefreshReevaluatesKeyboard = false

    private var dragStartRawX = 0f
    private var dragStartRawY = 0f
    private var dragStartTranslationX = 0f
    private var dragStartTranslationY = 0f

    private var resizeStartRawX = 0f
    private var resizeStartWidth = 0
    private var resizeLastWidth = 0
    private var resizeChanged = false

    val isActive: Boolean get() = floatingActive

    val systemInsets: Insets get() = floatingSystemInsets

    /**
     * Resolves the initial mode before the keyboard window creates its view.
     * Must be called by the input view before caching the keyboard window.
     */
    fun initialize() {
        // Landscape starts in the floating card. The measured window shape
        // takes over in onSizeChanged(), but this keeps the first layout from
        // building the docked keyboard in the common case.
        floatingActive =
            prefs.floatingKeyboard.portraitFloat.getValue() || configurationIsLandscape()
        floatingCollapsed =
            floatingActive && prefs.floatingKeyboard.collapsed.getValue()
        if (!floatingActive) clearPersistedCollapsed()
        keyboardPage.isFloating = floatingActive
        if (floatingActive) {
            keyboardPage.floatingScalePercent = floatingScalePreference()
        }
    }

    private fun clearPersistedCollapsed() {
        if (prefs.floatingKeyboard.collapsed.getValue()) {
            prefs.floatingKeyboard.collapsed.setValue(false)
        }
    }

    /**
     * Binds the delegate to the input view's tree.
     *
     * [onKeyboardSizeChanged] lets the delegate ask the input view to re-apply
     * its docked layout after the floating mode changed.
     */
    fun attach(
        host: ViewGroup,
        keyboardView: View,
        onKeyboardSizeChanged: () -> Unit,
    ) {
        this.host = host
        this.keyboardView = keyboardView
        this.onKeyboardSizeChanged = onKeyboardSizeChanged
        keyboardView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                if (floatingActive) {
                    positionFloatingCard()
                } else {
                    updateOverlayPositions()
                }
                service.requestInputViewInsetsUpdate()
                if (floatingActive && !floatingCollapsed && !floatingDragging && !resizeChanged) {
                    keyboardView.post { if (this@FloatingKeyboardDelegate.host != null) reconcileFloatingScale() }
                }
            }
        }
    }

    /** Restyles colors after a scheme switch without rebuilding the view tree. */
    fun refreshColors() {
        heightLimitHint.setTextColor(scope.colors.keyTextColor)
        (heightLimitHint.background as? GradientDrawable)?.setColor(scope.colors.backColor)
        val color = ColorStateList.valueOf(scope.colors.keyTextColor)
        collapseButton.imageTintList = color
        dockButton.imageTintList = color
    }

    fun getBounds(out: Rect): Boolean {
        val keyboardView = keyboardView ?: return false
        if (!floatingActive || keyboardView.width <= 0 || keyboardView.height <= 0) return false
        keyboardView.getLocationInWindow(floatingKeyboardBoundsLocation)
        out.set(
            floatingKeyboardBoundsLocation[0],
            floatingKeyboardBoundsLocation[1],
            floatingKeyboardBoundsLocation[0] + keyboardView.width,
            floatingKeyboardBoundsLocation[1] + keyboardView.height,
        )
        val preeditView = preedit.ui.root
        if (preeditView.visibility == View.VISIBLE && preeditView.width > 0 && preeditView.height > 0) {
            preeditView.getLocationInWindow(floatingPreeditLocation)
            out.union(
                floatingPreeditLocation[0],
                floatingPreeditLocation[1],
                floatingPreeditLocation[0] + preeditView.width,
                floatingPreeditLocation[1] + preeditView.height,
            )
        }
        // The popup layer is full-screen and can extend past the card. Those
        // parts still belong to the IME window and must stay touchable.
        if (popup.getVisibleBounds(floatingPopupBounds)) {
            out.union(floatingPopupBounds)
        }
        return true
    }

    /** The card's height at 100%, excluding the key area. */
    fun setBaseFixedCardHeight(height: Int) {
        baseFixedCardHeightPx = height.coerceAtLeast(0)
    }

    /** Refits the card after a page changed the visible top chrome. */
    fun onChromeHeightChanged() {
        reconcileFloatingScale()
    }

    /** Lets the input view resize the card's chrome with the same scale. */
    fun setOnFloatingScaleChanged(listener: ((Int) -> Unit)?) {
        onFloatingScaleChanged = listener
    }

    fun setOnCollapsedChanged(listener: ((Boolean) -> Unit)?) {
        onCollapsedChanged = listener
    }

    /** Re-anchors overlays and refits the card when the preedit geometry changes. */
    fun onOverlayGeometryChanged() {
        updateOverlayPositions()
        reconcileFloatingScale()
    }

    /** Scales a base pixel dimension by the current floating scale. */
    fun scaledPx(base: Int): Int = FloatingKeyboardGeometry.scaledDimension(base, currentFloatingScale)

    fun applyScale() {
        val scale = currentFloatingScale
        floatingCornerRadiusPx = scaledPx(context.dp(FLOATING_CARD_CORNER_RADIUS_DP))
        heightLimitHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, FLOATING_HINT_TEXT_SIZE_SP * scale / 100f)
        val hintPaddingH = scaledPx(context.dp(FLOATING_HINT_PADDING_HORIZONTAL_DP))
        val hintPaddingV = scaledPx(context.dp(FLOATING_HINT_PADDING_VERTICAL_DP))
        heightLimitHint.setPadding(hintPaddingH, hintPaddingV, hintPaddingH, hintPaddingV)
        (heightLimitHint.background as? GradientDrawable)?.cornerRadius =
            scaledPx(context.dp(FLOATING_HINT_CORNER_RADIUS_DP)).toFloat()
        cardControls.updateLayoutParams<ConstraintLayout.LayoutParams> {
            height = controlsHeight
        }
        cardControls.setPadding(
            0,
            0,
            scaledPx(context.dp(FLOATING_CARD_CONTENT_PADDING_DP)),
            0,
        )
        val buttonSize = scaledPx(context.dp(FLOATING_CARD_CONTROL_BUTTON_SIZE_DP))
        val buttonPadding = scaledPx(context.dp(FLOATING_CARD_CONTROL_BUTTON_PADDING_DP))
        listOf(collapseButton, dockButton).forEach { button ->
            button.updateLayoutParams<LinearLayout.LayoutParams> {
                width = buttonSize
                height = buttonSize
            }
            button.setPadding(buttonPadding, buttonPadding, buttonPadding, buttonPadding)
        }
        keyboardView?.invalidateOutline()
        if (heightLimitHint.visibility == View.VISIBLE) {
            heightLimitHint.post { if (host != null) updateOverlayPositions() }
        }
    }

    private fun notifyFloatingScaleChanged(scale: Int) {
        if (lastNotifiedScale == scale) return
        lastNotifiedScale = scale
        onFloatingScaleChanged?.invoke(scale)
    }

    private fun showHeightLimitHint() {
        val cardWidth = keyboardView?.width ?: 0
        if (cardWidth > 0) {
            heightLimitHint.maxWidth = (cardWidth - 2 * scaledDp(FLOATING_CARD_CONTENT_PADDING_DP)).coerceAtLeast(1)
        }
        if (heightLimitHint.visibility != View.VISIBLE) {
            heightLimitHint.visibility = View.VISIBLE
        }
        updateOverlayPositions()
        heightLimitHint.post { if (host != null) updateOverlayPositions() }
    }

    private fun hideHeightLimitHint() {
        if (heightLimitHint.visibility != View.GONE) {
            heightLimitHint.visibility = View.GONE
        }
    }

    fun onInputViewHidden() {
        if (floatingDragging) cancelFloatingDrag()
        if (floatingResizing) cancelFloatingResize()
        floatingDragging = false
        floatingResizing = false
        resizeChanged = false
        resizeLastWidth = 0
        host?.parent?.requestDisallowInterceptTouchEvent(false)
        keyboardPage.setLayoutRefreshSuspended(false)
        landscapeDockOverride = false
        pendingModeReevaluation = true
        hideHeightLimitHint()
    }

    /** Re-applies the landscape default after a hidden input view is shown. */
    fun onInputViewShown() {
        if (!pendingModeReevaluation) return
        pendingModeReevaluation = false
        val host = host ?: return
        if (keyboardView == null || host.width <= 0 || host.height <= 0) return
        applyEffectiveFloatingMode()
    }

    /**
     * Landscape detection from the measured window. It is more accurate than
     * the configuration in split screen, where the input method window follows
     * the app window and not the device.
     */
    private fun isLandscapeWindow(): Boolean {
        val host = host ?: return false
        return host.width > 0 && host.height > 0 && host.width > host.height
    }

    private fun configurationIsLandscape(): Boolean = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun scaledDp(valueDp: Int): Int = FloatingKeyboardGeometry.scaledDimension(context.dp(valueDp), currentFloatingScale)

    /** The physical display size, including the space used by system bars. */
    private fun realDisplaySize(): Point {
        val point = Point()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.windowManager.maximumWindowMetrics.bounds
            point.set(bounds.width(), bounds.height())
        } else {
            @Suppress("DEPRECATION")
            context.windowManager.defaultDisplay.getRealSize(point)
        }
        return point
    }

    private fun floatingSafeWidth(): Int {
        val host = host ?: return 1
        return (host.width - floatingSystemInsets.left - floatingSystemInsets.right).coerceAtLeast(1)
    }

    /** The bottom edge the card rests on, used by layout, gestures and limits. */
    private fun floatingSafeBottom(): Int = maxOf(dockedBottomInset, floatingSystemInsets.bottom)

    /**
     * The real display short side, so 100% matches the docked portrait width.
     * Resources metrics can exclude system bars in landscape and shrink it.
     */
    private fun floatingBaseWidth(): Int {
        val display = realDisplaySize()
        return minOf(display.x, display.y)
            .coerceAtMost(floatingSafeWidth())
            .coerceAtLeast(1)
    }

    private fun floatingWidthMaxScalePercent(): Int {
        val baseWidth = floatingBaseWidth()
        return (floatingSafeWidth() * 100f / baseWidth)
            .toInt()
            .coerceIn(
                FloatingKeyboardGeometry.MIN_WIDTH_PERCENT,
                FloatingKeyboardGeometry.ABSOLUTE_MAX_WIDTH_PERCENT,
            )
    }

    private fun floatingMaxWidth(
        baseWidth: Int,
        maxScale: Int,
    ): Int = (baseWidth * maxScale / 100f)
        .roundToInt()
        .coerceAtMost(floatingSafeWidth())

    private fun floatingMaxScalePercent(): Int {
        val widthPercent = floatingWidthMaxScalePercent()
        if (floatingCollapsed) return widthPercent
        val baseKeyHeight = keyboardPage.baseKeyboardHeightPx
        val host = host
        if (baseKeyHeight <= 0 || host == null) {
            return widthPercent
        }
        val baseCardHeight = baseFixedCardHeightPx + baseKeyHeight
        val safeTop = floatingSystemInsets.top
        val preeditHeight = floatingPreeditHeight()
        val availableHeight = (host.height - safeTop - floatingSafeBottom() - preeditHeight).coerceAtLeast(1)
        return FloatingKeyboardGeometry.maxScalePercent(
            widthPercent = widthPercent,
            availableHeight = availableHeight,
            baseCardHeight = baseCardHeight,
        )
    }

    private fun floatingScalePreference(): Int {
        val landscape = isLandscapeWindow() || ((host?.width ?: 0) <= 0 && configurationIsLandscape())
        return if (landscape) {
            prefs.floatingKeyboard.scaleLandscape.getValue()
        } else {
            prefs.floatingKeyboard.scalePortrait.getValue()
        }
    }

    private fun setFloatingScalePreference(percent: Int) {
        if (isLandscapeWindow()) {
            prefs.floatingKeyboard.scaleLandscape.setValue(percent)
        } else {
            prefs.floatingKeyboard.scalePortrait.setValue(percent)
        }
    }

    /** Coalesces rebuilds requested while a layout pass is still running. */
    private fun scheduleKeyboardRefresh(reevaluateKeyboard: Boolean = false) {
        val keyboardView = keyboardView ?: return
        keyboardRefreshReevaluatesKeyboard = keyboardRefreshReevaluatesKeyboard || reevaluateKeyboard
        if (keyboardRefreshPosted) return
        keyboardRefreshPosted = true
        keyboardView.post {
            keyboardRefreshPosted = false
            if (host == null) return@post
            val reevaluate = keyboardRefreshReevaluatesKeyboard
            keyboardRefreshReevaluatesKeyboard = false
            if (reevaluate) {
                keyboardPage.refreshKeyboardsForFloatingMode()
            } else {
                keyboardPage.refreshKeyboards()
            }
        }
    }

    private fun clampFloatingX(
        translation: Float,
        cardWidth: Int,
        baseX: Int,
    ): Float {
        val host = host ?: return translation
        return FloatingKeyboardGeometry.clampTranslation(
            translation = translation,
            containerStart = floatingSystemInsets.left,
            containerEnd = (host.width - floatingSystemInsets.right).coerceAtLeast(floatingSystemInsets.left),
            viewSize = cardWidth,
            basePosition = baseX,
        )
    }

    private fun floatingPreeditHeight(): Int {
        val preeditView = preedit.ui.root
        return if (preeditView.visibility == View.VISIBLE) preeditView.height.coerceAtLeast(0) else 0
    }

    private fun floatingSafeTop(): Int = floatingSystemInsets.top + floatingPreeditHeight()

    private fun clampFloatingY(
        translation: Float,
        cardHeight: Int,
        baseY: Int,
    ): Float {
        val host = host ?: return translation
        return FloatingKeyboardGeometry.clampTranslation(
            translation = translation,
            containerStart = floatingSafeTop(),
            containerEnd = (host.height - floatingSafeBottom()).coerceAtLeast(floatingSafeTop()),
            viewSize = cardHeight,
            basePosition = baseY,
            allowStartOverflow = true,
        )
    }

    private fun floatingDefaultTranslationX(cardWidth: Int): Float {
        val host = host ?: return 0f
        val keyboardView = keyboardView ?: return 0f
        val safeStart = floatingSystemInsets.left
        val safeEnd = (host.width - floatingSystemInsets.right).coerceAtLeast(safeStart)
        val targetX =
            FloatingKeyboardGeometry.defaultPosition(
                containerStart = safeStart,
                containerEnd = safeEnd,
                viewSize = cardWidth,
                margin = context.dp(FLOATING_CARD_EDGE_MARGIN_DP),
                center = isLandscapeWindow(),
            )
        return (targetX - keyboardView.left).toFloat()
    }

    private fun floatingDefaultTranslationY(cardHeight: Int): Float {
        val host = host ?: return 0f
        val keyboardView = keyboardView ?: return 0f
        val safeStart = floatingSafeTop()
        val safeEnd = (host.height - floatingSafeBottom()).coerceAtLeast(safeStart)
        val targetY =
            FloatingKeyboardGeometry.defaultPosition(
                containerStart = safeStart,
                containerEnd = safeEnd,
                viewSize = cardHeight,
                margin = 0,
                // Both orientations rest the card on the same safe bottom edge.
                center = false,
                // A card that is too tall overflows at the top, so its keys
                // and input bar stay reachable.
                allowStartOverflow = true,
            )
        return (targetY - keyboardView.top).toFloat()
    }

    private data class FloatingCardGeometry(
        val width: Int,
        val scalePercent: Int,
    )

    private fun resolveFloatingGeometry(): FloatingCardGeometry? {
        val host = host ?: return null
        if (!floatingActive || host.width <= 0) return null
        val baseWidth = floatingBaseWidth()
        val maxScale = floatingMaxScalePercent()
        val requestedScale =
            floatingScalePreference().coerceIn(
                FloatingKeyboardGeometry.MIN_WIDTH_PERCENT,
                maxScale,
            )
        val targetWidth =
            FloatingKeyboardGeometry.widthFor(
                containerWidth = baseWidth,
                percent = requestedScale,
                // The keys stay readable even when the card is narrow.
                minWidth = context.dp(FLOATING_CARD_MIN_WIDTH_DP),
                maxWidth = floatingMaxWidth(baseWidth, maxScale),
            )
        val effectiveScale =
            FloatingKeyboardGeometry.percentFor(
                containerWidth = baseWidth,
                width = targetWidth,
                maxPercent = maxScale,
            )
        return FloatingCardGeometry(targetWidth, effectiveScale)
    }

    /**
     * Refits the card after a layout change, rotation, or preedit resize.
     *
     * The preferred scale is the request, so a temporary height cap (for
     * example from a visible preedit) can grow back once space is available.
     */
    private fun reconcileFloatingScale() {
        if (!floatingActive || floatingCollapsed || floatingDragging || floatingResizing || resizeChanged) return
        val keyboardView = keyboardView ?: return
        val geometry = resolveFloatingGeometry() ?: return
        if (keyboardPage.floatingScalePercent == geometry.scalePercent &&
            keyboardView.layoutParams?.width == geometry.width
        ) {
            return
        }
        applyFloatingGeometry()
    }

    fun applyFloatingGeometry(rebuildKeyboard: Boolean = true) {
        val keyboardView = keyboardView ?: return
        val geometry = resolveFloatingGeometry() ?: return
        val targetWidth = geometry.width
        val effectiveScale = geometry.scalePercent
        if (keyboardPage.floatingScalePercent != effectiveScale) {
            keyboardPage.floatingScalePercent = effectiveScale
            if (rebuildKeyboard) scheduleKeyboardRefresh()
        }
        notifyFloatingScaleChanged(effectiveScale)
        keyboardView.updateLayoutParams<ConstraintLayout.LayoutParams> {
            width = targetWidth
            bottomMargin = floatingSafeBottom()
        }
        keyboardView.clipToOutline = true
        keyboardView.outlineProvider = floatingOutlineProvider
        val cardElevation = context.dp(FLOATING_CARD_ELEVATION_DP).toFloat()
        keyboardView.elevation = cardElevation
        preedit.ui.root.translationZ = cardElevation + 0.5f
        heightLimitHint.translationZ = cardElevation + 0.75f
        popup.root.translationZ = cardElevation + 1f
        positionFloatingCard()
    }

    fun resetFloatingGeometry() {
        val keyboardView = keyboardView ?: return
        floatingDragging = false
        floatingResizing = false
        keyboardView.updateLayoutParams<ConstraintLayout.LayoutParams> {
            width = ConstraintLayout.LayoutParams.MATCH_PARENT
            bottomMargin = 0
        }
        keyboardView.translationX = 0f
        keyboardView.translationY = 0f
        keyboardView.elevation = 0f
        preedit.ui.root.translationZ = 0f
        heightLimitHint.translationZ = 0f
        popup.root.translationZ = 0f
        keyboardView.clipToOutline = false
        keyboardView.outlineProvider = null
        hideHeightLimitHint()
        updateOverlayPositions()
    }

    fun applyFloatingCollapsedState() {
        val collapsed = floatingActive && floatingCollapsed
        pageHost.setContentVisible(!collapsed)
        cardControls.visibility =
            if (floatingActive && !pageHost.isBarVisible) View.VISIBLE else View.GONE
        collapseButton.setImageResource(
            if (collapsed) R.drawable.ic_sym_expand_more_24 else R.drawable.ic_sym_expand_less_24,
        )
        collapseButton.contentDescription =
            context.getString(
                if (collapsed) R.string.floating_keyboard_expand else R.string.floating_keyboard_collapse,
            )
        if (!floatingActive || collapsed) hideHeightLimitHint()
    }

    val isCollapsed: Boolean get() = floatingCollapsed

    fun setCollapsed(collapsed: Boolean) {
        if (collapsed && !floatingActive) return
        if (floatingCollapsed == collapsed) return
        floatingCollapsed = collapsed
        prefs.floatingKeyboard.collapsed.setValue(collapsed)
        applyFloatingCollapsedState()
        positionFloatingCard()
        updateOverlayPositions()
        onCollapsedChanged?.invoke(collapsed)
        service.requestInputViewInsetsUpdate()
    }

    fun updateOverlayPositions() {
        val keyboardView = keyboardView
        val preeditView = preedit.ui.root
        if (keyboardView == null) {
            preeditView.translationX = 0f
            preeditView.translationY = 0f
            heightLimitHint.translationX = 0f
            heightLimitHint.translationY = 0f
            return
        }
        if (floatingActive && keyboardView.width > 0 && keyboardView.height > 0) {
            val clampedY = clampFloatingY(keyboardView.translationY, keyboardView.height, keyboardView.top)
            if (keyboardView.translationY != clampedY) {
                keyboardView.translationY = clampedY
            }
        }
        preeditView.translationX = if (floatingActive) keyboardView.translationX else 0f
        preeditView.translationY =
            if (floatingActive) {
                maxOf(
                    keyboardView.translationY,
                    (floatingSystemInsets.top - preeditView.top).toFloat(),
                )
            } else {
                0f
            }
        preedit.updateTouchWindowPosition()
        if (floatingActive && heightLimitHint.visibility == View.VISIBLE && heightLimitHint.width > 0) {
            val cardLeft = keyboardView.left + keyboardView.translationX
            val cardTop = keyboardView.top + keyboardView.translationY
            val targetX = cardLeft + (keyboardView.width - heightLimitHint.width) / 2
            val targetY = maxOf(
                cardTop + scaledDp(FLOATING_HINT_MARGIN_DP),
                floatingSystemInsets.top.toFloat(),
            )
            heightLimitHint.translationX = targetX - heightLimitHint.left
            heightLimitHint.translationY = targetY - heightLimitHint.top
        } else {
            heightLimitHint.translationX = 0f
            heightLimitHint.translationY = 0f
        }
    }

    /**
     * The position of the card, remembered per orientation as a fraction of
     * the available interval.
     *
     * The window shape is used instead of the configuration, because in split
     * screen the input method window follows the app window and not the device.
     */
    private fun savedFloatingPosition(): Pair<Float, Float> {
        val raw =
            if (isLandscapeWindow()) {
                prefs.floatingKeyboard.xLandscape.getValue() to
                    prefs.floatingKeyboard.yLandscape.getValue()
            } else {
                prefs.floatingKeyboard.xPortrait.getValue() to
                    prefs.floatingKeyboard.yPortrait.getValue()
            }
        // Anything outside the normalized range is a value from an older build
        // that stored absolute pixels; treat it as unset.
        return normalizedFraction(raw.first) to normalizedFraction(raw.second)
    }

    private fun normalizedFraction(value: Float): Float = value.takeIf { it in 0f..1f } ?: FloatingKeyboardPrefs.UNSET_FRACTION

    private fun positionFloatingCard() {
        val host = host ?: return
        val keyboardView = keyboardView ?: return
        if (!floatingActive) return
        val cardWidth = keyboardView.width
        val cardHeight = keyboardView.height
        if (cardWidth <= 0 || cardHeight <= 0) return
        val baseX = keyboardView.left
        val baseY = keyboardView.top
        if (floatingDragging) {
            // The layout may change while the card is being dragged (for example when
            // the keyboard height is updated). Keep the finger-anchored position and
            // only clamp it, instead of restoring the previously saved position.
            keyboardView.translationX = clampFloatingX(keyboardView.translationX, cardWidth, baseX)
            keyboardView.translationY = clampFloatingY(keyboardView.translationY, cardHeight, baseY)
            updateOverlayPositions()
            return
        }
        val (savedX, savedY) = savedFloatingPosition()
        keyboardView.translationX =
            if (savedX == FloatingKeyboardPrefs.UNSET_FRACTION) {
                floatingDefaultTranslationX(cardWidth)
            } else {
                val safeStart = floatingSystemInsets.left
                val safeEnd = (host.width - floatingSystemInsets.right).coerceAtLeast(safeStart)
                val targetX =
                    FloatingKeyboardGeometry.positionFromFraction(
                        fraction = savedX,
                        containerStart = safeStart,
                        containerEnd = safeEnd,
                        viewSize = cardWidth,
                    )
                clampFloatingX(
                    translation = targetX - baseX,
                    cardWidth = cardWidth,
                    baseX = baseX,
                )
            }
        keyboardView.translationY =
            if (savedY == FloatingKeyboardPrefs.UNSET_FRACTION) {
                floatingDefaultTranslationY(cardHeight)
            } else {
                val safeStart = floatingSafeTop()
                val safeEnd = (host.height - floatingSafeBottom()).coerceAtLeast(safeStart)
                val targetY =
                    FloatingKeyboardGeometry.positionFromFraction(
                        fraction = savedY,
                        containerStart = safeStart,
                        containerEnd = safeEnd,
                        viewSize = cardHeight,
                    )
                clampFloatingY(
                    translation = targetY - baseY,
                    cardHeight = cardHeight,
                    baseY = baseY,
                )
            }
        updateOverlayPositions()
    }

    fun beginFloatingDrag(rawX: Float, rawY: Float): Boolean {
        val host = host ?: return false
        val keyboardView = keyboardView ?: return false
        if (!floatingActive) return false
        floatingDragging = true
        dragStartRawX = rawX
        dragStartRawY = rawY
        dragStartTranslationX = keyboardView.translationX
        dragStartTranslationY = keyboardView.translationY
        host.parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    fun updateFloatingDrag(rawX: Float, rawY: Float) {
        val keyboardView = keyboardView ?: return
        if (!floatingDragging) return
        keyboardView.translationX =
            clampFloatingX(
                translation = dragStartTranslationX + (rawX - dragStartRawX),
                cardWidth = keyboardView.width,
                baseX = keyboardView.left,
            )
        keyboardView.translationY =
            clampFloatingY(
                translation = dragStartTranslationY + (rawY - dragStartRawY),
                cardHeight = keyboardView.height,
                baseY = keyboardView.top,
            )
        updateOverlayPositions()
    }

    fun endFloatingDrag() {
        val host = host ?: return
        if (!floatingDragging) return
        floatingDragging = false
        host.parent?.requestDisallowInterceptTouchEvent(false)
        snapFloatingCard()
        saveFloatingPosition()
        service.requestInputViewInsetsUpdate()
    }

    fun cancelFloatingDrag() {
        val host = host ?: return
        if (!floatingDragging) return
        floatingDragging = false
        host.parent?.requestDisallowInterceptTouchEvent(false)
        positionFloatingCard()
        service.requestInputViewInsetsUpdate()
    }

    fun beginFloatingResize(rawX: Float): Boolean {
        val host = host ?: return false
        val keyboardView = keyboardView ?: return false
        if (!floatingActive || floatingCollapsed || floatingResizing) return false
        floatingResizing = true
        resizeStartRawX = rawX
        resizeStartWidth = keyboardView.width
        resizeLastWidth = 0
        resizeChanged = false
        hideHeightLimitHint()
        keyboardPage.setLayoutRefreshSuspended(true)
        host.parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    fun updateFloatingResize(rawX: Float) {
        val keyboardView = keyboardView ?: return
        if (!floatingActive || floatingCollapsed || !floatingResizing) return
        val baseWidth = floatingBaseWidth()
        val widthLimit = floatingWidthMaxScalePercent()
        val maxScale = floatingMaxScalePercent()
        val maxWidth = floatingMaxWidth(baseWidth, maxScale)
        val minWidth = context.dp(FLOATING_CARD_MIN_WIDTH_DP).coerceAtMost(maxWidth)
        val requestedWidth =
            (resizeStartWidth + (rawX - resizeStartRawX))
                .roundToInt()
        val width = requestedWidth.coerceIn(minWidth, maxWidth)
        resizeLastWidth = width
        if (width != keyboardView.layoutParams.width) {
            resizeChanged = true
            val newScale =
                FloatingKeyboardGeometry.percentFor(
                    containerWidth = baseWidth,
                    width = width,
                    maxPercent = maxScale,
                )
            if (keyboardPage.floatingScalePercent != newScale) {
                keyboardPage.floatingScalePercent = newScale
                notifyFloatingScaleChanged(newScale)
            }
            keyboardView.updateLayoutParams { this.width = width }
        }
        if (maxScale < widthLimit && requestedWidth >= maxWidth && rawX > resizeStartRawX) {
            showHeightLimitHint()
        } else {
            hideHeightLimitHint()
        }
    }

    fun endFloatingResize() {
        floatingResizing = false
        val host = host ?: return
        val keyboardView = keyboardView ?: return
        host.parent?.requestDisallowInterceptTouchEvent(false)
        hideHeightLimitHint()
        setFloatingScalePreference(
            FloatingKeyboardGeometry.percentFor(
                containerWidth = floatingBaseWidth(),
                width = resizeLastWidth.takeIf { it > 0 } ?: keyboardView.width,
                maxPercent = floatingMaxScalePercent(),
            ),
        )
        applyFloatingGeometry(rebuildKeyboard = false)
        finishFloatingResize()
        keyboardView.post {
            if (this@FloatingKeyboardDelegate.host == null) return@post
            saveFloatingPosition()
            service.requestInputViewInsetsUpdate()
        }
    }

    fun cancelFloatingResize() {
        val host = host ?: return
        floatingResizing = false
        host.parent?.requestDisallowInterceptTouchEvent(false)
        hideHeightLimitHint()
        resizeLastWidth = 0
        applyFloatingGeometry(rebuildKeyboard = false)
        finishFloatingResize()
        service.requestInputViewInsetsUpdate()
    }

    private fun finishFloatingResize() {
        val keyboardView = keyboardView ?: return
        if (!resizeChanged) {
            keyboardPage.setLayoutRefreshSuspended(false)
            return
        }
        resizeChanged = false
        keyboardView.doOnLayout {
            if (host == null) return@doOnLayout
            keyboardPage.setLayoutRefreshSuspended(false)
            keyboardView.post { if (host != null) keyboardPage.refreshKeyboards() }
        }
    }

    private fun snapFloatingCard() {
        val host = host ?: return
        val keyboardView = keyboardView ?: return
        val cardWidth = keyboardView.width
        val cardHeight = keyboardView.height
        if (cardWidth <= 0 || cardHeight <= 0) return
        val threshold = context.dp(FLOATING_SNAP_THRESHOLD_DP)
        keyboardView.translationX =
            FloatingKeyboardGeometry.snapTranslation(
                translation = keyboardView.translationX,
                containerStart = floatingSystemInsets.left,
                containerEnd = (host.width - floatingSystemInsets.right).coerceAtLeast(floatingSystemInsets.left),
                viewSize = cardWidth,
                basePosition = keyboardView.left,
                threshold = threshold,
                includeCentre = true,
            )
        val safeTop = floatingSafeTop()
        keyboardView.translationY =
            FloatingKeyboardGeometry.snapTranslation(
                translation = keyboardView.translationY,
                containerStart = safeTop,
                containerEnd = (host.height - floatingSafeBottom()).coerceAtLeast(safeTop),
                viewSize = cardHeight,
                basePosition = keyboardView.top,
                threshold = threshold,
                allowStartOverflow = true,
            )
        updateOverlayPositions()
    }

    private fun saveFloatingPosition() {
        val host = host ?: return
        val keyboardView = keyboardView ?: return
        val cardWidth = keyboardView.width
        val cardHeight = keyboardView.height
        if (cardWidth <= 0 || cardHeight <= 0) return
        val x = (keyboardView.left + keyboardView.translationX).roundToInt()
        val y = (keyboardView.top + keyboardView.translationY).roundToInt()
        val safeStartX = floatingSystemInsets.left
        val safeEndX = (host.width - floatingSystemInsets.right).coerceAtLeast(safeStartX)
        val safeStartY = floatingSafeTop()
        val safeEndY = (host.height - floatingSafeBottom()).coerceAtLeast(safeStartY)
        val xFraction =
            FloatingKeyboardGeometry.positionFraction(
                position = x,
                containerStart = safeStartX,
                containerEnd = safeEndX,
                viewSize = cardWidth,
            )
        val yFraction =
            FloatingKeyboardGeometry.positionFraction(
                position = y,
                containerStart = safeStartY,
                containerEnd = safeEndY,
                viewSize = cardHeight,
            )
        if (isLandscapeWindow()) {
            prefs.floatingKeyboard.xLandscape.setValue(xFraction)
            prefs.floatingKeyboard.yLandscape.setValue(yFraction)
        } else {
            prefs.floatingKeyboard.xPortrait.setValue(xFraction)
            prefs.floatingKeyboard.yPortrait.setValue(yFraction)
        }
    }

    private fun shouldUseFloatingMode(): Boolean = if (isLandscapeWindow()) {
        !landscapeDockOverride
    } else {
        prefs.floatingKeyboard.portraitFloat.getValue()
    }

    private fun applyEffectiveFloatingMode(reevaluateKeyboard: Boolean = false) {
        val shouldFloat = shouldUseFloatingMode()
        if (shouldFloat == floatingActive) {
            // The mode did not change, but a docked keyboard can still need
            // another landscape variant after an orientation change.
            if (reevaluateKeyboard) scheduleKeyboardRefresh(reevaluateKeyboard = true)
            return
        }
        floatingActive = shouldFloat
        keyboardPage.isFloating = shouldFloat
        if (shouldFloat) {
            // Keep the in-memory state consistent with the persisted one when
            // entering floating mode.
            val persistedCollapsed = prefs.floatingKeyboard.collapsed.getValue()
            if (floatingCollapsed != persistedCollapsed) {
                floatingCollapsed = persistedCollapsed
                onCollapsedChanged?.invoke(persistedCollapsed)
            }
        } else {
            // The docked keyboard always shows its keys and does not keep a
            // stale collapsed state for the next floating session.
            setCollapsed(false)
            clearPersistedCollapsed()
        }
        onKeyboardSizeChanged?.invoke()
        // The layout depends on the floating flag (a card is never split), and
        // the card width differs from the docked width. Rebuild the keyboards
        // after the new size has been laid out instead of using the old width.
        // The landscape variant also depends on the new floating mode.
        scheduleKeyboardRefresh(reevaluateKeyboard = true)
        service.requestInputViewInsetsUpdate()
    }

    fun updateFloatingMode() {
        if (host == null || keyboardView == null) return
        if (prefs.floatingKeyboard.portraitFloat.getValue()) {
            landscapeDockOverride = false
        }
        applyEffectiveFloatingMode(reevaluateKeyboard = true)
    }

    fun setFloatingMode(floating: Boolean) {
        if (host == null || keyboardView == null) return
        if (isLandscapeWindow()) {
            landscapeDockOverride = !floating
            applyEffectiveFloatingMode(reevaluateKeyboard = true)
        } else {
            prefs.floatingKeyboard.portraitFloat.setValue(floating)
            applyEffectiveFloatingMode(reevaluateKeyboard = true)
        }
    }

    fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        if (host == null || keyboardView == null) return
        if (w == oldw && h == oldh) return
        if (w <= 0 || h <= 0) return
        val landscape = w > h
        val previousLandscape = lastWindowLandscape
        lastWindowLandscape = landscape
        if (previousLandscape == null || previousLandscape != landscape) {
            if (previousLandscape != null) {
                // Entering an orientation starts in that orientation's default
                // mode, so a manual dock in landscape does not leak into the
                // next landscape visit.
                landscapeDockOverride = false
            }
            // On the first layout, replace the configuration guess with the
            // measured window shape. Later orientation changes also need to
            // re-resolve the keyboard layout while the card stays docked.
            applyEffectiveFloatingMode(reevaluateKeyboard = previousLandscape != null)
        }
        // The window shape is known here, so the card is placed again for the
        // new size and the position of the new orientation is restored.
        if (floatingActive) {
            applyFloatingGeometry()
        }
    }

    fun onApplyWindowInsets(
        insets: WindowInsets,
        dockedBottomInset: Int,
    ) {
        this.dockedBottomInset = dockedBottomInset
        val compat = WindowInsetsCompat.toWindowInsetsCompat(insets)
        val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        floatingSystemInsets = FloatingKeyboardGeometry.mergeSystemInsets(
            current = compat.getInsets(types),
            stable = compat.getInsetsIgnoringVisibility(types),
        )
        if (floatingActive) {
            applyFloatingGeometry()
        }
    }

    /** Releases gesture state when the input view is going away. */
    fun onDetachedFromWindow() {
        floatingDragging = false
        floatingResizing = false
        resizeChanged = false
        resizeLastWidth = 0
        hideHeightLimitHint()
        keyboardPage.setLayoutRefreshSuspended(false)
        host?.parent?.requestDisallowInterceptTouchEvent(false)
        host = null
        keyboardView = null
        onKeyboardSizeChanged = null
        onCollapsedChanged = null
    }

    fun onPageChanged(page: InputPage?) {
        if (host == null || keyboardView == null) return
        if (page == null || page is KeyboardPage) return
        setCollapsed(false)
    }

    companion object {
        private const val FLOATING_CARD_CORNER_RADIUS_DP = 12

        private const val FLOATING_CARD_CONTROLS_HEIGHT_DP = 32
        private const val FLOATING_CARD_CONTROL_BUTTON_SIZE_DP = 32
        private const val FLOATING_CARD_CONTROL_BUTTON_PADDING_DP = 4

        private const val FLOATING_CARD_CONTENT_PADDING_DP = 12
        private const val FLOATING_CARD_ELEVATION_DP = 8

        /** The horizontal gap between the card and the safe screen edge when it first opens. */
        private const val FLOATING_CARD_EDGE_MARGIN_DP = 12

        /** The narrowest the card may get, so the keys stay readable. */
        private const val FLOATING_CARD_MIN_WIDTH_DP = 260

        /** How close the card must be to an edge to snap to it. */
        private const val FLOATING_SNAP_THRESHOLD_DP = 24

        private const val FLOATING_HINT_MARGIN_DP = 4
        private const val FLOATING_HINT_PADDING_HORIZONTAL_DP = 8
        private const val FLOATING_HINT_PADDING_VERTICAL_DP = 4
        private const val FLOATING_HINT_CORNER_RADIUS_DP = 8
        private const val FLOATING_HINT_TEXT_SIZE_SP = 12f
    }
}
