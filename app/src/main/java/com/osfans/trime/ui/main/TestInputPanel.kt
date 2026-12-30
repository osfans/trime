/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.osfans.trime.R

data class TestInputOption(
    @StringRes val label: Int,
    @StringRes val hint: Int,
    @DrawableRes val icon: Int,
    val keyboardType: KeyboardType,
    val isPassword: Boolean = false,
)

val TestInputOptions = listOf(
    TestInputOption(
        label = R.string.text,
        hint = R.string.type_text,
        icon = R.drawable.ic_sym_text_fields_24,
        keyboardType = KeyboardType.Text,
    ),
    TestInputOption(
        label = R.string.number,
        hint = R.string.type_number,
        icon = R.drawable.ic_sym_numbers_24,
        keyboardType = KeyboardType.Number,
    ),
    TestInputOption(
        label = R.string.password,
        hint = R.string.type_password,
        icon = R.drawable.ic_sym_lock_24,
        keyboardType = KeyboardType.Password,
        isPassword = true,
    ),
)

@Composable
fun TestInputPanel(
    selectedOption: Int,
    onSelectOption: (Int) -> Unit,
    onDismiss: () -> Unit,
    sheetSettled: Boolean,
    modifier: Modifier = Modifier,
) {
    val option = TestInputOptions[selectedOption.coerceIn(TestInputOptions.indices)]
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    // Keep one TextFieldState across the plain and secure fields so switching
    // input options preserves the typed text without deprecated transformations.
    val textFieldState = rememberSaveable(stateSaver = TextFieldState.Saver) {
        mutableStateOf(TextFieldState())
    }.value
    val hasText by remember(textFieldState) {
        derivedStateOf { textFieldState.text.isNotEmpty() }
    }

    fun dismiss() {
        keyboardController?.hide()
        onDismiss()
    }

    // Wait for the modal sheet's show animation to settle before focusing and
    // opening the IME, otherwise the IME-driven anchor updates race with the
    // sheet animation and leave the panel offset behind the keyboard.
    // Switching between the plain and secure fields recreates the focus target,
    // so restore focus and keep the IME visible on mode changes.
    LaunchedEffect(option.isPassword, sheetSettled) {
        if (!sheetSettled) return@LaunchedEffect
        focusRequester.requestFocus()
        withFrameNanos { }
        keyboardController?.show()
    }

    DisposableEffect(Unit) {
        onDispose { keyboardController?.hide() }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_sym_input_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.test_input),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                IconButton(onClick = ::dismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sym_close_24),
                        contentDescription = stringResource(R.string.cancel),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TestInputOptions.forEachIndexed { index, item ->
                    FilterChip(
                        selected = index == selectedOption,
                        onClick = { onSelectOption(index) },
                        label = { Text(stringResource(item.label)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(item.icon),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                }
            }

            val fieldModifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .focusRequester(focusRequester)
            val trailingIcon: (@Composable () -> Unit)? =
                if (hasText) {
                    {
                        IconButton(onClick = { textFieldState.clearText() }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_sym_close_24),
                                contentDescription = stringResource(R.string.clear),
                            )
                        }
                    }
                } else {
                    null
                }
            val placeholder: @Composable () -> Unit = { Text(stringResource(option.hint)) }
            val leadingIcon: @Composable () -> Unit = {
                Icon(
                    painter = painterResource(option.icon),
                    contentDescription = null,
                )
            }

            if (option.isPassword) {
                OutlinedSecureTextField(
                    state = textFieldState,
                    modifier = fieldModifier,
                    placeholder = placeholder,
                    leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon,
                )
            } else {
                OutlinedTextField(
                    state = textFieldState,
                    modifier = fieldModifier,
                    placeholder = placeholder,
                    leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon,
                    keyboardOptions = KeyboardOptions(keyboardType = option.keyboardType),
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
            }
        }
    }
}
