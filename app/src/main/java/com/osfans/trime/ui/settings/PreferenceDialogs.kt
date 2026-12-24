/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.prefs.PreferenceDelegateUi
import com.osfans.trime.ui.common.SingleChoiceDialog
import kotlin.math.roundToInt

@Composable
internal fun PreferenceDialog(
    ui: PreferenceDelegateUi<*>,
    version: Int,
    onDismiss: () -> Unit,
) {
    when (ui) {
        is PreferenceDelegateUi.StringList<*> -> {
            val selectedIndex = ui.entryValues.indexOf(ui.delegate.getValue())
            SingleChoiceDialog(
                title = stringResource(ui.title),
                entries = ui.entryLabels.map { stringResource(it) },
                selectedIndex = selectedIndex,
                emptyMessage = stringResource(R.string.no_options_to_select),
                onSelect = { index ->
                    ui.setSelectedIndex(index)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        is PreferenceDelegateUi.UniversalStringList -> {
            val context = LocalContext.current
            val values = remember(version, ui) { ui.entryValues() }
            val labels = remember(version, ui, context) { ui.entryLabels(context) }
            SingleChoiceDialog(
                title = stringResource(ui.title),
                entries = labels.map { it.toString() },
                selectedIndex = values.indexOf(ui.delegate.getValue()),
                emptyMessage = stringResource(R.string.no_options_to_select),
                onSelect = { index ->
                    ui.setValue(values[index])
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        is PreferenceDelegateUi.EditText -> TextValueDialog(
            title = stringResource(ui.title),
            initial = ui.delegate.getValue(),
            message = ui.message?.let { stringResource(it) },
            onConfirm = {
                ui.setValue(it)
                onDismiss()
            },
            onDismiss = onDismiss,
        )

        is PreferenceDelegateUi.EditTextInt -> IntValueDialog(
            title = stringResource(ui.title),
            initial = ui.delegate.getValue(),
            min = ui.min,
            max = ui.max,
            unit = ui.unit,
            onConfirm = {
                ui.setValue(it)
                onDismiss()
            },
            onDismiss = onDismiss,
        )

        is PreferenceDelegateUi.SeekBarInt -> SliderValueDialog(
            title = stringResource(ui.title),
            initial = ui.delegate.getValue(),
            min = ui.min,
            max = ui.max,
            step = ui.step,
            unit = ui.unit,
            defaultValue = ui.delegate.defaultValue,
            defaultLabel = ui.defaultLabel?.let { stringResource(it) },
            useMinAsDefault = ui.useMinAsDefault,
            onConfirm = {
                ui.setValue(it)
                onDismiss()
            },
            onDefault = {
                ui.setValue(ui.delegate.defaultValue)
                onDismiss()
            },
            onDismiss = onDismiss,
        )

        is PreferenceDelegateUi.StringLike -> TextValueDialog(
            title = stringResource(ui.title),
            initial = ui.delegate.getValue(),
            message = null,
            onConfirm = {
                ui.setValue(it)
                onDismiss()
            },
            onDismiss = onDismiss,
        )

        is PreferenceDelegateUi.Switch -> Unit
    }
}

@Composable
private fun TextValueDialog(
    title: String,
    initial: String,
    message: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                message?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) {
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
private fun IntValueDialog(
    title: String,
    initial: Int,
    min: Int,
    max: Int,
    unit: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in min..max
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.isEmpty() || input == "-" || input.toIntOrNull() != null) text = input
                },
                singleLine = true,
                isError = !valid,
                suffix = unit.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                supportingText = {
                    if (!valid) Text(stringResource(R.string.value_out_of_range, min, max))
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { parsed?.let { onConfirm(it.coerceIn(min, max)) } },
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
private fun SliderValueDialog(
    title: String,
    initial: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    defaultValue: Int,
    defaultLabel: String?,
    useMinAsDefault: Boolean,
    onConfirm: (Int) -> Unit,
    onDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    val safeStep = step.coerceAtLeast(1)
    val intervals = ((max.toLong() - min.toLong()) / safeStep).coerceAtLeast(0L)
    val sliderSteps = (intervals - 1).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    val sliderState = rememberSliderState(
        value = initial.toFloat(),
        steps = sliderSteps,
        trackRange = min.toFloat()..max.toFloat(),
    )
    val snapped = (min + (((sliderState.value - min) / safeStep).roundToInt() * safeStep)).coerceIn(min, max)
    val text =
        if (defaultLabel != null && snapped == (if (useMinAsDefault) min else defaultValue)) {
            defaultLabel
        } else {
            "$snapped $unit".trim()
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Slider(
                    state = sliderState,
                    onValueChange = { sliderState.value = it },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(snapped) }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = onDefault) {
                    Text(stringResource(R.string.default_))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        },
    )
}
