/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import kotlin.math.roundToInt

@Composable
internal fun SliderValueDialog(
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

    PreferenceAlertDialog(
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
            Row {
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
