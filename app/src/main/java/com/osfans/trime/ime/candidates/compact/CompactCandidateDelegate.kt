/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.compact

import android.content.res.Configuration
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.view.ContextThemeWrapper
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.candidates.CandidateListState
import com.osfans.trime.ime.candidates.CandidatePagingPhase
import com.osfans.trime.ime.candidates.CandidatePagingSession
import com.osfans.trime.ime.core.InputView
import com.osfans.trime.ime.core.TrimeInputMethodService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import kotlin.math.max
import kotlin.math.min

class CompactCandidateDelegate(override val di: DI) : DIAware {
    private val context: ContextThemeWrapper by instance()
    private val rime: RimeConnection by instance()
    private val scope: ThemeScope by instance()
    private val inputView: InputView by instance()
    private val service: TrimeInputMethodService by instance()
    private val candidateSession: CandidatePagingSession by instance()

    private val theme: Theme
        get() = scope.theme

    private val fillStyle by AppPrefs.defaultInstance().keyboard.horizontalCandidateMode

    private val maxSpanCountPref by lazy {
        AppPrefs.defaultInstance().keyboard.run {
            if (context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                maxSpanCount
            } else {
                maxSpanCountLandscape
            }
        }
    }

    private var canExpand = false
    private var pendingReveal = false
    private var lastRevision = -1L
    private var lastHighlighted = -1
    private var lastItems: List<CandidateProto>? = null
    private var appliedItems: List<CandidateProto>? = null
    private var stateJob: Job? = null

