/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.osfans.trime.data.prefs.PreferenceDelegate

/**
 * Observes a single [PreferenceDelegate] in Compose.
 *
 * The listener is kept in composition state so the weak listener set of
 * [PreferenceDelegate] cannot lose it to garbage collection.
 */
@Composable
fun <T : Any> rememberPreferenceState(delegate: PreferenceDelegate<T>): MutableState<T> {
    val state = remember(delegate) { mutableStateOf(delegate.getValue()) }
    val listener = remember(delegate) {
        PreferenceDelegate.OnChangeListener<T> { _, value -> state.value = value }
    }
    DisposableEffect(delegate, listener) {
        delegate.registerOnChangeListener(listener)
        // Catch writes that happened between initial composition and listener registration.
        state.value = delegate.getValue()
        onDispose { delegate.unregisterOnChangeListener(listener) }
    }
    return state
}
