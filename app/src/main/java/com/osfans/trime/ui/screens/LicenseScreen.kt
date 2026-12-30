/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.License
import com.osfans.trime.R
import com.osfans.trime.ui.common.LoadingContent
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class LicenseEntry(
    val uniqueId: String,
    val artifactVersion: String,
    val licenses: List<License>,
    val licenseNames: String,
)

@Composable
fun LicenseScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var entries by remember { mutableStateOf<List<LicenseEntry>?>(null) }
    var licenseDialog by remember { mutableStateOf<LicenseEntry?>(null) }

    LaunchedEffect(Unit) {
        entries =
            runCatching {
                withContext(Dispatchers.IO) {
                    val jsonString =
                        resources
                            .openRawResource(R.raw.aboutlibraries)
                            .bufferedReader()
                            .use { it.readText() }
                    Libs
                        .Builder()
                        .withJson(jsonString)
                        .build()
                        .libraries
                        .sortedBy {
                            if (it.tag == "native") it.uniqueId.uppercase() else it.uniqueId.lowercase()
                        }.map {
                            LicenseEntry(
                                uniqueId = it.uniqueId,
                                artifactVersion = it.artifactVersion.orEmpty(),
                                licenses = it.licenses.toList(),
                                licenseNames = it.licenses.joinToString { license ->
                                    license.spdxId ?: license.name
                                },
                            )
                        }
                }
            }.getOrDefault(emptyList())
    }

    val loaded = entries
    if (loaded == null) {
        LoadingContent(modifier = modifier)
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(
            items = loaded,
            key = { "${it.uniqueId}:${it.artifactVersion}" },
            contentType = { "license-row" },
        ) { entry ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Preference(
                    title = "${entry.uniqueId}:${entry.artifactVersion}",
                    summary = entry.licenseNames,
                    icon = R.drawable.ic_sym_description_24,
                    onClick = { showLicense(context, entry, onMultiple = { licenseDialog = entry }) },
                )
            }
        }
    }

    licenseDialog?.let { entry ->
        AlertDialog(
            onDismissRequest = { licenseDialog = null },
            title = { Text(entry.uniqueId) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    entry.licenses.forEach { license ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    licenseDialog = null
                                    openLicenseUrl(context, license)
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = license.spdxId ?: license.name,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { licenseDialog = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private fun showLicense(
    context: Context,
    entry: LicenseEntry,
    onMultiple: () -> Unit,
) {
    when (entry.licenses.size) {
        0 -> Unit
        1 -> openLicenseUrl(context, entry.licenses.first())
        else -> onMultiple()
    }
}

private fun openLicenseUrl(
    context: Context,
    license: License,
) {
    val url = license.url
    if (url.isNullOrBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }.onFailure {
        context.toast(it)
    }
}
