/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.updateLayoutParams
import androidx.transition.Transition
import androidx.transition.TransitionManager
import androidx.transition.TransitionSet
import com.osfans.trime.R
import com.osfans.trime.ime.broadcast.InputBroadcaster
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import timber.log.Timber

/**
 * The single slot the board shows pages in.
 *
 * It owns the bar/content layout, the view cache, the transition and the
 * rollback when a page fails to show. It never decides where to go and does not
 * know any concrete page.
 */
class InputHost(override val di: DI) : DIAware {
    private val context: ContextThemeWrapper by instance()
    private val broadcaster: InputBroadcaster by instance()

    private val barSlot = context.frameLayout()
    private val contentSlot = context.frameLayout()
    private val barLocation = IntArray(2)

    val isBarVisible: Boolean
        get() = barSlot.visibility == View.VISIBLE

    /** Notified when the shared bar hides or reappears, so floating chrome can move. */
    var onBarVisibilityChanged: (() -> Unit)? = null

    fun getBarBoundsOnScreen(out: Rect): Boolean {
        if (barSlot.visibility != View.VISIBLE) return false
        val bar = barSlot.getChildAt(0) ?: return false
        if (bar.width <= 0 || bar.height <= 0) return false
        bar.getLocationOnScreen(barLocation)
        out.set(
            barLocation[0],
            barLocation[1],
            barLocation[0] + bar.width,
            barLocation[1] + bar.height,
        )
        return true
    }

