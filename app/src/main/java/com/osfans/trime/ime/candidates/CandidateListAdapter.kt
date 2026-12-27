/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates

import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.data.theme.ThemeScope

open class CandidateListAdapter(
    private val scope: ThemeScope,
) : ListAdapter<CandidateProto, CandidateViewHolder>(diffCallback) {
    companion object {
        private val diffCallback =
            object : DiffUtil.ItemCallback<CandidateProto>() {
                override fun areItemsTheSame(
                    oldItem: CandidateProto,
                    newItem: CandidateProto,
                ): Boolean = oldItem === newItem

                override fun areContentsTheSame(
                    oldItem: CandidateProto,
                    newItem: CandidateProto,
                ): Boolean = oldItem == newItem
            }
    }

    private var highlightedIndex: Int = -1

    fun setHighlighted(index: Int) {
        val previous = highlightedIndex
        if (previous == index) return
        highlightedIndex = index
        if (previous in 0 until itemCount) notifyItemChanged(previous)
        if (index in 0 until itemCount) notifyItemChanged(index)
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): CandidateViewHolder = CandidateViewHolder(CandidateItemUi(parent.context, scope))

    override fun onBindViewHolder(
        holder: CandidateViewHolder,
        position: Int,
    ) {
        holder.ui.update(getItem(position), position == highlightedIndex)
    }
}
