/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.ItemSnapshotList
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.asItemSnapshotListFlow
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.core.Candidates
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class CandidatePagingPhase {
    REFRESHING,
    IDLE,
    APPENDING,
    ERROR,
    ENDED,
}

internal data class CandidateListState(
    val items: List<CandidateProto> = emptyList(),
    val highlightedIndex: Int = -1,
    val phase: CandidatePagingPhase = CandidatePagingPhase.ENDED,
    val revision: Long = 0L,
)

private data class ActiveBulk(
    val revision: Long,
    val bulk: Candidates.Bulk,
)

/** Owns the paged candidate list shared by the inline row and the expanded page. */
internal class CandidatePagingSession(
    private val rime: RimeConnection,
    scope: CoroutineScope,
) : InputBroadcastReceiver {
    private val _state = MutableStateFlow(CandidateListState())
    val state: StateFlow<CandidateListState> = _state.asStateFlow()

    @Volatile
    private var activeBulk = ActiveBulk(0L, Candidates.Bulk())

    private val sourceFactory =
        InvalidatingPagingSourceFactory {
            val active = activeBulk
            val generation = active.revision
            CandidatePagingSource(
                rime = rime,
                generation = generation,
                seed = active.bulk,
                onFinished = { outcome -> onLoadFinished(generation, outcome) },
            )
        }

    private val pager =
        Pager(
            PagingConfig(
                pageSize = 48,
                initialLoadSize = 48,
                prefetchDistance = 12,
                enablePlaceholders = false,
            ),
        ) { sourceFactory() }

    private val pagingJob =
        scope.launch {
            pager
                .flow
                .asItemSnapshotListFlow()
                .collect(::onSnapshot)
        }

    private fun onSnapshot(snapshot: ItemSnapshotList<PagedCandidate>) {
        val current = activeBulk.revision
        if (current == 0L) return
        val pagedItems = snapshot.items
        if (pagedItems.isEmpty() || pagedItems.any { it.generation != current }) return
        val items = pagedItems.map(PagedCandidate::candidate)
        _state.update { state ->
            if (state.revision != current) {
                state
            } else {
                val phase =
                    when (state.phase) {
                        CandidatePagingPhase.REFRESHING, CandidatePagingPhase.APPENDING -> CandidatePagingPhase.IDLE
                        else -> state.phase
                    }
                state.copy(
                    items = if (sameReferences(state.items, items)) state.items else items,
                    phase = phase,
                )
            }
        }
    }

    private fun onLoadFinished(
        generation: Long,
        outcome: CandidateLoadOutcome,
    ) {
        val phase =
            when {
                outcome.failed -> CandidatePagingPhase.ERROR
                outcome.nextKey == null -> CandidatePagingPhase.ENDED
                outcome.type == CandidateLoadType.REFRESH -> CandidatePagingPhase.REFRESHING
                else -> CandidatePagingPhase.APPENDING
            }
        _state.update { state ->
            if (state.revision != generation) state else state.copy(phase = phase)
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        val previous = activeBulk
        val complete = data.total >= 0 && data.candidates.size == data.total
        if (
            previous.revision != 0L &&
            complete &&
            previous.bulk.total == data.total &&
            previous.bulk.candidates.contentEquals(data.candidates)
        ) {
            if (_state.value.highlightedIndex != data.highlighted) {
                _state.update { it.copy(highlightedIndex = data.highlighted) }
            }
            return
        }

        val newRevision = previous.revision + 1
        activeBulk = ActiveBulk(newRevision, data)
        val seedEnded =
            data.candidates.isEmpty() ||
                (data.total >= 0 && data.candidates.size >= data.total)
        _state.value =
            CandidateListState(
                items = data.candidates.toList(),
                highlightedIndex = data.highlighted,
                phase = if (seedEnded) CandidatePagingPhase.ENDED else CandidatePagingPhase.REFRESHING,
                revision = newRevision,
            )
        sourceFactory.invalidate()
    }

    fun requestAppend() {
        val snapshot = _state.value
        if (snapshot.phase != CandidatePagingPhase.IDLE) return
        markAppending(snapshot)
        pager.append()
    }

    fun retryAppend() {
        val snapshot = _state.value
        if (snapshot.phase != CandidatePagingPhase.ERROR) return
        markAppending(snapshot)
        pager.retry()
    }

    private fun markAppending(snapshot: CandidateListState) {
        _state.update { state ->
            if (state.revision != snapshot.revision) {
                state
            } else {
                state.copy(phase = CandidatePagingPhase.APPENDING)
            }
        }
    }

    fun dispose() {
        pagingJob.cancel()
    }

    private fun sameReferences(
        old: List<CandidateProto>,
        new: List<CandidateProto>,
    ): Boolean = old.size == new.size && old.indices.all { old[it] === new[it] }
}
