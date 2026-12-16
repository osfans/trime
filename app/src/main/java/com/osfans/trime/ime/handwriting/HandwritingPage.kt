/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.view.View
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import org.kodein.di.DI

/**
 * 手写页。占用整个输入板区域，不用共享候选栏（候选由手写面板自己画一行）。
 */
class HandwritingPage(override val di: DI) : InputPage(di) {
    override val route: InputRoute = InputRoute.Handwriting

    override fun contentView(): View = HandwritingBoard(context, di)

    override val showsBar: Boolean get() = false
}
