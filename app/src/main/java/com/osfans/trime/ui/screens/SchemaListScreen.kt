/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.osfans.trime.R
import com.osfans.trime.core.SchemaItem
import com.osfans.trime.ui.common.LoadingContent
import com.osfans.trime.ui.main.MainViewModel
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
fun SchemaListScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val cardCorner = MaterialTheme.shapes.large.topStart
    val snackbarHostState = remember { SnackbarHostState() }
    val entries = remember { mutableStateListOf<SchemaItem>() }
    val selectedIds = remember { mutableStateListOf<String>() }
    var available by remember { mutableStateOf<List<SchemaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var dirty by remember { mutableStateOf(false) }
    var multiSelect by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loadResult =
            runCatching {
                val availableSet = viewModel.rime.runOnReady { availableSchemata().toSet() }
                val enabledIds = viewModel.rime.runOnReady { enabledSchemata().map { it.id } }
                available = availableSet.toList()
                entries.clear()
                entries.addAll(available.filter { it.id in enabledIds })
            }
        loadResult.exceptionOrNull()?.let { Timber.w(it) }
        loading = false
    }

    fun showUndoSnackBar(
        message: String,
        onUndo: () -> Unit,
    ) {
        scope.launch {
            val result =
                snackbarHostState.showSnackbar(
                    message = message,
                    actionLabel = resources.getString(R.string.undo),
                    duration = SnackbarDuration.Short,
                )
            if (result == SnackbarResult.ActionPerformed) {
                onUndo()
            }
        }
    }

    fun deleteSelected() {
        if (!multiSelect || selectedIds.isEmpty()) {
            multiSelect = false
            selectedIds.clear()
            return
        }
        val removed =
            entries.withIndex()
                .filter { it.value.id in selectedIds }
                .map { it.index to it.value }
        entries.removeAll { it.id in selectedIds }
        multiSelect = false
        selectedIds.clear()
        if (removed.isEmpty()) return
        dirty = true
        val items = removed.map { it.second }
        val message =
            if (items.size == 1) {
                resources.getString(R.string.removed_x, items.first().name)
            } else {
                resources.getQuantityString(
                    R.plurals.removed_n_items,
                    items.size,
                    items.size,
                )
            }
        showUndoSnackBar(message) {
            removed.sortedBy { it.first }.forEach { (index, item) ->
                entries.add(index.coerceAtMost(entries.size), item)
            }
            dirty = true
        }
    }

    LaunchedEffect(entries.size, multiSelect) {
        if (multiSelect) {
            viewModel.disableToolbarEditButton()
            viewModel.enableToolbarDeleteButton { deleteSelected() }
        } else {
            viewModel.disableToolbarDeleteButton()
            if (entries.isNotEmpty()) {
                viewModel.enableToolbarEditButton {
                    selectedIds.clear()
                    multiSelect = true
                }
            } else {
                viewModel.disableToolbarEditButton()
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (dirty) {
            viewModel.persistSchemaList(entries.map { it.id }.toTypedArray())
            dirty = false
        }
        if (multiSelect) {
            multiSelect = false
            selectedIds.clear()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.disableToolbarEditButton()
            viewModel.disableToolbarDeleteButton()
            if (dirty) {
                viewModel.persistSchemaList(entries.map { it.id }.toTypedArray())
                dirty = false
            }
        }
    }

    BackHandler(enabled = multiSelect) {
        multiSelect = false
        selectedIds.clear()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            // M3: hide the FAB while a snackbar is displayed so transient
            // messages (e.g. Undo) and the FAB never overlap.
            if (
                !loading &&
                available.size > entries.size &&
                snackbarHostState.currentSnackbarData == null
            ) {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sym_add_24),
                        contentDescription = stringResource(R.string.enable_schemata),
                    )
                }
            }
        },
    ) { padding ->
        if (loading) {
            LoadingContent(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            ) {
                itemsIndexed(entries, key = { _, item -> item.id }) { index, item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(
                            topStart = if (index == 0) cardCorner else CornerSize(0.dp),
                            topEnd = if (index == 0) cardCorner else CornerSize(0.dp),
                            bottomStart = if (index == entries.lastIndex) cardCorner else CornerSize(0.dp),
                            bottomEnd = if (index == entries.lastIndex) cardCorner else CornerSize(0.dp),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            val checked = item.id in selectedIds
                            ListItem(
                                leadingContent =
                                if (multiSelect) {
                                    {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = null,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = checked,
                                        enabled = multiSelect,
                                        role = Role.Checkbox,
                                        onValueChange = { isChecked ->
                                            if (isChecked) {
                                                if (item.id !in selectedIds) selectedIds.add(item.id)
                                            } else {
                                                selectedIds.remove(item.id)
                                            }
                                        },
                                    ),
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent,
                                ),
                            ) {
                                Text(item.name)
                            }
                            if (index != entries.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        val source = available.filter { candidate -> entries.none { it.id == candidate.id } }
        AddSchemataDialog(
            entries = source,
            onConfirm = { selected ->
                if (selected.isNotEmpty()) {
                    entries.addAll(selected)
                    dirty = true
                    val message =
                        if (selected.size == 1) {
                            resources.getString(R.string.added_x, selected.first().name)
                        } else {
                            resources.getQuantityString(
                                R.plurals.added_n_items,
                                selected.size,
                                selected.size,
                            )
                        }
                    showUndoSnackBar(message) {
                        val ids = selected.map { it.id }.toSet()
                        entries.removeAll { it.id in ids }
                        dirty = true
                    }
                }
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false },
        )
    }
}

@Composable
private fun AddSchemataDialog(
    entries: List<SchemaItem>,
    onConfirm: (List<SchemaItem>) -> Unit,
    onDismiss: () -> Unit,
) {
    val entryKey = entries.joinToString(",") { it.id }
    var checked by remember(entryKey) { mutableStateOf(BooleanArray(entries.size)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.enable_schemata)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                entries.forEachIndexed { index, schema ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                checked = checked.copyOf().also { it[index] = !it[index] }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked[index],
                            onCheckedChange = null,
                        )
                        Text(
                            text = schema.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(entries.filterIndexed { index, _ -> checked[index] })
                },
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
