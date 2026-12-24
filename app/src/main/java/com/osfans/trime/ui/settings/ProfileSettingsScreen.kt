/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Parcelable
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.osfans.trime.R
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.core.data.DataStorageMode
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.ui.common.LoadingDialog
import com.osfans.trime.ui.common.SettingsClickItem
import com.osfans.trime.ui.common.SettingsDivider
import com.osfans.trime.ui.common.SettingsSection
import com.osfans.trime.ui.common.SettingsSwitchItem
import com.osfans.trime.ui.common.SingleChoiceDialog
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.util.ResourceUtils
import com.osfans.trime.util.buildDocumentsProviderIntent
import com.osfans.trime.util.customFormatTimeInDefault
import com.osfans.trime.util.toast
import io.github.whiredplanck.storageaccess.StorageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

@Parcelize
private sealed interface ProfileDialog : Parcelable {
    @Parcelize
    data object StorageMode : ProfileDialog

    @Parcelize
    data object ExternalSyncFolderPrompt : ProfileDialog

    @Parcelize
    data object ChangeDataPath : ProfileDialog

    @Parcelize
    data object FallbackToAppStorage : ProfileDialog

    @Parcelize
    data object SyncInterval : ProfileDialog

    @Parcelize
    data class Reset(val files: List<String>) : ProfileDialog
}

