/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.osfans.trime.data.prefs.PreferenceDelegate

@Composable
fun SwitchPreference(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    PreferenceRow(
        title = title,
        summary = summary,
        summaryMaxLines = LocalPreferenceTheme.current.summaryMaxLines,
        icon = icon,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        },
    )
}

@Composable
fun SwitchPreference(
    delegate: PreferenceDelegate<Boolean>,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    val state = rememberPreferenceState(delegate)
    SwitchPreference(
        title = title,
        checked = state.value,
        onCheckedChange = { value ->
            state.value = value
            delegate.setValue(value)
        },
        modifier = modifier,
        summary = summary,
        icon = icon,
        enabled = enabled,
    )
}
