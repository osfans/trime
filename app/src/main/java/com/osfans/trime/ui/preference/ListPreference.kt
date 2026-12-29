/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.osfans.trime.R
import com.osfans.trime.data.prefs.PreferenceDelegate

@Composable
fun <T : Any> ListPreference(
    delegate: PreferenceDelegate<T>,
    title: String,
    values: List<T>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    val state = rememberPreferenceState(delegate)
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val selectedIndex = values.indexOf(state.value)
    val selectedLabel = labels.getOrNull(selectedIndex)

    Preference(
        title = title,
        summary = selectedLabel,
        icon = icon,
        enabled = enabled,
        modifier = modifier,
        showChevron = false,
        onClick = { showDialog = true },
    )

    if (showDialog) {
        SingleChoiceDialog(
            title = title,
            entries = labels,
            selectedIndex = selectedIndex,
            emptyMessage = stringResource(R.string.no_options_to_select),
            onSelect = { index ->
                values.getOrNull(index)?.let { value ->
                    state.value = value
                    delegate.setValue(value)
                    showDialog = false
                }
            },
            onDismiss = { showDialog = false },
        )
    }
}
