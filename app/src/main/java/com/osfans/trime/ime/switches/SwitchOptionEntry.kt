/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.switches

import androidx.annotation.DrawableRes
import com.osfans.trime.core.RimeApi
import com.osfans.trime.core.RimeSchema

sealed class SwitchOptionEntry(
    val label: String,
    @param:DrawableRes
    val icon: Int,
) {
    class Static(label: String, icon: Int, val type: Type) : SwitchOptionEntry(label, icon) {
        enum class Type {
            SchemaList,
            UpdateConfig,
            Keyboard,
            ThemeList,
            CollapseExpand,
        }
    }

    class Custom(
        val switch: RimeSchema.Switch,
        label: String,
        icon: Int,
    ) : SwitchOptionEntry(label, icon)

    companion object {
        suspend fun fromSwitch(api: RimeApi, it: RimeSchema.Switch): Custom? {
            val labels = it.states
            if (labels.size <= 1) return null
            return if (it.name.isNotEmpty()) {
                if (labels.size != 2) return null
                val (disabledText, enabledText) = labels
                val value = api.getRuntimeOption(it.name)
                val label = if (value) "$enabledText → $disabledText" else "$disabledText → $enabledText"
                Custom(it, label, 0)
            } else {
                val options = it.options
                if (options.size != labels.size) return null
                var index = -1
                for (i in options.indices) {
                    if (api.getRuntimeOption(options[i])) {
                        index = i
                        break
                    }
                }
                val label = labels[if (index >= 0) index else 0]
                Custom(it, label, 0)
            }
        }
    }
}
