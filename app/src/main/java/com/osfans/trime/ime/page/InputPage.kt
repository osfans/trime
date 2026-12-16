/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import androidx.transition.Fade
import androidx.transition.Slide
import androidx.transition.Transition
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance

/**
 * One screen of the input board: the keyboard, the expanded candidates, the
 * clipboard, the symbol keyboard, ...
 *
 * A page is content plus a description of the bar it needs. It never attaches
 * itself and never creates other pages; [InputHost] owns the single slot and
 * [InputNavigator] decides which route is shown.
 */
abstract class InputPage(override val di: DI) : DIAware {
    protected val context: ContextThemeWrapper by instance()

    /** Identifies this page in the back stack. */
    abstract val route: InputRoute

    /**
     * Builds the page content. The host calls it once and caches the result for
     * as long as the page is alive.
     */
    abstract fun contentView(): View

    /** How long the host keeps the page and its view alive. */
    open val retention: PageRetention get() = PageRetention.Recreate

    /**
     * Whether a hidden page keeps receiving input events. The keyboard needs
     * them: schema and option changes still arrive while another page is shown.
     */
    open val observesWhileHidden: Boolean get() = false

    /**
     * Whether the shared bar is shown above this page. A page that hides it
     * takes over the whole board area, which is how the expanded candidates
     * cover the candidate row.
     */
    open val showsBar: Boolean get() = true

    /** Contents of the bar for pages that want a title, a back button or extra views. */
    open fun barSpec(): InputBarSpec? = null

    /** The view is on screen. Called again when the page is shown after a detour. */
    open fun onShown() {}

    /** The view left the screen but the page stays alive in the back stack. */
    open fun onHidden() {}

    /** The page will not be shown again; release everything it holds. */
    open fun onDispose() {}

    /** Restyles colors after a scheme switch; subclasses re-read the current scope here. */
    open fun refreshColors() {}

    open fun enterAnimation(from: InputPage?): Transition? = Slide().apply {
        slideEdge = Gravity.TOP
    }

    open fun exitAnimation(to: InputPage?): Transition? = Fade()

    override fun toString(): String = javaClass.name
}

enum class PageRetention {
    /** The instance and its view live as long as the input view does. */
    Retained,

    /** The page is released when it leaves the back stack. */
    Recreate,
}

/**
 * What the bar shows for a page.
 *
 * [showTitle] controls the title and back button together; [external] is a view
 * owned by the page that is placed in the bar.
 */
data class InputBarSpec(
    val title: String = "",
    val showTitle: Boolean = true,
    val external: View? = null,
)
