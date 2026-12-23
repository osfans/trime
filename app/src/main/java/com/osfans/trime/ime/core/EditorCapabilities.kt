/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Editor properties derived from [EditorInfo] that affect how input is handled. */
internal data class EditorCapabilities(
    val isPassword: Boolean,
    val requestsNoPersonalizedLearning: Boolean,
    val isNullInputType: Boolean,
) {
    fun shouldSkipLearning(respectAppRequest: Boolean): Boolean = isPassword || (respectAppRequest && requestsNoPersonalizedLearning)

    companion object {
        fun fromEditorInfo(info: EditorInfo): EditorCapabilities = fromEditorInfo(info.imeOptions, info.inputType)

        fun fromEditorInfo(
            imeOptions: Int,
            inputType: Int,
        ): EditorCapabilities = EditorCapabilities(
            isPassword = isPasswordField(inputType),
            requestsNoPersonalizedLearning = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0,
            isNullInputType = inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_NULL,
        )

        private fun isPasswordField(inputType: Int): Boolean = when (inputType and InputType.TYPE_MASK_CLASS) {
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
}
