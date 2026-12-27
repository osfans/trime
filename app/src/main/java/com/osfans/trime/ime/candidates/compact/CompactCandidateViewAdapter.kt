/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.compact

import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.candidates.CandidateListAdapter
import com.osfans.trime.ime.candidates.CandidateViewHolder
import splitties.dimensions.dp
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.wrapContent
import kotlin.math.max

class CompactCandidateViewAdapter(
    scope: ThemeScope,
) : CandidateListAdapter(scope) {
    private var itemWidth = 0
    private var fixedWidth = false
    private var baseMinWidth = 0

    var onCandidateClick: ((Int) -> Unit)? = null
    var onCandidateLongClick: ((Int, View) -> Unit)? = null

    fun setItemWidth(value: Int, fixed: Boolean) {
        val effective = max(baseMinWidth, value)
        if (itemWidth == effective && fixedWidth == fixed) return
        itemWidth = effective
        fixedWidth = fixed
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): CandidateViewHolder = super.onCreateViewHolder(parent, viewType).apply {
        baseMinWidth = parent.context.dp(40)
        itemWidth = max(itemWidth, baseMinWidth)
        ui.root.apply {
            minimumWidth = itemWidth
            layoutParams = RecyclerView.LayoutParams(if (fixedWidth) itemWidth else wrapContent, matchParent)
        }
        itemView.setOnClickListener {
            val position = bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) onCandidateClick?.invoke(position)
        }
        itemView.setOnLongClickListener { view ->
            val position = bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) onCandidateLongClick?.invoke(position, view)
            true
        }
    }

    override fun onBindViewHolder(
        holder: CandidateViewHolder,
        position: Int,
    ) {
        super.onBindViewHolder(holder, position)
        val width = max(baseMinWidth, itemWidth)
        holder.ui.root.apply {
            minimumWidth = width
            updateLayoutParams<RecyclerView.LayoutParams> {
                this.width = if (fixedWidth) width else wrapContent
            }
        }
    }
}
