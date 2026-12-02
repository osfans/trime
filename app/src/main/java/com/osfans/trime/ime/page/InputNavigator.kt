/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance

/**
 * Decides which page is shown.
 *
 * Routes are the source of truth: opening the route that is already current is
 * a no-op, and going back returns to the route below instead of always to the
 * keyboard. Page instances are created and released here, so callers never need
 * to hold one.
 *
 * All entry points run on the main thread, from key actions, the input bar or
 * the service lifecycle.
 */
class InputNavigator(override val di: DI) : DIAware {
    private val host: InputHost by instance()
    private val factory: InputPageFactory by instance()

    private val pages = mutableMapOf<InputRoute, InputPage>()
    private val backStack = InputBackStack()

    val currentRoute: InputRoute
        get() = backStack.current

    fun start() {
        showRoute(currentRoute)
    }

    /** Adds [route] on top of the current one. */
    fun open(route: InputRoute) {
        if (route == currentRoute) return
        if (showRoute(route) == null) return
        backStack.push(route).forEach(::disposeRoute)
    }

    /** Swaps the current route without keeping it in the back stack. */
    fun replace(route: InputRoute) {
        if (route == currentRoute) return
        if (showRoute(route) == null) return
        backStack.replace(route)?.let(::disposeRoute)
    }

    /**
     * Returns to the route below. Returns false when already at the root, so the
     * caller can let the system hide the input method.
     */
    fun back(): Boolean {
        val removed = backStack.pop() ?: return false
        // Show first: the page being left is still on screen, so the host can
        // animate it out and the bar never briefly unbinds.
        if (showRoute(currentRoute) == null) {
            // The page below could not be built; stay where the user was.
            backStack.push(removed)
            return false
        }
        disposeRoute(removed)
        return true
    }

    /** Clears the stack and shows [route] as the new root. */
    fun resetTo(route: InputRoute = InputRoute.Keyboard) {
        if (showRoute(route) == null) return
        backStack.reset(route).forEach(::disposeRoute)
    }

    fun isCurrent(route: InputRoute): Boolean = currentRoute == route

    /** Releases every page, e.g. when the input view is detached for good. */
    fun disposeAll() {
        pages.values.toList().forEach(host::dispose)
        pages.clear()
    }

    /**
     * Shows the page of [route], creating it if needed. Returns null when it
     * could not be shown, so callers only change the back stack afterwards and
     * a route that failed to show can be retried.
     */
    private fun showRoute(route: InputRoute): InputPage? {
        val page = pages.getOrPut(route) { factory.create(route) }
        if (host.show(page)) return page
        // The page never reached the stack, so drop it instead of leaking it.
        if (!backStack.contains(route)) {
            pages.remove(route)
            host.dispose(page)
        }
        return null
    }

    private fun disposeRoute(route: InputRoute) {
        // The same route may appear twice in the stack; keep the page while an
        // entry below still refers to it.
        if (backStack.contains(route)) return
        val page = pages[route] ?: return
        if (page.retention == PageRetention.Retained) return
        pages.remove(route)
        host.dispose(page)
    }
}
