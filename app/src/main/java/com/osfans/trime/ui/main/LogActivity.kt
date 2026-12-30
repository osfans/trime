/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.ui.theme.TrimeTheme
import com.osfans.trime.ui.theme.applyPlatformTheme
import com.osfans.trime.util.DeviceInfo
import com.osfans.trime.util.LogEntry
import com.osfans.trime.util.Logcat
import com.osfans.trime.util.collectLogcatBatches
import com.osfans.trime.util.estimatedLogDisplayWidth
import com.osfans.trime.util.iso8601UTCDateTime
import com.osfans.trime.util.toast
import io.github.whiredplanck.storageaccess.StorageAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

class LogActivity : ComponentActivity() {
    private val storageAccess = StorageAccess(this)

    companion object {
        const val FROM_DEPLOY = "from_deploy"
        const val DEPLOY_FAILURE_TRACE = "deploy_failure_trace"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyPlatformTheme()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val fromDeploy = intent.hasExtra(FROM_DEPLOY)
        val deployTrace = intent.getStringExtra(DEPLOY_FAILURE_TRACE) ?: "<empty>"
        setContent {
            TrimeTheme {
                LogScreen(
                    fromDeploy = fromDeploy,
                    deployTrace = deployTrace,
                    onBack = ::finish,
                    scope = lifecycleScope,
                    storageAccess = storageAccess,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogScreen(
    fromDeploy: Boolean,
    deployTrace: String,
    onBack: () -> Unit,
    scope: CoroutineScope,
    storageAccess: StorageAccess,
) {
    val context = LocalContext.current
    val logcat = remember(fromDeploy) { if (fromDeploy) null else Logcat() }
    val nextLogLineId = remember(fromDeploy) { AtomicLong(0L) }
    val lines = remember(fromDeploy) {
        mutableStateListOf<LogEntry>().apply {
            if (fromDeploy) add(LogEntry(nextLogLineId.getAndIncrement(), deployTrace))
        }
    }
    val listState = rememberLazyListState()
    val horizontalScrollState = rememberScrollState()
    val textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun measureLineWidth(line: String) = with(density) {
        textMeasurer.measure(line, style = textStyle, softWrap = false).size.width.toDp()
    }
    val maxLineWidth =
        remember(fromDeploy, textStyle, textMeasurer, density) {
            mutableStateOf(lines.maxOfOrNull { measureLineWidth(it.text) } ?: 0.dp)
        }

    DisposableEffect(logcat) {
        onDispose {
            logcat?.shutdownLogFlow()
            logcat?.cancel()
        }
    }
    LaunchedEffect(logcat) {
        val active = logcat ?: return@LaunchedEffect
        active.collectLogcatBatches { batch ->
            val width = batch.maxByOrNull { it.estimatedLogDisplayWidth() }?.let(::measureLineWidth) ?: 0.dp
            lines.addAll(batch.map { LogEntry(nextLogLineId.getAndIncrement(), it) })
            if (width > maxLineWidth.value) maxLineWidth.value = width
        }
    }

    fun copyLog() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("log", lines.joinToString("\n") { it.text }))
        if (clipboard.hasPrimaryClip()) {
            context.toast(R.string.copy_done)
        }
    }

    fun exportLog() {
        scope.launch {
            val result =
                runCatching {
                    val doc =
                        storageAccess.createFile(
                            filename = "${context.packageName}-${iso8601UTCDateTime()}.txt",
                            mimeType = "text/plain",
                        ) ?: return@runCatching
                    val logText = lines.joinToString("\n") { it.text }
                    val deviceInfo = DeviceInfo.get(context)
                    withContext(Dispatchers.IO) {
                        StorageAccess.writeFile(doc.uri) { outs ->
                            outs.bufferedWriter().use {
                                it.write(deviceInfo)
                                it.newLine()
                                it.write(logText)
                            }
                        }
                    }
                }
            context.toast(result)
        }
    }

    fun jumpToBottom() {
        if (lines.isNotEmpty()) {
            scope.launch {
                listState.animateScrollToItem(lines.lastIndex)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (fromDeploy) R.string.deploy_failure else R.string.real_time_logs,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_sym_arrow_back_24),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    if (!fromDeploy) {
                        TextButton(
                            onClick = {
                                lines.clear()
                                maxLineWidth.value = 0.dp
                            },
                        ) {
                            Text(stringResource(R.string.clear))
                        }
                    }
                    TextButton(onClick = { exportLog() }) {
                        Text(stringResource(R.string.export))
                    }
                    if (fromDeploy) {
                        TextButton(onClick = { copyLog() }) {
                            Text(stringResource(android.R.string.copy))
                        }
                    }
                    TextButton(onClick = { jumpToBottom() }) {
                        Text(stringResource(R.string.scroll_to_bottom))
                    }
                }
            }
        },
    ) { padding ->
        LogContent(
            lines = lines,
            maxLineWidth = maxLineWidth,
            listState = listState,
            horizontalScrollState = horizontalScrollState,
            textStyle = textStyle,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        )
    }
}

@Composable
private fun LogContent(
    lines: List<LogEntry>,
    maxLineWidth: State<Dp>,
    listState: LazyListState,
    horizontalScrollState: ScrollState,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    // Keep the horizontal scroll range stable while vertically scrolling past short lines.
    val minLogWidth = maxLineWidth.value + 24.dp
    BoxWithConstraints(modifier = modifier) {
        val contentWidth = maxOf(maxWidth, minLogWidth)
        Row(modifier = Modifier.horizontalScroll(horizontalScrollState)) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(contentWidth),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                itemsIndexed(
                    items = lines,
                    key = { _, entry -> entry.id },
                    contentType = { _, _ -> "log-line" },
                ) { _, entry ->
                    val line = entry.text
                    val color = when (line.getOrNull(19)) {
                        'V', 'D' -> colorScheme.onSurfaceVariant
                        'I' -> colorScheme.primary
                        'W' -> colorScheme.tertiary
                        'E', 'F' -> colorScheme.error
                        else -> colorScheme.onSurface
                    }
                    Text(
                        text = line,
                        color = color,
                        style = textStyle,
                        softWrap = false,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}
