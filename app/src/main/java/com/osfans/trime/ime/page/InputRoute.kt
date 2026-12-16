/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

/**
 * Where the board should go. A route carries its parameters, so navigation no
 * longer depends on callers constructing page instances themselves.
 *
 * The expanded candidates have no start index: the grid always shows the
 * window from its first entry, because the inline row only shows a prefix.
 */
sealed interface InputRoute {
    data object Keyboard : InputRoute

    data object Liquid : InputRoute

    data class Clipboard(val tab: Int = 0) : InputRoute

    data class Segments(
        val text: String,
        val sensitive: Boolean = false,
    ) : InputRoute

    data object Switches : InputRoute

    data object Candidates : InputRoute

    data object Handwriting : InputRoute
}
