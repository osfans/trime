/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodSubtype
import com.osfans.trime.BuildConfig
import com.osfans.trime.ime.core.TrimeInputMethodService
import splitties.systemservices.inputMethodManager
import timber.log.Timber

object InputMethodUtils {
    private val serviceName = TrimeInputMethodService::class.java.name
    private val componentName =
        ComponentName(appContext, TrimeInputMethodService::class.java).flattenToShortString()

    private fun getSecureSettings(name: String) = Settings.Secure.getString(appContext.contentResolver, name)

    fun checkIsTrimeEnabled(): Boolean {
        val enabled = inputMethodManager.enabledInputMethodList.orEmpty()
        Timber.i("List of active IMEs: $enabled")
        return enabled.any {
            it.packageName == BuildConfig.APPLICATION_ID && it.serviceName == serviceName
        }
    }

    fun checkIsTrimeSelected(): Boolean {
        val selectedImeIds = getSecureSettings(Settings.Secure.DEFAULT_INPUT_METHOD) ?: "(none)"
        Timber.i("Selected IME: $selectedImeIds")
        return selectedImeIds == componentName
    }

    fun showImeEnablerActivity(context: Context) = context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))

    fun showImePicker() {
        inputMethodManager.showInputMethodPicker()
    }

    fun voiceInputMethods(): List<Pair<InputMethodInfo, InputMethodSubtype>> = inputMethodManager
        .enabledInputMethodList
        .mapNotNull { info ->
            for (i in 0 until info.subtypeCount) {
                val subType = info.getSubtypeAt(i)
                if (subType.mode.lowercase() == "voice") {
                    return@mapNotNull info to subType
                }
            }
            return@mapNotNull null
        }

    fun firstVoiceInput(): Pair<String, InputMethodSubtype>? = voiceInputMethods()
        .firstNotNullOfOrNull { (info, subType) -> info.id to subType }

    fun switchInputMethod(
        service: TrimeInputMethodService,
        id: String,
        subtype: InputMethodSubtype,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            service.switchInputMethod(id, subtype)
        } else {
            @Suppress("DEPRECATION")
            inputMethodManager
                .setInputMethodAndSubtype(service.window.window!!.attributes.token, id, subtype)
        }
    }
}
