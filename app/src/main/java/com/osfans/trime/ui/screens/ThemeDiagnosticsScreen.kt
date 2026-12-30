/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeDiagnostics
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.util.DeviceInfo
import com.osfans.trime.util.toast

@Composable
fun ThemeDiagnosticsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val theme = remember { ThemeManager.activeTheme }
    val findings = remember { ThemeManager.activeFindings }
    val themeId = remember { ThemeManager.prefs.selectedTheme.getValue() }
    val report = remember {
        DeviceInfo.get(context) + ThemeDiagnostics.format(themeId, theme.name, findings)
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (findings.isNullOrEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (findings == null) {
                            R.string.theme_diagnostics_unchecked
                        } else {
                            R.string.theme_diagnostics_no_findings
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                itemsIndexed(
                    items = findings,
                    key = { index, finding ->
                        "${finding.code}:${finding.severity}:${finding.path.orEmpty()}:$index"
                    },
                    contentType = { _, _ -> "theme-finding" },
                ) { _, finding ->
                    ThemeFindingRow(finding)
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TextButton(
                    onClick = {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("theme-diagnostics", report),
                        )
                        if (clipboard.hasPrimaryClip()) {
                            context.toast(R.string.copy_done)
                        }
                    },
                ) {
                    Text(stringResource(android.R.string.copy))
                }
                TextButton(
                    onClick = {
                        val target =
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_SUBJECT,
                                    resources.getString(R.string.theme_diagnostics),
                                )
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                        context.startActivity(
                            Intent.createChooser(target, resources.getString(R.string.share)),
                        )
                    },
                ) {
                    Text(stringResource(R.string.share))
                }
            }
        }
    }
}

@Composable
private fun ThemeFindingRow(finding: ThemeDiagnostics.Finding) {
    val warning = finding.severity == ThemeDiagnostics.Severity.WARNING
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = finding.message,
            style = MaterialTheme.typography.bodyLarge,
            color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        finding.path?.let { path ->
            Text(
                text = path,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
