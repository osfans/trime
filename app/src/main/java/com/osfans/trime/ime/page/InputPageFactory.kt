/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import com.osfans.trime.ime.candidates.unrolled.page.FlexboxUnrolledCandidatePage
import com.osfans.trime.ime.clipboard.ClipboardPage
import com.osfans.trime.ime.handwriting.HandwritingPage
import com.osfans.trime.ime.keyboard.KeyboardPage
import com.osfans.trime.ime.segments.SegmentsPage
import com.osfans.trime.ime.switches.SwitchOptionPage
import com.osfans.trime.ime.symbol.LiquidPage
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance

/** Turns a route into a page. The only place that knows every concrete page. */
fun interface InputPageFactory {
    fun create(route: InputRoute): InputPage
}

class TrimeInputPageFactory(override val di: DI) :
    DIAware,
    InputPageFactory {
    private val keyboard: KeyboardPage by instance()
    private val liquid: LiquidPage by instance()

    override fun create(route: InputRoute): InputPage = when (route) {
        InputRoute.Keyboard -> keyboard
        InputRoute.Liquid -> liquid
        InputRoute.Switches -> SwitchOptionPage(di)
        is InputRoute.Clipboard -> ClipboardPage(di, route.tab)
        is InputRoute.Segments -> SegmentsPage(di, route.text, route.sensitive)
        InputRoute.Candidates -> FlexboxUnrolledCandidatePage(di)
        InputRoute.Handwriting -> HandwritingPage(di)
    }
}
