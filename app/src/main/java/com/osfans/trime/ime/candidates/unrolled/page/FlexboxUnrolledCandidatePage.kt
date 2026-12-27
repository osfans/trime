/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.view.Gravity
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.Fade
import androidx.transition.Slide
import androidx.transition.Transition
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.osfans.trime.ime.candidates.CandidateListAdapter
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.candidates.unrolled.decoration.FlexboxHorizontalDecoration
import com.osfans.trime.ime.page.InputPage
import org.kodein.di.DI
import splitties.dimensions.dp
import splitties.views.dsl.core.wrapContent

class FlexboxUnrolledCandidatePage(di: DI) : BaseUnrolledCandidatePage(di) {
    /** The page fills the board, so it fades in place instead of sliding over the grid. */
    override fun enterAnimation(from: InputPage?): Transition = Fade()

    override fun exitAnimation(to: InputPage?): Transition = Slide().apply {
        slideEdge = Gravity.TOP
    }

    override val adapter by lazy {
        object : CandidateListAdapter(scope) {
            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int,
            ): CandidateViewHolder = super.onCreateViewHolder(parent, viewType).apply {
                itemView.apply {
                    minimumWidth = dp(40)
                    val itemHeight = dp(theme.style.run { candidateViewHeight + commentHeight })
                    layoutParams =
                        FlexboxLayoutManager
                            .LayoutParams(wrapContent, itemHeight)
                            .apply { flexGrow = 1f }
                }
            }

            override fun onBindViewHolder(
                holder: CandidateViewHolder,
                position: Int,
            ) {
                super.onBindViewHolder(holder, position)
                bindCandidateUiViewHolder(holder)
            }
        }
    }

    override val layoutManager by lazy {
        FlexboxLayoutManager(context).apply {
            justifyContent = JustifyContent.SPACE_AROUND
            alignItems = AlignItems.FLEX_START
        }
    }

    override fun onCreateCandidateLayout(): UnrolledCandidateLayout = UnrolledCandidateLayout(context, scope).apply {
        recyclerView.apply {
            adapter = this@FlexboxUnrolledCandidatePage.adapter
            layoutManager = this@FlexboxUnrolledCandidatePage.layoutManager
            addItemDecoration(FlexboxHorizontalDecoration(separatorDrawable))
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(
                        recyclerView: RecyclerView,
                        dx: Int,
                        dy: Int,
                    ) {
                        updatePageControls()
                    }
                },
            )
        }
    }

    override fun updatePageControls() {
        if (!isCandidateLayoutReady) return
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        candidateLayout.pageUpBtn.isEnabled = first > 0
        candidateLayout.pageDnBtn.isEnabled =
            last in 0 until layoutManager.itemCount - 1 ||
            (last >= 0 && canRetryAppend())
        checkViewportPrefetch(last)
    }

    override fun prevPage() {
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        if (first <= 0) return
        smoothScrollTo(first - 1, LinearSmoothScroller.SNAP_TO_END)
    }

    override fun nextPage() {
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        if (last < 0) return
        if (last >= layoutManager.itemCount - 1) {
            retryAppend()
            return
        }
        smoothScrollTo(last + 1, LinearSmoothScroller.SNAP_TO_START)
    }

    private fun smoothScrollTo(
        position: Int,
        snapPreference: Int,
    ) {
        layoutManager.startSmoothScroll(
            object : LinearSmoothScroller(context) {
                override fun getVerticalSnapPreference() = snapPreference
            }.apply { targetPosition = position },
        )
    }
}