    /** Whether expanding can show hidden candidates or candidates beyond the loaded window. */
    var onCanExpandChanged: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            value?.invoke(canExpand)
        }

    /** Restyles the inline list after a scheme switch. */
    fun refreshColors() {
        separatorDrawable.paint.color = scope.colors.candidateSeparatorColor
        if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    val adapter by lazy {
        CompactCandidateViewAdapter(scope).apply {
            onCandidateClick = { index ->
                rime.launchOnReady { it.selectCandidate(index, global = true) }
            }
            onCandidateLongClick = { index, view ->
                val text = currentList.getOrNull(index)?.text.orEmpty()
                inputView.showCandidateActionMenu(index, text, view, global = true)
            }
        }
    }

    val layoutManager by lazy {
        LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
    }

    val lastVisibleCandidateIndex: Int
        get() {
            val count = adapter.itemCount
            if (count == 0) return 0
            val position = layoutManager.findLastVisibleItemPosition()
            return if (position == RecyclerView.NO_POSITION) 0 else position.coerceIn(0, count - 1)
        }

    private val separatorDrawable by lazy {
        ShapeDrawable(RectShape()).apply {
            val spacing = theme.style.candidateSpacing
            val intrinsicSize = max(spacing, context.dp(spacing)).toInt()
            intrinsicWidth = intrinsicSize
            intrinsicHeight = intrinsicSize
            paint.color = scope.colors.candidateSeparatorColor
        }
    }

    val view: RecyclerView by lazy {
        object : RecyclerView(context) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                startObserving()
            }

            override fun onDetachedFromWindow() {
                stopObserving()
                super.onDetachedFromWindow()
            }

            override fun onSizeChanged(
                w: Int,
                h: Int,
                oldw: Int,
                oldh: Int,
            ) {
                super.onSizeChanged(w, h, oldw, oldh)
                updateFillSpec(w - paddingLeft - paddingRight)
            }

            override fun onLayout(
                changed: Boolean,
                l: Int,
                t: Int,
                r: Int,
                b: Int,
            ) {
                super.onLayout(changed, l, t, r, b)
                updateCanExpand()
                checkAppendPrefetch()
            }
        }.apply {
            id = R.id.candidate_view
            itemAnimator = null
            isFocusable = false
            isFocusableInTouchMode = false
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                defaultFocusHighlightEnabled = false
            }
            adapter = this@CompactCandidateDelegate.adapter
            layoutManager = this@CompactCandidateDelegate.layoutManager
            addItemDecoration(CompactCandidateDecoration(separatorDrawable))
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(
                        recyclerView: RecyclerView,
                        dx: Int,
                        dy: Int,
                    ) {
                        updateCanExpand()
                        checkAppendPrefetch()
                    }
                },
            )
        }
    }

    private fun startObserving() {
        if (stateJob?.isActive == true) return
        stateJob =
            service.lifecycleScope.launch {
                candidateSession.state.collect(::render)
            }
    }

    private fun stopObserving() {
        stateJob?.cancel()
        stateJob = null
    }

    private fun render(state: CandidateListState) {
        val revisionChanged = state.revision != lastRevision
        if (revisionChanged) {
            lastRevision = state.revision
            pendingReveal = true
        }
        val highlightChanged = state.highlightedIndex != lastHighlighted
        lastHighlighted = state.highlightedIndex
        adapter.setHighlighted(state.highlightedIndex)
        if (state.items !== lastItems) {
            val submitted = state.items
            lastItems = submitted
            adapter.submitList(
                submitted,
                Runnable {
                    appliedItems = submitted
                    onItemsApplied()
                },
            )
        } else if (state.items === appliedItems) {
            onItemsApplied()
        }
        if (highlightChanged && !revisionChanged) {
            pendingReveal = true
            view.post { revealPending() }
        }
    }

    private fun onItemsApplied() {
        updateFillSpec(view.width - view.paddingLeft - view.paddingRight)
        view.post {
            updateCanExpand()
            checkAppendPrefetch()
            revealPending()
        }
    }

    private fun revealPending() {
        if (!pendingReveal) return
        val state = candidateSession.state.value
        if (state.items !== appliedItems) return
        val target = state.highlightedIndex
        if (target !in 0 until adapter.itemCount) return
        pendingReveal = false
        revealCandidate(target)
    }

    private fun updateFillSpec(contentWidth: Int) {
        val count = adapter.itemCount
        if (contentWidth <= 0 || count <= 0) {
            adapter.setItemWidth(0, false)
            return
        }
        val divider = separatorDrawable.intrinsicWidth
        val spanCount = max(1, min(count, maxSpanCountPref.getValue()))
        val columnWidth = max(0, contentWidth / spanCount - divider)
        when (fillStyle) {
            CompactCandidateMode.NEVER_FILL -> adapter.setItemWidth(0, false)
            CompactCandidateMode.AUTO_FILL -> adapter.setItemWidth(columnWidth, false)
            CompactCandidateMode.EQUAL_WIDTH -> adapter.setItemWidth(columnWidth, true)
        }
    }

    private fun updateCanExpand() {
        val count = adapter.itemCount
        if (count == 0) {
            setCanExpand(false)
            return
        }
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        val hasHidden = first > 0 || (last != RecyclerView.NO_POSITION && last < count - 1)
        val hasMore = candidateSession.state.value.phase != CandidatePagingPhase.ENDED
        setCanExpand(hasHidden || hasMore)
    }

    private fun checkAppendPrefetch() {
        val count = adapter.itemCount
        if (count == 0) return
        val last = layoutManager.findLastVisibleItemPosition()
        if (last != RecyclerView.NO_POSITION && last >= count - 12) {
            candidateSession.requestAppend()
        }
    }

    private fun revealCandidate(position: Int) {
        if (position !in 0 until adapter.itemCount) return
        val child = layoutManager.findViewByPosition(position)
        if (child == null) {
            view.scrollToPosition(position)
            return
        }
        val contentStart = view.paddingLeft
        val contentEnd = view.width - view.paddingRight
        if (child.left >= contentStart && child.right <= contentEnd) return
        view.smoothScrollToPosition(position)
    }

    private fun setCanExpand(value: Boolean) {
        if (canExpand == value) return
        canExpand = value
        onCanExpandChanged?.invoke(value)
    }
}
