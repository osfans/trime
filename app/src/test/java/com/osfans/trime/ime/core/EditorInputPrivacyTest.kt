/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private const val NO_LEARNING = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

private fun text(variation: Int = 0): Int = InputType.TYPE_CLASS_TEXT or variation

private fun number(variation: Int): Int = InputType.TYPE_CLASS_NUMBER or variation

class EditorInputPrivacyTest :
    StringSpec({
        "honors the app request when it is respected" {
            EditorInputPrivacy.isPrivateInput(NO_LEARNING, text(), true) shouldBe true
        }

        "ignores the app request when the preference is off" {
            EditorInputPrivacy.isPrivateInput(NO_LEARNING, text(), false) shouldBe false
        }

        "an ordinary field is not private" {
            EditorInputPrivacy.isPrivateInput(0, text(), true) shouldBe false
            EditorInputPrivacy.isPrivateInput(0, InputType.TYPE_NULL, true) shouldBe false
        }

        "password fields are private even when the preference is off" {
            EditorInputPrivacy.isPrivateInput(0, text(InputType.TYPE_TEXT_VARIATION_PASSWORD), false) shouldBe true
            EditorInputPrivacy.isPrivateInput(0, text(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD), false) shouldBe true
            EditorInputPrivacy.isPrivateInput(0, text(InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD), false) shouldBe true
            EditorInputPrivacy.isPrivateInput(0, number(InputType.TYPE_NUMBER_VARIATION_PASSWORD), false) shouldBe true
        }

        "email fields are not private" {
            EditorInputPrivacy.isPrivateInput(0, text(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS), true) shouldBe false
            EditorInputPrivacy.isPrivateInput(0, text(InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS), true) shouldBe false
        }
    })
