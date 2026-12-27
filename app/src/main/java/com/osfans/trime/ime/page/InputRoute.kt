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
 * The expanded candidates have no start index: the grid observes the shared
 * candidate snapshot and opens at the row of the last visible inline candidate.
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
}
