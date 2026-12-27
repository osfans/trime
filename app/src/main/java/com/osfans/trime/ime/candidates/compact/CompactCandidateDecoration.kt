/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.compact

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import splitties.dimensions.dp

class CompactCandidateDecoration(
    private val drawable: Drawable,
) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        when (parent.layoutDirection) {
            View.LAYOUT_DIRECTION_LTR -> outRect.right = drawable.intrinsicWidth
            View.LAYOUT_DIRECTION_RTL -> outRect.left = drawable.intrinsicWidth
            else -> outRect.setEmpty()
        }
    }

    override fun onDraw(
        c: Canvas,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val inset = parent.dp(8)
        for (i in 0 until parent.childCount) {
            val view = parent.getChildAt(i)
            val lp = view.layoutParams as RecyclerView.LayoutParams
            val left: Int
            val right: Int
            when (parent.layoutDirection) {
                View.LAYOUT_DIRECTION_LTR -> {
                    left = view.right + lp.rightMargin
                    right = left + drawable.intrinsicWidth
                }

                View.LAYOUT_DIRECTION_RTL -> {
                    right = view.left + lp.leftMargin
                    left = right - drawable.intrinsicWidth
                }

                else -> {
                    left = view.left
                    right = left + drawable.intrinsicWidth
                }
            }
            val top = view.top - lp.topMargin
            val bottom = view.bottom + lp.bottomMargin
            drawable.setBounds(left, top + inset, right, bottom - inset)
            drawable.draw(c)
        }
    }
}
