/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.osfans.trime.data.prefs.AppPrefs

@Composable
fun PreferenceScreen(content: @Composable () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        AppPrefs.defaultInstance().syncToDeviceEncryptedStorage()
    }
    PreferenceStateHost(content = content)
}
