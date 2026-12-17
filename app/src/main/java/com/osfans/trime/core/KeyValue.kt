/*
 * SPDX-FileCopyrightText: 2015 - 2024 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core

import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.osfans.trime.util.virtualKeyCharacterMap

@JvmInline
value class KeyValue(
    val value: Int,
) {
    val keyCode get() = RimeKeyMapping.valToKeyCode(value)

    override fun toString() = "0x" + value.toString(16).padStart(4, '0')

    companion object {
        private fun isPrintableKeySym(charCode: Int): Boolean = charCode != 0 &&
            // \t and \n have different KeySym values than their char codes
            charCode != '\t'.code &&
            charCode != '\n'.code &&
            // skip Android's private-use characters
            charCode != KeyCharacterMap.HEX_INPUT.code &&
            charCode != KeyCharacterMap.PICKER_DIALOG_INPUT.code

        /** Resolves a (keyCode, metaState) pair, sharing the shift-aware key
         * character map used by [KeyEvent.getUnicodeChar] so upper/lower case
         * and shifted symbols need no second mapping table. */
        fun fromKeyCode(
            code: Int,
            metaState: Int,
        ): KeyValue {
            if (virtualKeyCharacterMap.isPrintingKey(code)) {
                val charCode = virtualKeyCharacterMap.get(code, metaState)
                if (isPrintableKeySym(charCode)) return KeyValue(charCode)
            }
            return KeyValue(RimeKeyMapping.keyCodeToVal(code))
        }

        fun fromKeyEvent(event: KeyEvent): KeyValue {
            // try charCode first, it already accounts for the event's metaState
            if (isPrintableKeySym(event.unicodeChar)) return KeyValue(event.unicodeChar)
            return fromKeyCode(event.keyCode, event.metaState)
        }
    }
}
