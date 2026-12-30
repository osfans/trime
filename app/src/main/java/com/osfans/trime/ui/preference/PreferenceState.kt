/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.osfans.trime.data.prefs.PreferenceDelegate

private class PreferenceStateStore {
    private val states = mutableMapOf<PreferenceDelegate<*>, MutableState<*>>()
    private val listeners = mutableMapOf<PreferenceDelegate<*>, PreferenceDelegate.OnChangeListener<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> state(delegate: PreferenceDelegate<T>): MutableState<T> = states.getOrPut(delegate) { mutableStateOf(delegate.getValue()) } as MutableState<T>

    fun <T : Any> observe(delegate: PreferenceDelegate<T>) {
        if (listeners.containsKey(delegate)) return
        val state = state(delegate)
        val listener = PreferenceDelegate.OnChangeListener<T> { _, value -> state.value = value }
        delegate.registerOnChangeListener(listener)
        listeners[delegate] = listener
        // Catch writes between initial state creation and listener registration.
        state.value = delegate.getValue()
    }

    fun dispose() {
        listeners.forEach { (delegate, listener) ->
            @Suppress("UNCHECKED_CAST")
            delegate.unregisterOnChangeListener(
                listener as PreferenceDelegate.OnChangeListener<Any>,
            )
        }
        listeners.clear()
        states.clear()
    }
}

private val LocalPreferenceStateStore = staticCompositionLocalOf<PreferenceStateStore?> { null }

@Composable
internal fun PreferenceStateHost(content: @Composable () -> Unit) {
    val store = remember { PreferenceStateStore() }
    DisposableEffect(store) {
        onDispose { store.dispose() }
    }
    CompositionLocalProvider(LocalPreferenceStateStore provides store, content = content)
}

/**
 * Observes a single [PreferenceDelegate] in Compose.
 *
 * Inside [PreferenceScreen] all rows share one store, so each delegate gets a
 * single listener and state instance for the lifetime of the screen. The
 * listener is kept strongly in the store so [PreferenceDelegate]'s weak set
 * cannot lose it to garbage collection.
 */
@Composable
fun <T : Any> rememberPreferenceState(delegate: PreferenceDelegate<T>): MutableState<T> {
    val store = LocalPreferenceStateStore.current
    if (store != null) {
        val state = remember(delegate, store) { store.state(delegate) }
        DisposableEffect(store, delegate) {
            store.observe(delegate)
            onDispose {}
        }
        return state
    }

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
