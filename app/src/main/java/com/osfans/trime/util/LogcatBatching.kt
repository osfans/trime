/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class LogEntry(
    val id: Long,
    val text: String,
)

internal fun String.estimatedLogDisplayWidth(): Int = sumOf { ch ->
    when {
        ch == '\t' -> 8
        ch.code > 0x7F -> 2
        else -> 1
    }
}

/**
 * Collects [Logcat.logFlow] off the main thread and delivers lines in batches.
 */
internal suspend fun Logcat.collectLogcatBatches(
    batchSize: Int = 64,
    maxWaitMillis: Long = 50L,
    onBatch: suspend (List<String>) -> Unit,
) = coroutineScope {
    val limit = batchSize.coerceAtLeast(1)
    val waitMillis = maxWaitMillis.coerceAtLeast(1L)
    val incoming = Channel<String>(Channel.BUFFERED)
    // Start collecting before starting logcat so no early lines are dropped.
    val collector =
        launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                logFlow.collect { incoming.send(it) }
            } finally {
                incoming.close()
            }
        }
    initLogFlow()
    try {
        while (isActive) {
            val first = incoming.receiveCatching().getOrNull() ?: break
            val batch = ArrayList<String>(limit)
            batch.add(first)
            val deadlineNanos = System.nanoTime() + waitMillis * 1_000_000L
            while (batch.size < limit) {
                val remainingNanos = deadlineNanos - System.nanoTime()
                if (remainingNanos <= 0L) break
                val remainingMillis = ((remainingNanos + 999_999L) / 1_000_000L).coerceAtLeast(1L)
                val next =
                    withTimeoutOrNull(remainingMillis) {
                        incoming.receiveCatching().getOrNull()
                    } ?: break
                batch.add(next)
            }
            onBatch(batch)
        }
    } finally {
        collector.cancelAndJoin()
    }
}
