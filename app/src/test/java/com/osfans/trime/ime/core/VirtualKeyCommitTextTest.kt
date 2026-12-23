/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.osfans.trime.core.KeyModifier
import com.osfans.trime.core.KeyModifiers
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class VirtualKeyCommitTextTest :
    StringSpec({
        val noLookup: (Int, Int) -> Int = { _, _ ->
            throw AssertionError("unicodeLookup should not be called")
        }

        "plain printable ASCII characters and space commit directly" {
            resolveVirtualKeyCommitText('a'.code, KeyEvent.KEYCODE_A, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe "a"
            resolveVirtualKeyCommitText('5'.code, KeyEvent.KEYCODE_5, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe "5"
            resolveVirtualKeyCommitText('.'.code, KeyEvent.KEYCODE_PERIOD, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe "."
            resolveVirtualKeyCommitText(' '.code, KeyEvent.KEYCODE_SPACE, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe " "
        }

        "uppercase ASCII letters with Shift commit directly without map lookup" {
            resolveVirtualKeyCommitText(
                'A'.code,
                KeyEvent.KEYCODE_A,
                KeyModifiers(KeyModifier.Shift),
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
                unicodeLookup = noLookup,
            ) shouldBe "A"
            resolveVirtualKeyCommitText(
                'Z'.code,
                KeyEvent.KEYCODE_Z,
                KeyModifiers(KeyModifier.Shift),
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
                unicodeLookup = noLookup,
            ) shouldBe "Z"
        }

        "Shift, CapsLock, and NumLock combinations resolve via unicodeLookup" {
            val shift = KeyModifiers(KeyModifier.Shift)
            val caps = KeyModifiers(KeyModifier.Lock)
            val numLock = KeyModifiers(KeyModifier.Mod2)

            resolveVirtualKeyCommitText('1'.code, KeyEvent.KEYCODE_1, shift, shift.metaState) { code, meta ->
                code shouldBe KeyEvent.KEYCODE_1
                meta shouldBe shift.metaState
                '!'.code
            } shouldBe "!"

            resolveVirtualKeyCommitText('a'.code, KeyEvent.KEYCODE_A, caps, caps.metaState) { code, meta ->
                code shouldBe KeyEvent.KEYCODE_A
                meta shouldBe caps.metaState
                'A'.code
            } shouldBe "A"

            resolveVirtualKeyCommitText(' '.code, KeyEvent.KEYCODE_SPACE, shift, shift.metaState) { code, meta ->
                code shouldBe KeyEvent.KEYCODE_SPACE
                meta shouldBe shift.metaState
                ' '.code
            } shouldBe " "

            resolveVirtualKeyCommitText(0xFFB0, KeyEvent.KEYCODE_NUMPAD_0, numLock, numLock.metaState) { code, meta ->
                code shouldBe KeyEvent.KEYCODE_NUMPAD_0
                meta shouldBe numLock.metaState
                '0'.code
            } shouldBe "0"
        }

        "combining accents, private-use chars, and control chars return null" {
            val shift = KeyModifiers(KeyModifier.Shift)
            val invalidValues =
                listOf(
                    KeyCharacterMap.COMBINING_ACCENT or '^'.code,
                    KeyCharacterMap.HEX_INPUT.code,
                    KeyCharacterMap.PICKER_DIALOG_INPUT.code,
                    '\t'.code,
                    0x7F,
                    0x85,
                    0,
                )
            for (mapped in invalidValues) {
                resolveVirtualKeyCommitText('6'.code, KeyEvent.KEYCODE_6, shift, shift.metaState) { _, _ -> mapped } shouldBe null
            }
        }

        "Ctrl, Alt, and Meta shortcuts always return null" {
            val ctrl = KeyModifiers(KeyModifier.Control)
            val alt = KeyModifiers(KeyModifier.Alt)
            val meta = KeyModifiers(KeyModifier.Meta)

            resolveVirtualKeyCommitText('c'.code, KeyEvent.KEYCODE_C, ctrl, ctrl.metaState, unicodeLookup = noLookup) shouldBe null
            resolveVirtualKeyCommitText('a'.code, KeyEvent.KEYCODE_A, alt, alt.metaState, unicodeLookup = noLookup) shouldBe null
            resolveVirtualKeyCommitText(' '.code, KeyEvent.KEYCODE_SPACE, meta, meta.metaState, unicodeLookup = noLookup) shouldBe null
        }

        "non-printable control and navigation keys return null" {
            val shift = KeyModifiers(KeyModifier.Shift)
            val caps = KeyModifiers(KeyModifier.Lock)
            resolveVirtualKeyCommitText(0xFF08, KeyEvent.KEYCODE_DEL, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe null
            resolveVirtualKeyCommitText(0xFF1B, KeyEvent.KEYCODE_ESCAPE, KeyModifiers.Empty, 0, unicodeLookup = noLookup) shouldBe null
            resolveVirtualKeyCommitText(0xFF51, KeyEvent.KEYCODE_DPAD_LEFT, shift, shift.metaState) { _, _ -> 0 } shouldBe null
            resolveVirtualKeyCommitText(0xFFFF, KeyEvent.KEYCODE_FORWARD_DEL, shift, shift.metaState) { _, _ -> 0x7F } shouldBe null
            resolveVirtualKeyCommitText(0xFFFF, KeyEvent.KEYCODE_FORWARD_DEL, caps, caps.metaState) { _, _ -> 0x7F } shouldBe null
        }

        "TYPE_NULL editors always return null without map lookup" {
            val shift = KeyModifiers(KeyModifier.Shift)
            resolveVirtualKeyCommitText('a'.code, KeyEvent.KEYCODE_A, KeyModifiers.Empty, 0, InputType.TYPE_NULL, noLookup) shouldBe null
            resolveVirtualKeyCommitText('5'.code, KeyEvent.KEYCODE_5, KeyModifiers.Empty, 0, InputType.TYPE_NULL, noLookup) shouldBe null
            resolveVirtualKeyCommitText(' '.code, KeyEvent.KEYCODE_SPACE, KeyModifiers.Empty, 0, InputType.TYPE_NULL, noLookup) shouldBe null
            resolveVirtualKeyCommitText('A'.code, KeyEvent.KEYCODE_A, shift, shift.metaState, InputType.TYPE_NULL, noLookup) shouldBe null
            resolveVirtualKeyCommitText('1'.code, KeyEvent.KEYCODE_1, shift, shift.metaState, InputType.TYPE_NULL, noLookup) shouldBe null
        }

        "non-null input classes continue to commit printable text" {
            val inputTypes =
                listOf(
                    InputType.TYPE_CLASS_TEXT,
                    InputType.TYPE_CLASS_NUMBER,
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                )
            for (inputType in inputTypes) {
                resolveVirtualKeyCommitText('a'.code, KeyEvent.KEYCODE_A, KeyModifiers.Empty, 0, inputType, noLookup) shouldBe "a"
            }
        }
    })