    val view: LinearLayout by lazy {
        LinearLayout(context).apply {
            id = R.id.input_host
            orientation = LinearLayout.VERTICAL
            add(
                barSlot,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            add(
                contentSlot,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
    }

    private val views = mutableMapOf<InputPage, View>()

    private var currentPage: InputPage? = null
    private var currentView: View? = null

    private var totalHeightPx = 0
    private var contentHidden = false

    /**
     * Whether the shared bar may be shown at all (the "hide input bar"
     * preference). The host decides the bar's visibility together with the
     * page's [InputPage.showsBar], before the page is laid out, so expanding a
     * page never animates an empty bar strip away.
     */
    var barEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            currentPage?.let { setBarVisible(barVisibleFor(it)) }
        }

    /** Called after the current page changed; set by the input view. */
    var onPageChanged: ((InputPage?) -> Unit)? = null

    /** Places the shared bar in its slot. */
    fun setBar(
        view: View,
        heightPx: Int,
    ) {
        barSlot.removeAllViews()
        barSlot.add(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx),
        )
    }

    /** The bar is scaled with the floating card; its slot must follow. */
    fun setBarHeight(px: Int) {
        val child = barSlot.getChildAt(0) ?: return
        child.updateLayoutParams<FrameLayout.LayoutParams> { height = px }
    }

    /** The height the page area occupies, including the bar only when it is visible. */
    fun setTotalHeight(px: Int) {
        totalHeightPx = px
        applyHeight()
    }

    /**
     * Shows or collapses the shared bar. A page without a bar must not leave an
     * empty strip above it: the content then takes the whole page area.
     */
    private fun setBarVisible(visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (barSlot.visibility == target) return
        barSlot.visibility = target
        onBarVisibilityChanged?.invoke()
    }

    private fun barVisibleFor(page: InputPage): Boolean = barEnabled && page.showsBar

    /** Insets the page content; the bar keeps the full width. */
    fun setContentPadding(
        start: Int,
        end: Int,
    ) {
        contentSlot.setPadding(start, 0, end, 0)
    }

    /** Hides the page content but keeps the bar, as the collapsed floating card does. */
    fun setContentVisible(visible: Boolean) {
        if (contentHidden == !visible) return
        contentHidden = !visible
        contentSlot.visibility = if (visible) View.VISIBLE else View.GONE
        applyHeight()
    }

    private fun applyHeight() {
        view.updateLayoutParams<ViewGroup.LayoutParams> {
            height = if (contentHidden) ViewGroup.LayoutParams.WRAP_CONTENT else totalHeightPx
        }
    }

    /**
     * Shows [page]. The switch is a transaction: the new view is built and shown
     * before the old one is touched, so a page that fails leaves the previous
     * one on screen. Returns whether [page] is on screen afterwards.
     */
    fun show(page: InputPage): Boolean {
        if (page === currentPage) return true
        val newView = viewFor(page) ?: return false

        val oldPage = currentPage
        val oldView = currentView

        // The bar is part of the page's layout. Applying its visibility before
        // the new view is measured keeps the swap from animating an empty strip.
        val previousBar = barSlot.visibility == View.VISIBLE
        val barVisible = barVisibleFor(page)
        setBarVisible(barVisible)
        val hidesBar = previousBar && !barVisible

        if (oldView != null && !hidesBar) {
            prepareAnimation(
                oldPage?.exitAnimation(page),
                page.enterAnimation(oldPage),
                oldView,
                newView,
            )
        }

        contentSlot.add(
            newView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        try {
            page.onShown()
        } catch (e: Exception) {
            Timber.e(e, "Failed to show $page, staying on $oldPage")
            contentSlot.removeView(newView)
            releaseView(page)
            broadcaster.removeReceiver(page)
            // Put the bar back the way the page that stayed needs it.
            setBarVisible(previousBar)
            return false
        }

        if (oldPage != null) {
            try {
                oldPage.onHidden()
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide $oldPage")
            }
            contentSlot.removeView(oldView)
            if (!oldPage.observesWhileHidden) {
                broadcaster.removeReceiver(oldPage)
            }
        }

        currentPage = page
        currentView = newView
        if (!page.observesWhileHidden) {
            broadcaster.addReceiver(page)
        }
        onPageChanged?.invoke(page)
        Timber.d("Show $page")
        return true
    }

    /** Drops the cached view of [page]; its instance may still be reused. */
    private fun releaseView(page: InputPage) {
        val view = views.remove(page) ?: return
        if (view === currentView) {
            contentSlot.removeView(view)
            currentView = null
            currentPage = null
        }
    }

    /** Releases the page and everything it holds. */
    fun dispose(page: InputPage) {
        if (page === currentPage) {
            // Disposing the page on screen skips the normal swap, so run the
            // hide hook here as well; pages cancel their work in it.
            try {
                page.onHidden()
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide $page")
            }
            contentSlot.removeAllViews()
            currentPage = null
            currentView = null
            setBarVisible(false)
            onPageChanged?.invoke(null)
        }
        broadcaster.removeReceiver(page)
        views.remove(page)?.let { contentSlot.removeView(it) }
        try {
            page.onDispose()
        } catch (e: Exception) {
            Timber.e(e, "Failed to dispose $page")
        }
    }

    /**
     * Restyles every page that already has a view. A page without one is built
     * with the new scheme when it is first shown, so it is not touched here.
     */
    fun refreshColors() {
        views.keys.forEach { it.refreshColors() }
    }

    private fun viewFor(page: InputPage): View? {
        views[page]?.let { return it }
        val view =
            try {
                page.contentView()
            } catch (e: Exception) {
                Timber.e(e, "Failed to create the view of $page")
                return null
            }
        views[page] = view
        if (page.observesWhileHidden) {
            broadcaster.addReceiver(page)
        }
        return view
    }

    private fun prepareAnimation(
        exitAnimation: Transition?,
        enterAnimation: Transition?,
        remove: View,
        add: View,
    ) {
        enterAnimation?.addTarget(add)
        exitAnimation?.addTarget(remove)
        TransitionManager.beginDelayedTransition(
            view,
            TransitionSet().apply {
                enterAnimation?.let { addTransition(it) }
                exitAnimation?.let { addTransition(it) }
                duration = 100
            },
        )
    }
}
