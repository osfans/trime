/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.res.Resources
import android.os.Parcelable
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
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
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceAlertDialog
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SingleChoiceDialog
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.ui.preference.rememberPreferenceState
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

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "profile-storage", contentType = "settings-section") {
                ProfileStorageSection(
                    prefs = prefs,
                    onStorageModeClick = { dialog = ProfileDialog.StorageMode },
                    onChangeDataPathClick = { dialog = ProfileDialog.ChangeDataPath },
                )
            }
            item(key = "profile-sync", contentType = "settings-section") {
                ProfileSyncSection(
                    prefs = prefs,
                    resources = resources,
                    onSyncNow = ::syncUserDataNow,
                    onSyncIntervalClick = { dialog = ProfileDialog.SyncInterval },
                )
            }
            item(key = "profile-maintenance", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.maintenance)) {
                    Preference(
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
                    PreferenceDivider()
                    Preference(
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
    }

    loading?.let { LoadingDialog(stringResource(it)) }

    when (val current = dialog) {
        ProfileDialog.StorageMode -> {
            val modes = DataStorageMode.entries
            val storageMode = prefs.dataStorageMode.getValue()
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

        ProfileDialog.ExternalSyncFolderPrompt -> PreferenceAlertDialog(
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

        ProfileDialog.ChangeDataPath -> PreferenceAlertDialog(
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

        ProfileDialog.FallbackToAppStorage -> PreferenceAlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.external_sync_fallback_app_storage)) },
            confirmButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )

        ProfileDialog.SyncInterval -> SyncIntervalDialog(
            initial = prefs.periodicBackgroundSyncInterval.getValue(),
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
private fun ProfileStorageSection(
    prefs: AppPrefs.Profile,
    onStorageModeClick: () -> Unit,
    onChangeDataPathClick: () -> Unit,
) {
    val storageMode by rememberPreferenceState(prefs.dataStorageMode)
    val externalRimeDir by rememberPreferenceState(prefs.externalRimeTreeUri)
    val dataPathSummaryText = remember(externalRimeDir) { dataPathSummary(externalRimeDir) }
    PreferenceSection(title = stringResource(R.string.storage)) {
        Preference(
            title = stringResource(R.string.data_storage_mode),
            summary = stringResource(storageMode.stringRes),
            icon = R.drawable.ic_sym_storage_24,
            showChevron = false,
            onClick = onStorageModeClick,
        )
        PreferenceDivider()
        Preference(
            title = stringResource(R.string.user_data_dir),
            summary = dataPathSummaryText,
            icon = R.drawable.ic_sym_folder_open_24,
            showChevron = false,
            enabled = storageMode == DataStorageMode.EXTERNAL_SYNC,
            onClick = onChangeDataPathClick,
        )
    }
}

@Composable
private fun ProfileSyncSection(
    prefs: AppPrefs.Profile,
    resources: Resources,
    onSyncNow: () -> Unit,
    onSyncIntervalClick: () -> Unit,
) {
    val backgroundSync by rememberPreferenceState(prefs.periodicBackgroundSync)
    val syncInterval by rememberPreferenceState(prefs.periodicBackgroundSyncInterval)
    val lastSyncTime by rememberPreferenceState(prefs.lastBackgroundSyncTime)
    val lastSyncStatus by rememberPreferenceState(prefs.lastBackgroundSyncStatus)
    PreferenceSection(title = stringResource(R.string.synchronization)) {
        Preference(
            title = stringResource(R.string.sync_user_data_immediately),
            icon = R.drawable.ic_sym_sync_24,
            showChevron = false,
            onClick = onSyncNow,
        )
        PreferenceDivider()
        SwitchPreference(
            delegate = prefs.periodicBackgroundSync,
            title = stringResource(R.string.periodic_background_sync),
            summary = backgroundSyncSummary(
                resources = resources,
                enabled = backgroundSync,
                lastSyncTime = lastSyncTime,
                lastSyncStatus = lastSyncStatus,
            ),
            icon = R.drawable.ic_sym_schedule_24,
        )
        PreferenceDivider()
        Preference(
            title = stringResource(R.string.periodic_background_sync_interval),
            summary = syncInterval.toString(),
            icon = R.drawable.ic_sym_timer_24,
            showChevron = false,
            enabled = backgroundSync,
            onClick = onSyncIntervalClick,
        )
    }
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
