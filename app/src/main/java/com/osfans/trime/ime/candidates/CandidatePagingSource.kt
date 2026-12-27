/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.core.Candidates
import com.osfans.trime.daemon.RimeConnection
import kotlinx.coroutines.CancellationException
import timber.log.Timber

internal enum class CandidateLoadType {
    REFRESH,
    APPEND,
}

internal data class CandidateLoadOutcome(
    val type: CandidateLoadType,
    val nextKey: Int?,
    val failed: Boolean = false,
)

internal data class PagedCandidate(
    val generation: Long,
    val candidate: CandidateProto,
)

internal class CandidatePagingSource(
    private val rime: RimeConnection,
    private val generation: Long,
    private val seed: Candidates.Bulk,
    private val onFinished: (CandidateLoadOutcome) -> Unit = {},
) : PagingSource<Int, PagedCandidate>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, PagedCandidate> {
        val loadType =
            when (params) {
                is LoadParams.Refresh -> CandidateLoadType.REFRESH
                is LoadParams.Append -> CandidateLoadType.APPEND
                is LoadParams.Prepend -> return LoadResult.Invalid()
            }
        return try {
            val page =
                if (loadType == CandidateLoadType.REFRESH) {
                    loadSeed()
                } else {
                    loadWindow(checkNotNull(params.key), params.loadSize)
                }
            onFinished(CandidateLoadOutcome(loadType, page.nextKey))
            page
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to load candidates")
            onFinished(CandidateLoadOutcome(loadType, null, failed = true))
            LoadResult.Error(e)
        }
    }

    private fun loadSeed(): LoadResult.Page<Int, PagedCandidate> {
        val data = seed.candidates.map { PagedCandidate(generation, it) }
        val nextKey =
            when {
                data.isEmpty() -> null
                seed.total >= 0 && data.size >= seed.total -> null
                else -> data.size
            }
        return LoadResult.Page(
            data = data,
            prevKey = null,
            nextKey = nextKey,
        )
    }

    private suspend fun loadWindow(
        startIndex: Int,
        loadSize: Int,
    ): LoadResult.Page<Int, PagedCandidate> {
        val limit =
            if (seed.total >= 0) {
                (seed.total - startIndex).coerceAtMost(loadSize)
            } else {
                loadSize
            }
        if (limit <= 0) {
            return LoadResult.Page(
                data = emptyList(),
                prevKey = null,
                nextKey = null,
            )
        }
        val candidates =
            rime.runOnReady {
                getCandidates(startIndex, limit)
            }
        val nextKey =
            when {
                candidates.isEmpty() -> null
                seed.total >= 0 && startIndex + candidates.size >= seed.total -> null
                candidates.size < limit -> null
                else -> startIndex + candidates.size
            }
        return LoadResult.Page(
            data = candidates.map { PagedCandidate(generation, it) },
            prevKey = null,
            nextKey = nextKey,
        )
    }

    // A refresh always restarts from the Bulk snapshot.
    override fun getRefreshKey(state: PagingState<Int, PagedCandidate>): Int? = null
}
