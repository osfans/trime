/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates

import androidx.paging.PagingSource
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.core.Candidates
import com.osfans.trime.core.RimeApi
import com.osfans.trime.daemon.RimeConnection
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.lang.reflect.Proxy

private class FakeRimeConnection(
    private val all: List<CandidateProto>,
    private val failGetCandidates: Boolean = false,
) : RimeConnection {
    val requestedStarts = mutableListOf<Int>()

    private val api =
        Proxy
            .newProxyInstance(
                RimeApi::class.java.classLoader,
                arrayOf(RimeApi::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getCandidates" -> {
                        val start = args[0] as Int
                        val limit = args[1] as Int
                        requestedStarts.add(start)
                        if (failGetCandidates) error("candidate load failed")
                        all.drop(start).take(limit).toTypedArray()
                    }

                    else -> error("Unexpected RimeApi call: ${method.name}")
                }
            }.let { it as RimeApi }

    override fun <T> run(block: suspend RimeApi.() -> T): T = error("not used")

    override suspend fun <T> runOnReady(block: suspend RimeApi.() -> T): T = block(api)

    override fun runIfReady(block: suspend RimeApi.() -> Unit) = error("not used")

    override val lifecycleScope: CoroutineScope
        get() = error("not used")
}

private fun candidates(count: Int): List<CandidateProto> = List(count) { CandidateProto("c$it", "", "") }

private fun seed(
    all: List<CandidateProto>,
    total: Int = -1,
    highlighted: Int = 0,
    window: List<CandidateProto> = all.take(16),
): Candidates.Bulk = Candidates.Bulk(total, highlighted, window.toTypedArray())

private suspend fun CandidatePagingSession.awaitIdle(
    revision: Long = 1L,
    size: Int = 16,
): CandidateListState = withTimeout(5_000) {
    state.first { it.revision == revision && it.phase == CandidatePagingPhase.IDLE && it.items.size == size }
}

private suspend fun CandidatePagingSession.awaitEnded(
    size: Int,
    revision: Long = 1L,
): CandidateListState = withTimeout(5_000) {
    state.first { it.revision == revision && it.phase == CandidatePagingPhase.ENDED && it.items.size == size }
}

private suspend fun CandidatePagingSession.awaitError(
    connection: FakeRimeConnection,
    attempts: Int,
): CandidateListState = withTimeout(5_000) {
    state.first { it.phase == CandidatePagingPhase.ERROR && connection.requestedStarts.size == attempts }
}

