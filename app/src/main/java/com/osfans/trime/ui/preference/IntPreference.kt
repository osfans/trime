/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.osfans.trime.data.prefs.PreferenceDelegate

@Composable
fun IntPreference(
    delegate: PreferenceDelegate<Int>,
    title: String,
    modifier: Modifier = Modifier,
    min: Int = 0,
    max: Int = Int.MAX_VALUE,
    unit: String = "",
    step: Int = 1,
    @StringRes defaultLabel: Int? = null,
    useMinAsDefault: Boolean = false,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    val state = rememberPreferenceState(delegate)
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val safeStep = step.coerceAtLeast(1)
    val intervals = ((max.toLong() - min.toLong()) / safeStep.toLong()).coerceAtLeast(0L)
    val useSlider = intervals < 256L
    val value = state.value
    val summary =
        if (
            useSlider &&
            defaultLabel != null &&
            value == (if (useMinAsDefault) min else delegate.defaultValue)
        ) {
            stringResource(defaultLabel)
        } else {
            "$value $unit".trim()
        }

    Preference(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        modifier = modifier,
        showChevron = false,
        onClick = { showDialog = true },
    )

    if (showDialog) {
        if (useSlider) {
            SliderValueDialog(
                title = title,
                initial = value,
                min = min,
                max = max,
                step = safeStep,
                unit = unit,
                defaultValue = delegate.defaultValue,
                defaultLabel = defaultLabel?.let { stringResource(it) },
                useMinAsDefault = useMinAsDefault,
                onConfirm = { newValue ->
                    state.value = newValue
                    delegate.setValue(newValue)
                    showDialog = false
                },
                onDefault = {
                    val defaultValue = delegate.defaultValue
                    state.value = defaultValue
                    delegate.setValue(defaultValue)
                    showDialog = false
                },
                onDismiss = { showDialog = false },
            )
        } else {
            IntValueDialog(
                title = title,
                initial = value,
                min = min,
                max = max,
                unit = unit,
                onConfirm = { newValue ->
                    state.value = newValue
                    delegate.setValue(newValue)
                    showDialog = false
                },
                onDismiss = { showDialog = false },
            )
        }
    }
}
