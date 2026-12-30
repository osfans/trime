/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.util.AppUtils
import com.osfans.trime.util.Logcat

private enum class DeveloperDialog { ClearLogs }

@Composable
fun DeveloperScreen(
    onOpenTestInput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<DeveloperDialog?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        item(key = "developer-tools", contentType = "settings-section") {
            PreferenceSection(title = stringResource(R.string.section_tools)) {
                Preference(
                    title = stringResource(R.string.test_input),
                    icon = R.drawable.ic_sym_input_24,
                    onClick = onOpenTestInput,
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.real_time_logs),
                    icon = R.drawable.ic_sym_terminal_24,
                    onClick = { AppUtils.launchLogActivity(context) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.real_time_logs_clear),
                    icon = R.drawable.ic_sym_delete_sweep_24,
                    onClick = { dialog = DeveloperDialog.ClearLogs },
                )
            }
        }
    }

    when (dialog) {
        DeveloperDialog.ClearLogs -> AlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.real_time_logs_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        Logcat.default.clearLog()
                    },
                ) {
                    Text(stringResource(R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )

        null -> Unit
    }
}
