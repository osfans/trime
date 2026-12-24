// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.daemon.RimeDaemon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel : ViewModel() {
    val rime = RimeDaemon.connect(javaClass.name)

    val restartBackgroundSyncWork = MutableStateFlow(false)

    private val _toolbarEditButtonVisible = MutableStateFlow(false)
    val toolbarEditButtonVisible: StateFlow<Boolean> = _toolbarEditButtonVisible.asStateFlow()

    private val _toolbarEditButtonOnClickListener = MutableStateFlow<(() -> Unit)?>(null)
    val toolbarEditButtonOnClickListener: StateFlow<(() -> Unit)?> =
        _toolbarEditButtonOnClickListener.asStateFlow()

    private val _toolbarDeleteButtonOnClickListener = MutableStateFlow<(() -> Unit)?>(null)
    val toolbarDeleteButtonOnClickListener: StateFlow<(() -> Unit)?> =
        _toolbarDeleteButtonOnClickListener.asStateFlow()

    fun enableToolbarEditButton(
        visible: Boolean = true,
        onClick: () -> Unit,
    ) {
        _toolbarEditButtonOnClickListener.value = onClick
        _toolbarEditButtonVisible.value = visible
    }

    fun disableToolbarEditButton() {
        _toolbarEditButtonOnClickListener.value = null
        _toolbarEditButtonVisible.value = false
    }

    fun enableToolbarDeleteButton(onClick: () -> Unit) {
        _toolbarDeleteButtonOnClickListener.value = onClick
    }

    fun disableToolbarDeleteButton() {
        _toolbarDeleteButtonOnClickListener.value = null
    }

    fun persistSchemaList(schemaIds: Array<String>) {
        viewModelScope.launch {
            rime.runOnReady {
                setEnabledSchemata(schemaIds)
                deploy()
                UserDataManager.sync()
            }
        }
    }

    override fun onCleared() {
        RimeDaemon.disconnect(javaClass.name)
    }
}
