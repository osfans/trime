/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.core.Candidates
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.candidates.CandidateListAdapter
import com.osfans.trime.ime.candidates.CandidatePagingPhase
import com.osfans.trime.ime.candidates.CandidatePagingSession
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.compact.CompactCandidateDelegate
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.core.InputView
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import kotlin.math.max

/** Expanded candidate grid that shares the paging snapshot with the inline row. */
abstract class BaseUnrolledCandidatePage(di: DI) :
    InputPage(di),
    InputBroadcastReceiver {
    protected val service: TrimeInputMethodService by instance()
    protected val rime: RimeConnection by instance()
    protected val scope: ThemeScope by instance()
    private val inputView: InputView by instance()
    private val navigator: InputNavigator by instance()
    private val compactCandidate: CompactCandidateDelegate by instance()
    private val candidateSession: CandidatePagingSession by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    protected val theme: Theme
        get() = scope.theme

    protected lateinit var candidateLayout: UnrolledCandidateLayout

    override val route: InputRoute
        get() = InputRoute.Candidates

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
        // The decorations share this drawable, so repainting it recolors every divider.
        separatorDrawable.paint.color = scope.colors.candidateSeparatorColor
        candidateLayout.refreshColors()
        if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    abstract fun onCreateCandidateLayout(): UnrolledCandidateLayout

    abstract val adapter: CandidateListAdapter
    abstract val layoutManager: RecyclerView.LayoutManager

    protected val isCandidateLayoutReady: Boolean
        get() = ::candidateLayout.isInitialized

    abstract fun prevPage()

    abstract fun nextPage()

    final override fun contentView(): View {
        candidateLayout =
            onCreateCandidateLayout().apply {
                recyclerView.apply {
                    itemAnimator = null
                }
                backButton.setOnClickListener { navigator.back() }
                // Dispatch Backspace through the keyboard listener so Rime handles deletion as usual.
                backspaceButton.setOnClickListener {
                    commonKeyboardActionListener.listener.onKey(KeyEvent.KEYCODE_DEL, 0)
                }
                pageUpBtn.setOnClickListener { prevPage() }
                pageDnBtn.setOnClickListener { nextPage() }
            }
        return candidateLayout
    }

    private var candidatesJob: Job? = null
    private var pageScope: LifecycleCoroutineScope? = null
    private var pendingScrollIndex = RecyclerView.NO_POSITION
    private var seenRevision = -1L
    private var lastSubmittedItems: List<CandidateProto>? = null
    private var appliedItems: List<CandidateProto>? = null

    override fun onShown() {
        // Fall back to the service scope when the view-tree owner is missing.
        val lifecycleScope = candidateLayout.findViewTreeLifecycleOwner()?.lifecycleScope ?: service.lifecycleScope
        pageScope = lifecycleScope
        val lastVisible = compactCandidate.lastVisibleCandidateIndex
        pendingScrollIndex = if (lastVisible > 0) lastVisible else RecyclerView.NO_POSITION
        seenRevision = candidateSession.state.value.revision
        lastSubmittedItems = adapter.currentList
        appliedItems = adapter.currentList

        candidatesJob?.cancel()
        candidatesJob =
            lifecycleScope.launch {
                candidateSession.state.collect { state ->
                    if (pageScope !== lifecycleScope) return@collect
                    if (state.revision != seenRevision) {
                        seenRevision = state.revision
                        pendingScrollIndex = 0
                    }
                    submitState(state.items, state.highlightedIndex)
                }
            }
        if (canRetryAppend()) {
            retryAppend()
        }
    }

    protected fun canRetryAppend(): Boolean = candidateSession.state.value.phase == CandidatePagingPhase.ERROR

    protected fun retryAppend() = candidateSession.retryAppend()

    private fun submitState(
        items: List<CandidateProto>,
        highlightedIndex: Int,
    ) {
        adapter.setHighlighted(highlightedIndex)
        if (lastSubmittedItems !== items) {
            lastSubmittedItems = items
            adapter.submitList(
                items,
                Runnable {
                    appliedItems = items
                    onItemsApplied()
                },
            )
        } else if (lastSubmittedItems === appliedItems) {
            onItemsApplied()
        }
    }

    private fun onItemsApplied() {
        if (pageScope == null) return
        val recyclerView = candidateLayout.recyclerView
        recyclerView.post {
            if (pageScope == null) return@post
            val target = pendingScrollIndex
            if (target != RecyclerView.NO_POSITION && target in 0 until adapter.itemCount) {
                pendingScrollIndex = RecyclerView.NO_POSITION
                recyclerView.scrollToPosition(target)
            }
            updatePageControls()
            recyclerView.postOnAnimation {
                if (pageScope != null) updatePageControls()
            }
        }
    }

    protected open fun updatePageControls() {}

    protected fun checkViewportPrefetch(lastVisible: Int) {
        val count = adapter.itemCount
        if (count == 0) return
        if (lastVisible != RecyclerView.NO_POSITION && lastVisible >= count - 1 - 12) {
            candidateSession.requestAppend()
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        if (pageScope == null) return
        if (data.candidates.isEmpty()) {
            navigator.back()
        }
    }

    fun bindCandidateUiViewHolder(holder: CandidateViewHolder) {
        holder.itemView.run {
            setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index == RecyclerView.NO_POSITION) return@setOnClickListener
                rime.launchOnReady { it.selectCandidate(index, global = true) }
                // Reset after dispatch so the page is not removed while delivering the click.
                holder.itemView.post { navigator.resetTo(InputRoute.Keyboard) }
            }
            setOnLongClickListener { view ->
                val index = holder.bindingAdapterPosition
                if (index == RecyclerView.NO_POSITION) return@setOnLongClickListener true
                inputView.showCandidateActionMenu(
                    index,
                    adapter.currentList.getOrNull(index)?.text.orEmpty(),
                    view,
                    global = true,
                )
                true
            }
        }
    }

    override fun onHidden() = stopObserving()

    override fun onDispose() = stopObserving()

    private fun stopObserving() {
        candidatesJob?.cancel()
        candidatesJob = null
        pendingScrollIndex = RecyclerView.NO_POSITION
        lastSubmittedItems = null
        appliedItems = null
        pageScope = null
    }
}