class CandidatePagingTest :
    StringSpec({
        "refresh serves the seed without loading candidates and appends later windows" {
            val all = candidates(100)
            val connection = FakeRimeConnection(all)
            val source =
                CandidatePagingSource(
                    rime = connection,
                    generation = 1L,
                    seed = seed(all),
                )

            runBlocking {
                val refresh =
                    source.load(PagingSource.LoadParams.Refresh(null, 48, false)) as PagingSource.LoadResult.Page
                refresh.data.map { it.candidate } shouldContainExactly all.take(16)
                refresh.nextKey shouldBe 16
                connection.requestedStarts shouldBe emptyList()

                val firstAppend =
                    source.load(PagingSource.LoadParams.Append(16, 48, false)) as PagingSource.LoadResult.Page
                firstAppend.data.map { it.candidate } shouldContainExactly all.drop(16).take(48)
                firstAppend.nextKey shouldBe 64

                val lastAppend =
                    source.load(PagingSource.LoadParams.Append(64, 48, false)) as PagingSource.LoadResult.Page
                lastAppend.data.map { it.candidate } shouldContainExactly all.drop(64)
                lastAppend.nextKey shouldBe null

                val pages = refresh.data + firstAppend.data + lastAppend.data
                pages.all { it.generation == 1L } shouldBe true
                connection.requestedStarts shouldContainExactly listOf(16, 64)
            }
        }

        "eager viewport requests each appended page once after its snapshot lands" {
            val all = candidates(100)
            val connection = FakeRimeConnection(all)
            runBlocking {
                val session = CandidatePagingSession(connection, this)
                val collector =
                    launch {
                        session.state.collect { state ->
                            if (state.revision == 1L && state.phase == CandidatePagingPhase.IDLE) {
                                session.requestAppend()
                            }
                        }
                    }
                try {
                    session.onCandidateListUpdate(seed(all))
                    session.awaitEnded(100).items shouldContainExactly all
                    connection.requestedStarts shouldContainExactly listOf(16, 64)
                } finally {
                    collector.cancelAndJoin()
                    session.dispose()
                }
            }
        }

        "session appends pages, ignores complete highlight updates, and resets on replacement Bulks" {
            val all = candidates(100)
            val connection = FakeRimeConnection(all)
            runBlocking {
                val session = CandidatePagingSession(connection, this)
                try {
                    session.onCandidateListUpdate(seed(all))
                    session.state.value.items shouldContainExactly all.take(16)
                    session.awaitIdle()

                    session.requestAppend()
                    session.awaitIdle(size = 64).items shouldContainExactly all.take(64)

                    session.requestAppend()
                    session.awaitEnded(100).items shouldContainExactly all

                    session.requestAppend()
                    session.state.value.items.size shouldBe 100
                    session.state.value.phase shouldBe CandidatePagingPhase.ENDED

                    val replacement = all.drop(10).take(20)
                    session.onCandidateListUpdate(seed(all, total = 20, window = replacement))
                    session.state.value.items shouldContainExactly replacement
                    session.state.value.phase shouldBe CandidatePagingPhase.ENDED
                    session.state.value.revision shouldBe 2L

                    session.onCandidateListUpdate(seed(all, total = 20, highlighted = 5, window = replacement))
                    session.state.value.highlightedIndex shouldBe 5
                    session.state.value.items shouldContainExactly replacement
                    session.state.value.revision shouldBe 2L

                    session.onCandidateListUpdate(Candidates.Bulk(total = 0, highlighted = 0, candidates = emptyArray()))
                    session.state.value.items shouldBe emptyList()
                    session.state.value.phase shouldBe CandidatePagingPhase.ENDED
                    session.state.value.revision shouldBe 3L
                    connection.requestedStarts shouldContainExactly listOf(16, 64)
                } finally {
                    session.dispose()
                }
            }
        }

        "unknown-length Bulk with the same seed starts a new revision" {
            val all = candidates(100)
            val connection = FakeRimeConnection(all)
            runBlocking {
                val session = CandidatePagingSession(connection, this)
                try {
                    session.onCandidateListUpdate(seed(all))
                    session.awaitIdle()
                    session.requestAppend()
                    session.awaitIdle(size = 64)

                    session.onCandidateListUpdate(seed(all, highlighted = 4))
                    session.state.value.revision shouldBe 2L
                    session.state.value.items shouldContainExactly all.take(16)
                    session.state.value.highlightedIndex shouldBe 4
                    session.awaitIdle(revision = 2L)
                    connection.requestedStarts shouldContainExactly listOf(16)
                } finally {
                    session.dispose()
                }
            }
        }

        "append errors wait for an explicit retry" {
            val all = candidates(100)
            val connection = FakeRimeConnection(all, failGetCandidates = true)
            runBlocking {
                val session = CandidatePagingSession(connection, this)
                try {
                    session.onCandidateListUpdate(seed(all))
                    session.awaitIdle()

                    session.requestAppend()
                    session.awaitError(connection, attempts = 1)
                    connection.requestedStarts shouldContainExactly listOf(16)

                    session.requestAppend()
                    session.state.value.phase shouldBe CandidatePagingPhase.ERROR
                    connection.requestedStarts shouldContainExactly listOf(16)

                    session.retryAppend()
                    session.awaitError(connection, attempts = 2)
                } finally {
                    session.dispose()
                }
            }
        }
    })
