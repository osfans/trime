/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private const val NO_LEARNING = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

private fun text(variation: Int = 0): Int = InputType.TYPE_CLASS_TEXT or variation

private fun number(variation: Int): Int = InputType.TYPE_CLASS_NUMBER or variation

class EditorCapabilitiesTest :
    StringSpec({
        "extracts capabilities from editor info" {
            val ordinary = EditorCapabilities.fromEditorInfo(0, text())
            ordinary.isPassword shouldBe false
            ordinary.requestsNoPersonalizedLearning shouldBe false

            val private = EditorCapabilities.fromEditorInfo(NO_LEARNING, text(InputType.TYPE_TEXT_VARIATION_PASSWORD))
            private.isPassword shouldBe true
            private.requestsNoPersonalizedLearning shouldBe true
        }

        "honors the app request when it is respected" {
            EditorCapabilities.fromEditorInfo(NO_LEARNING, text()).shouldSkipLearning(true) shouldBe true
        }

        "ignores the app request when the preference is off" {
            EditorCapabilities.fromEditorInfo(NO_LEARNING, text()).shouldSkipLearning(false) shouldBe false
        }

        "an ordinary field is not private" {
            EditorCapabilities.fromEditorInfo(0, text()).shouldSkipLearning(true) shouldBe false
            EditorCapabilities.fromEditorInfo(0, InputType.TYPE_NULL).shouldSkipLearning(true) shouldBe false
        }

        "password fields are private even when the preference is off" {
            EditorCapabilities.fromEditorInfo(0, text(InputType.TYPE_TEXT_VARIATION_PASSWORD))
                .shouldSkipLearning(false) shouldBe true
            EditorCapabilities.fromEditorInfo(0, text(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
                .shouldSkipLearning(false) shouldBe true
            EditorCapabilities.fromEditorInfo(0, text(InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
                .shouldSkipLearning(false) shouldBe true
            EditorCapabilities.fromEditorInfo(0, number(InputType.TYPE_NUMBER_VARIATION_PASSWORD))
                .shouldSkipLearning(false) shouldBe true
        }

        "email fields are not private" {
            EditorCapabilities.fromEditorInfo(0, text(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
                .shouldSkipLearning(true) shouldBe false
            EditorCapabilities.fromEditorInfo(0, text(InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
                .shouldSkipLearning(true) shouldBe false
        }
    })
