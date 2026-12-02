/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.view.View
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.compact.CompactCandidateDelegate
import com.osfans.trime.ime.candidates.unrolled.CandidatesPagingSource
import com.osfans.trime.ime.candidates.unrolled.PagingCandidateViewAdapter
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.core.InputView
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import kotlin.math.max

/**
 * The expanded candidate grid.
 *
 * It takes over the whole board area, including the candidate row, so the
 * inline row and the grid are never visible together. That removes the old
 * "start the grid where the bar stopped" offset: the grid simply starts at
 * [anchor], normally the highlighted candidate.
 */
abstract class BaseUnrolledCandidatePage(
    di: DI,
    protected val anchor: Int,
) : InputPage(di) {
    protected val service: TrimeInputMethodService by instance()
    protected val rime: RimeConnection by instance()
    protected val scope: ThemeScope by instance()
    private val inputView: InputView by instance()
    private val navigator: InputNavigator by instance()
    private val compactCandidate: CompactCandidateDelegate by instance()

    protected val theme: Theme
        get() = scope.theme

    protected lateinit var candidateLayout: UnrolledCandidateLayout

    override val route: InputRoute
        get() = InputRoute.Candidates(anchor)

    override val showsBar: Boolean
        get() = false

    protected val separatorDrawable by lazy {
        ShapeDrawable(RectShape()).apply {
            val spacing = theme.style.candidateSpacing
            val intrinsicSize = max(spacing, context.dp(spacing)).toInt()
            intrinsicWidth = intrinsicSize
            intrinsicHeight = intrinsicSize
            paint.color = scope.colors.candidateSeparatorColor
        }
    }

    override fun refreshColors() {
        if (!::candidateLayout.isInitialized) return
        // the decorations share this drawable, so re-coloring its paint repaints the dividers
        separatorDrawable.paint.color = scope.colors.candidateSeparatorColor
        candidateLayout.refreshColors()
        // visible rows re-apply their colors on rebind
        adapter.notifyDataSetChanged()
    }

    abstract fun onCreateCandidateLayout(): UnrolledCandidateLayout

    final override fun contentView(): View {
        candidateLayout =
            onCreateCandidateLayout().apply {
                recyclerView.apply {
                    // disable item cross-fade animation
                    itemAnimator = null
                }
            }
        return candidateLayout
    }

    abstract val adapter: PagingCandidateViewAdapter
    abstract val layoutManager: RecyclerView.LayoutManager

    private val candidatesPager by lazy {
        Pager(
            config = PagingConfig(
                pageSize = 48,
                enablePlaceholders = false,
            ),
            pagingSourceFactory = {
                CandidatesPagingSource(
                    rime,
                    total = compactCandidate.adapter.total,
                    offset = anchor,
                )
            },
        )
    }

    private var candidatesSubmitJob: Job? = null

    override fun onShown() {
        // The page is attached by now; fall back to the service scope if the
        // view tree owner is missing, so a missing owner cannot blank the board.
        val lifecycleScope = candidateLayout.findViewTreeLifecycleOwner()?.lifecycleScope ?: service.lifecycleScope
        adapter.prepare(
            offset = anchor,
            highlightedIndex = compactCandidate.adapter.highlightedIdx,
        )
        candidatesSubmitJob?.cancel()
        candidatesSubmitJob =
            lifecycleScope.launch {
                // Seed before the pager starts: the expanded page covers the bar,
                // so an empty grid for the first frames reads as a flash where
                // the candidate row used to be.
                seedFromAnchor()?.let { adapter.submitData(it) }
                candidatesPager.flow.collectLatest {
                    adapter.submitData(it)
                }
            }
    }

    /**
     * Seeds the grid from the bulk candidates the inline row already holds:
     * reading them is free, while asking Rime would block the main thread on
     * the Rime dispatcher during a deploy.
     */
    private fun seedFromAnchor(): PagingData<CandidateProto>? {
        val known = compactCandidate.adapter.items
        if (anchor !in known.indices) return null
        return PagingData.from(known.subList(anchor, known.size).toList())
    }

    fun bindCandidateUiViewHolder(holder: CandidateViewHolder) {
        holder.itemView.run {
            setOnClickListener { _ ->
                rime.launchOnReady { it.selectCandidate(holder.idx, global = true) }
                // Leaving from inside click dispatch would remove this view tree
                // while it is still delivering the event.
                holder.itemView.post { navigator.resetTo(InputRoute.Keyboard) }
            }
            setOnLongClickListener { view ->
                inputView.showCandidateActionMenu(holder.idx, holder.text, view, global = true)
                true
            }
        }
    }

    override fun onHidden() = stopLoading()

    override fun onDispose() = stopLoading()

    private fun stopLoading() {
        candidatesSubmitJob?.cancel()
        candidatesSubmitJob = null
    }
}
