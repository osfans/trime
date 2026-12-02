/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

/**
 * The routes the board has visited, oldest first, always rooted at the
 * keyboard. Pure Kotlin so the navigation rules can be tested without Android.
 */
class InputBackStack(root: InputRoute = InputRoute.Keyboard) {
    private val entries = ArrayDeque<InputRoute>()

    init {
        entries.addLast(root)
    }

    val current: InputRoute
        get() = entries.last()

    val depth: Int
        get() = entries.size

    /**
     * Adds [route] on top. Returns the routes pushed out of the window when the
     * stack was already at [maxDepth]; the caller disposes their pages.
     */
    fun push(
        route: InputRoute,
        maxDepth: Int = DEFAULT_MAX_DEPTH,
    ): List<InputRoute> {
        entries.addLast(route)
        val dropped = mutableListOf<InputRoute>()
        // Keep the root: going back must always end on the keyboard.
        while (entries.size > maxDepth && entries.size > 1) {
            dropped.add(entries.removeAt(1))
        }
        return dropped
    }

    /** Swaps the top route for [route], returning the route it replaced. */
    fun replace(route: InputRoute): InputRoute? {
        val old = entries.removeLastOrNull() ?: return null
        entries.addLast(route)
        return old
    }

    /** Removes the top route; the root stays. */
    fun pop(): InputRoute? = if (entries.size > 1) entries.removeLast() else null

    /** Replaces the whole stack with [route] as the new root. */
    fun reset(route: InputRoute): List<InputRoute> = entries.toList().also {
        entries.clear()
        entries.addLast(route)
    }

    fun contains(route: InputRoute): Boolean = route in entries

    companion object {
        const val DEFAULT_MAX_DEPTH = 4
    }
}
