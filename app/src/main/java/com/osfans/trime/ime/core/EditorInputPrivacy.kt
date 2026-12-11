/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.text.InputType
import android.view.inputmethod.EditorInfo

internal object EditorInputPrivacy {
    fun isPrivateInput(
        imeOptions: Int,
        inputType: Int,
        respectAppRequest: Boolean,
    ): Boolean = isPasswordField(inputType) ||
        (respectAppRequest && imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)

    fun isPasswordField(inputType: Int): Boolean = when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT ->
            when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                -> true

                else -> false
            }

        InputType.TYPE_CLASS_NUMBER ->
            inputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_NUMBER_VARIATION_PASSWORD

        else -> false
    }
}
