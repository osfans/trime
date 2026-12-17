/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.popup.PopupDelegate

/** Services a [KeyView] needs from the view that hosts it. */
interface KeyViewHost {
    val service: TrimeInputMethodService
    val popup: PopupDelegate
    val labelEnter: String
    val keyTextSize: Float
    val keyLongTextSize: Float
    val symbolTextSize: Float
    val popupOnKeyPress: Boolean
    val hookShiftArrow: Boolean
    val hideKeySymbol: Boolean
    val hideKeyHint: Boolean

    fun invalidateAllKeys()
}