@Composable
fun ProfileSettingsScreen(
    viewModel: MainViewModel,
    storageAccess: StorageAccess,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPrefs.defaultInstance().profile }
    var dialog by rememberSaveable { mutableStateOf<ProfileDialog?>(null) }
    var loading by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingExternalSyncSetup by rememberSaveable { mutableStateOf(false) }

    val version = rememberProfileVersion(prefs)
    val onSyncChange = remember(prefs, viewModel) {
        PreferenceDelegate.OnChangeListener<Any> { _, _ ->
            // MainActivity starts or cancels the work on pause according to the pref.
            viewModel.restartBackgroundSyncWork.value = true
        }
    }
    DisposableEffect(prefs, viewModel, onSyncChange) {
        prefs.periodicBackgroundSync.registerOnChangeListener(onSyncChange)
        prefs.periodicBackgroundSyncInterval.registerOnChangeListener(onSyncChange)
        onDispose {
            prefs.periodicBackgroundSync.unregisterOnChangeListener(onSyncChange)
            prefs.periodicBackgroundSyncInterval.unregisterOnChangeListener(onSyncChange)
        }
    }

    val storageMode = remember(version) { prefs.dataStorageMode.getValue() }
    val externalRimeDir = remember(version) { prefs.externalRimeTreeUri.getValue() }
    val backgroundSync = remember(version) { prefs.periodicBackgroundSync.getValue() }
    val syncInterval = remember(version) { prefs.periodicBackgroundSyncInterval.getValue() }
    val lastSyncTime = remember(version) { prefs.lastBackgroundSyncTime.getValue() }
    val lastSyncStatus = remember(version) { prefs.lastBackgroundSyncStatus.getValue() }
    val dataPathSummaryText = remember(version, externalRimeDir) { dataPathSummary(externalRimeDir) }

    fun cancelExternalSyncSetup() {
        pendingExternalSyncSetup = false
        prefs.dataStorageMode.setValue(DataStorageMode.APP_STORAGE)
    }

    fun pickDataPath() {
        scope.launch {
            val picked = storageAccess.pickDirectory()
            if (picked == null) {
                if (pendingExternalSyncSetup) cancelExternalSyncSetup()
                return@launch
            }
            val externalSyncSetup = pendingExternalSyncSetup
            pendingExternalSyncSetup = false
            loading = R.string.loading
            val result =
                runCatching {
                    withContext(Dispatchers.IO) {
                        UserDataManager.persistTreeUri(picked.uri)
                        check(RimeDaemon.ensureRimeStarted()) {
                            "Rime is not running and cannot be started yet"
                        }
                        viewModel.rime.runOnReady { deploy() }
                    }
                }
            loading = null
            result
                .onSuccess {
                    context.toast(R.string.setup__data_path_imported)
                }.onFailure {
                    if (externalSyncSetup) {
                        cancelExternalSyncSetup()
                        dialog = ProfileDialog.FallbackToAppStorage
                    } else {
                        context.toast(R.string.setup__data_path_import_failed)
                    }
                }
        }
    }

    fun syncUserDataNow() {
        scope.launch {
            loading = R.string.loading
            val result = runCatching { viewModel.rime.runOnReady { syncUserData() } }
            loading = null
            result
                .onSuccess { success ->
                    context.toast(
                        when {
                            !success -> R.string.sync_user_data_failure

                            UserDataManager.useExternalSync() ->
                                R.string.sync_user_data_success_external

                            else -> R.string.sync_user_data_success
                        },
                    )
                }.onFailure { context.toast(R.string.sync_user_data_failure) }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (UserDataManager.useExternalSync() && !UserDataManager.hasExternalAccess()) {
            context.toast(R.string.data_path_permission_revoked)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            SettingsSection(title = stringResource(R.string.storage)) {
                SettingsClickItem(
                    title = stringResource(R.string.data_storage_mode),
                    summary = stringResource(storageMode.stringRes),
                    icon = R.drawable.ic_sym_storage_24,
                    showChevron = false,
                    onClick = { dialog = ProfileDialog.StorageMode },
                )
                SettingsDivider()
                SettingsClickItem(
                    title = stringResource(R.string.user_data_dir),
                    summary = dataPathSummaryText,
                    icon = R.drawable.ic_sym_folder_open_24,
                    showChevron = false,
                    enabled = storageMode == DataStorageMode.EXTERNAL_SYNC,
                    onClick = { dialog = ProfileDialog.ChangeDataPath },
                )
            }
        }
        item {
            SettingsSection(title = stringResource(R.string.synchronization)) {
                SettingsClickItem(
                    title = stringResource(R.string.sync_user_data_immediately),
                    icon = R.drawable.ic_sym_sync_24,
                    showChevron = false,
                    onClick = ::syncUserDataNow,
                )
                SettingsDivider()
                SettingsSwitchItem(
                    title = stringResource(R.string.periodic_background_sync),
                    summary = backgroundSyncSummary(
                        resources = resources,
                        enabled = backgroundSync,
                        lastSyncTime = lastSyncTime,
                        lastSyncStatus = lastSyncStatus,
                    ),
                    icon = R.drawable.ic_sym_schedule_24,
                    checked = backgroundSync,
                    onCheckedChange = { prefs.periodicBackgroundSync.setValue(it) },
                )
                SettingsDivider()
                SettingsClickItem(
                    title = stringResource(R.string.periodic_background_sync_interval),
                    summary = syncInterval.toString(),
                    icon = R.drawable.ic_sym_timer_24,
                    showChevron = false,
                    enabled = backgroundSync,
                    onClick = { dialog = ProfileDialog.SyncInterval },
                )
            }
        }
        item {
            SettingsSection(title = stringResource(R.string.maintenance)) {
                SettingsClickItem(
                    title = stringResource(R.string.browse_app_data_dir),
                    summary = DataManager.userDataDir.absolutePath,
                    icon = R.drawable.ic_sym_folder_24,
                    showChevron = false,
                    onClick = {
                        runCatching {
                            context.startActivity(buildDocumentsProviderIntent())
                        }.onFailure {
                            context.toast(R.string.browse_app_data_dir_failed)
                        }
                    },
                )
                SettingsDivider()
                SettingsClickItem(
                    title = stringResource(R.string.reset),
                    summary = stringResource(R.string.reset_hint),
                    icon = R.drawable.ic_sym_settings_backup_restore_24,
                    showChevron = false,
                    onClick = {
                        val files = context.assets.list("shared")
                        if (files != null) dialog = ProfileDialog.Reset(files.toList())
                    },
                )
            }
        }
    }

    loading?.let { LoadingDialog(stringResource(it)) }

    when (val current = dialog) {
        ProfileDialog.StorageMode -> {
            val modes = DataStorageMode.entries
            SingleChoiceDialog(
                title = stringResource(R.string.data_storage_mode),
                entries = modes.map { stringResource(it.stringRes) },
                selectedIndex = modes.indexOf(storageMode),
                emptyMessage = stringResource(R.string.no_options_to_select),
                onSelect = { index ->
                    val mode = modes[index]
                    val oldMode = prefs.dataStorageMode.getValue()
                    prefs.dataStorageMode.setValue(mode)
                    dialog = null
                    if (
                        oldMode == DataStorageMode.APP_STORAGE &&
                        mode == DataStorageMode.EXTERNAL_SYNC &&
                        !UserDataManager.hasExternalAccess()
                    ) {
                        dialog = ProfileDialog.ExternalSyncFolderPrompt
                    }
                },
                onDismiss = { dialog = null },
            )
        }

        ProfileDialog.ExternalSyncFolderPrompt -> AlertDialog(
            onDismissRequest = {
                dialog = null
                cancelExternalSyncSetup()
            },
            title = { Text(stringResource(R.string.data_storage_mode)) },
            text = { Text(stringResource(R.string.external_sync_select_folder_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        pendingExternalSyncSetup = true
                        pickDataPath()
                    },
                ) {
                    Text(stringResource(R.string.setup__select_data_path))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        cancelExternalSyncSetup()
                    },
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )

        ProfileDialog.ChangeDataPath -> AlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.select_another_directory_to_sync)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        pickDataPath()
                    },
                ) {
                    Text(stringResource(R.string.select_another_directory))
                }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )

        ProfileDialog.FallbackToAppStorage -> AlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.external_sync_fallback_app_storage)) },
            confirmButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )

        ProfileDialog.SyncInterval -> SyncIntervalDialog(
            initial = syncInterval,
            onConfirm = { interval ->
                prefs.periodicBackgroundSyncInterval.setValue(interval)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        is ProfileDialog.Reset -> ResetDialog(
            files = current.files,
            onConfirm = { files ->
                val selected = current.files.filterIndexed { index, _ -> files[index] }
                dialog = null
                scope.launch {
                    loading = R.string.loading
                    val success =
                        withContext(Dispatchers.IO) {
                            selected.fold(true) { acc, asset ->
                                val destPath =
                                    DataManager.sharedDataDir.resolve(asset).absolutePath
                                ResourceUtils
                                    .copyFile("shared/$asset", destPath)
                                    .fold({ acc and true }, { acc and false })
                            }
                        }
                    loading = null
                    context.toast(if (success) R.string.reset_success else R.string.reset_failure)
                }
            },
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

@Composable
private fun SyncIntervalDialog(
    initial: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed >= 15
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.periodic_background_sync_interval)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.isEmpty() || input.toIntOrNull() != null) text = input
                },
                singleLine = true,
                isError = !valid,
                supportingText = {
                    if (!valid) Text(stringResource(R.string.sync_interval_minimum))
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { parsed?.let(onConfirm) },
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

@Composable
private fun ResetDialog(
    files: List<String>,
    onConfirm: (BooleanArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var checked by remember(files) { mutableStateOf(BooleanArray(files.size)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reset)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                files.forEachIndexed { index, file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = checked[index],
                                role = Role.Checkbox,
                                onClick = {
                                    checked =
                                        checked.copyOf().also { it[index] = !it[index] }
                                },
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked[index],
                            onCheckedChange = null,
                        )
                        Text(
                            text = file,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = checked.any { it },
                onClick = {
                    val selected = checked.copyOf()
                    onConfirm(selected)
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

private fun backgroundSyncSummary(
    resources: Resources,
    enabled: Boolean,
    lastSyncTime: Long,
    lastSyncStatus: Boolean,
): String? {
    if (!enabled) return null
    val lastTime =
        if (lastSyncTime != 0L) {
            customFormatTimeInDefault("yyyy-MM-dd HH:mm", lastSyncTime)
        } else {
            "N/A"
        }
    val lastStatus =
        if (lastSyncTime != 0L) {
            resources.getString(if (lastSyncStatus) R.string.success else R.string.failure)
        } else {
            "N/A"
        }
    return resources.getString(R.string.periodic_background_sync_status, lastTime, lastStatus)
}

private fun dataPathSummary(uriString: String): String? {
    if (uriString.isEmpty()) return null
    return runCatching {
        val docId = DocumentsContract.getTreeDocumentId(uriString.toUri())
        val path =
            if (docId.contains(':')) {
                val (volume, rel) = docId.split(':', limit = 2)
                when (volume) {
                    "raw" -> rel
                    "primary" -> "/$rel"
                    else -> "/storage/$volume/$rel"
                }
            } else {
                docId
            }
        path.removePrefix("/storage/emulated/0")
    }.getOrNull()
}

@Composable
private fun rememberProfileVersion(prefs: AppPrefs.Profile): Int {
    var version by remember(prefs) { mutableIntStateOf(0) }
    val shared =
        remember(prefs) { prefs.preferenceDelegates.values.firstOrNull()?.sharedPreferences }
    val keys = remember(prefs) { prefs.preferenceDelegates.keys.toSet() }
    DisposableEffect(prefs, shared) {
        if (shared == null) return@DisposableEffect onDispose {}
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key != null && key in keys) version++
            }
        shared.registerOnSharedPreferenceChangeListener(listener)
        onDispose { shared.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return version
}
