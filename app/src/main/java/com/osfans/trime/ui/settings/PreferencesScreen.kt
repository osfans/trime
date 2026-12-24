/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateProvider
import com.osfans.trime.data.prefs.PreferenceDelegateUi
import com.osfans.trime.ui.common.SettingsClickItem
import com.osfans.trime.ui.common.SettingsDivider
import com.osfans.trime.ui.common.SettingsSection
import com.osfans.trime.ui.common.SettingsSwitchItem

private val sectionOrder =
    listOf(
        R.string.section_typing,
        R.string.section_sharing,
        R.string.section_voice_input,
        R.string.section_layout,
        R.string.section_indicators,
        R.string.section_gestures,
        R.string.section_key_hooks,
        R.string.section_sound,
        R.string.section_vibration,
        R.string.section_speech,
        R.string.section_display,
        R.string.section_position,
        R.string.storage,
        R.string.section_capture,
        R.string.section_history,
        R.string.section_suggestions,
        R.string.section_rules,
        R.string.section_appearance,
        R.string.section_system,
        R.string.section_diagnostics,
    )

@Composable
fun PreferencesScreen(
    provider: PreferenceDelegateProvider,
    modifier: Modifier = Modifier,
    onCustomClick: (String) -> Boolean = { false },
    footer: (@Composable () -> Unit)? = null,
) {
    val version = rememberPreferenceVersion(provider)
    var dialog by remember { mutableStateOf<PreferenceDelegateUi<*>?>(null) }
    val sections =
        remember(provider) {
            provider.preferenceDelegatesUi
                .groupBy { it.section }
                .toList()
                .sortedBy { (section, _) ->
                    val index = section?.let(sectionOrder::indexOf) ?: -1
                    if (index >= 0) index else sectionOrder.size
                }
        }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        AppPrefs.defaultInstance().syncToDeviceEncryptedStorage()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        items(sections) { (section, rows) ->
            SettingsSection(
                title = section?.let { stringResource(it) }.orEmpty(),
            ) {
                rows.forEachIndexed { index, ui ->
                    PreferenceRow(
                        provider = provider,
                        ui = ui,
                        version = version,
                        onCustomClick = onCustomClick,
                        onOpenDialog = { dialog = it },
                    )
                    if (index != rows.lastIndex) {
                        SettingsDivider(hasLeadingIcon = rows[index + 1].icon != null)
                    }
                }
            }
        }
        footer?.let {
            item {
                it()
            }
        }
        item {
            androidx.compose.foundation.layout.Spacer(Modifier.heightIn(min = 24.dp))
        }
    }

    dialog?.let { ui ->
        PreferenceDialog(
            ui = ui,
            version = version,
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun PreferenceRow(
    provider: PreferenceDelegateProvider,
    ui: PreferenceDelegateUi<*>,
    version: Int,
    onCustomClick: (String) -> Boolean,
    onOpenDialog: (PreferenceDelegateUi<*>) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val enabled = remember(version, ui) { ui.isEnabled() }
    val title = stringResource(ui.titleRes())
    val summary = remember(version, ui, context, resources) { ui.summary(context, resources) }
    when (ui) {
        is PreferenceDelegateUi.Switch -> {
            SettingsSwitchItem(
                title = title,
                summary = summary,
                checked = remember(version, ui) { ui.delegate.getValue() },
                icon = ui.icon,
                enabled = enabled,
                onCheckedChange = { checked ->
                    ui.setValue(checked)
                },
            )
        }

        is PreferenceDelegateUi.StringLike -> {
            SettingsClickItem(
                title = title,
                summary = summary,
                icon = ui.icon,
                enabled = enabled,
                showChevron = false,
                onClick = {
                    if (!onCustomClick(ui.key)) onOpenDialog(ui)
                },
            )
        }

        is PreferenceDelegateUi.StringList<*>,
        is PreferenceDelegateUi.UniversalStringList,
        is PreferenceDelegateUi.EditText,
        is PreferenceDelegateUi.EditTextInt,
        is PreferenceDelegateUi.SeekBarInt,
        -> {
            SettingsClickItem(
                title = title,
                summary = summary,
                icon = ui.icon,
                enabled = enabled,
                showChevron = false,
                onClick = {
                    if (!onCustomClick(ui.key)) onOpenDialog(ui)
                },
            )
        }
    }
}

@Composable
private fun rememberPreferenceVersion(provider: PreferenceDelegateProvider): Int {
    var version by remember(provider) { mutableIntStateOf(0) }
    val stores = remember(provider) {
        provider.preferenceDelegates.values.map { it.sharedPreferences }.toSet()
    }
    val keys = remember(provider) { provider.preferenceDelegates.keys.toSet() }
    DisposableEffect(provider, stores) {
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key != null && key in keys) version++
            }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        onDispose { stores.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) } }
    }
    return version
}

private fun PreferenceDelegateUi<*>.titleRes(): Int = when (this) {
    is PreferenceDelegateUi.StringLike -> title
    is PreferenceDelegateUi.Switch -> title
    is PreferenceDelegateUi.StringList<*> -> title
    is PreferenceDelegateUi.UniversalStringList -> title
    is PreferenceDelegateUi.EditText -> title
    is PreferenceDelegateUi.EditTextInt -> title
    is PreferenceDelegateUi.SeekBarInt -> title
}

private fun PreferenceDelegateUi<*>.summary(
    context: android.content.Context,
    resources: Resources,
): String? = when (this) {
    is PreferenceDelegateUi.Switch -> summary?.let(resources::getString)

    is PreferenceDelegateUi.StringLike -> summary?.let(resources::getString)

    is PreferenceDelegateUi.StringList<*> -> {
        val index = entryValues.indexOf(delegate.getValue())
        entryLabels.getOrNull(index)?.let(resources::getString)
    }

    is PreferenceDelegateUi.UniversalStringList -> {
        val values = entryValues()
        val index = values.indexOf(delegate.getValue())
        entryLabels(context).getOrNull(index)?.toString()
    }

    is PreferenceDelegateUi.EditText -> delegate.getValue()

    is PreferenceDelegateUi.EditTextInt -> "${delegate.getValue()} $unit".trim()

    is PreferenceDelegateUi.SeekBarInt -> {
        val intValue = delegate.getValue()
        if (defaultLabel != null && intValue == (if (useMinAsDefault) min else delegate.defaultValue)) {
            resources.getString(defaultLabel)
        } else {
            "$intValue $unit".trim()
        }
    }
}
