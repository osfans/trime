/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.composition

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewOutlineProvider
import com.osfans.trime.core.CompositionProto
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.core.TouchEventReceiverWindow
import com.osfans.trime.ime.core.TrimeInputMethodService
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.horizontalPadding

class PreeditDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {

    private val context: ContextThemeWrapper by instance()
    private val scope: ThemeScope by instance()
    private val rime: RimeConnection by instance()
    private val service: TrimeInputMethodService by instance()

    private val theme: Theme
        get() = scope.theme

    /** Applies the text-background styling; re-applied on scheme refreshes. */
    private fun setupPreeditBackground(view: View) {
        val startRadius = view.dp(theme.preedit.topStartRadius)
        val endRadius = view.dp(theme.preedit.topEndRadius)
        val radii = if (view.layoutDirection == View.LAYOUT_DIRECTION_LTR) {
            floatArrayOf(startRadius, startRadius, endRadius, endRadius, 0f, 0f, 0f, 0f)
        } else {
            floatArrayOf(endRadius, endRadius, startRadius, startRadius, 0f, 0f, 0f, 0f)
        }
        view.background = GradientDrawable().apply {
            setColor(scope.colors.textBackColor)
            shape = GradientDrawable.RECTANGLE
            cornerRadii = radii
        }
        view.clipToOutline = true
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
    }

    val ui =
        PreeditUi(
            context,
            scope,
            setupPreeditView = {
                setupPreeditBackground(this)
                horizontalPadding = dp(theme.preedit.horizontalPadding)
            },
            onMoveCursor = { pos -> rime.launchOnReady { it.moveCursorPos(pos) } },
        ).apply {
            root.alpha = theme.preedit.alpha
            root.visibility = View.INVISIBLE
        }

    /** Restyles the text and its background after a scheme switch. */
    fun refreshColors() {
        ui.refreshColors()
        setupPreeditBackground(ui.preedit)
    }

    private val touchEventReceiverWindow = TouchEventReceiverWindow(ui.root)
    private val touchWindowLocation = intArrayOf(0, 0)
    private val touchWindowBounds = Rect()
    private val lastTouchWindowBounds = Rect()
    private var touchWindowShown = false
    private var insetsUpdatePosted = false

    private var lastPreeditVisibility = ui.root.visibility

    var onOverlayBoundsChanged: (() -> Unit)? = null

    private fun scheduleInsetsUpdate() {
        if (!service.isFloatingKeyboardActive || insetsUpdatePosted) return
        if (!ui.root.isAttachedToWindow) return
        insetsUpdatePosted = true
        ui.root.post {
            insetsUpdatePosted = false
            if (service.isFloatingKeyboardActive) service.requestInputViewInsetsUpdate()
        }
    }

    private fun syncTouchWindow(requestInsets: Boolean = true) {
        val root = ui.root
        val visible =
            root.isAttachedToWindow &&
                root.visibility == View.VISIBLE &&
                root.width > 0 &&
                root.height > 0
        var changed = visible != touchWindowShown
        if (visible) {
            root.getLocationInWindow(touchWindowLocation)
            touchWindowBounds.set(
                touchWindowLocation[0],
                touchWindowLocation[1],
                touchWindowLocation[0] + root.width,
                touchWindowLocation[1] + root.height,
            )
            val boundsChanged = touchWindowBounds != lastTouchWindowBounds
            if (boundsChanged || !touchWindowShown || !touchEventReceiverWindow.isShowing) {
                changed = changed || boundsChanged
                lastTouchWindowBounds.set(touchWindowBounds)
                touchEventReceiverWindow.showAt(
                    touchWindowBounds.left,
                    touchWindowBounds.top,
                    touchWindowBounds.width(),
                    touchWindowBounds.height(),
                )
            }
        } else {
            if (touchWindowShown || !lastTouchWindowBounds.isEmpty) {
                changed = true
                touchEventReceiverWindow.dismiss()
                lastTouchWindowBounds.setEmpty()
            }
        }
        touchWindowShown = visible
        if (changed && requestInsets) scheduleInsetsUpdate()
    }

    init {
        ui.root.addOnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val geometryChanged = left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom
            val visibilityChanged = view.visibility != lastPreeditVisibility
            lastPreeditVisibility = view.visibility
            if (geometryChanged || visibilityChanged) {
                syncTouchWindow()
                onOverlayBoundsChanged?.invoke()
            }
        }
    }

    fun updateTouchWindowPosition() = syncTouchWindow(requestInsets = false)

    fun dismissTouchWindow() {
        touchWindowShown = false
        lastTouchWindowBounds.setEmpty()
        touchEventReceiverWindow.dismiss()
    }

    override fun onCompositionUpdate(data: CompositionProto) {
        ui.update(data)
        ui.root.visibility = if (ui.visible) View.VISIBLE else View.INVISIBLE
        syncTouchWindow()
    }
}
