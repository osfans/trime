// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.keyboard

import com.osfans.trime.data.theme.model.KeyActionToken
import com.osfans.trime.data.theme.model.TextKeyboard
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class KeyboardLayoutTest :
    FunSpec({
        fun key(width: Float = 0f, clickable: Boolean = true) = TextKeyboard.TextKey(
            width = width,
            click = if (clickable) KeyActionToken.Plain("a") else null,
        )

        fun layout(
            keys: List<TextKeyboard.TextKey>,
            allowedWidth: Int = 1000,
            keyboardHeight: Int = 200,
            keyHeight: Int = 50,
            keyboardKeyWidth: Float = 25f,
            maxColumns: Int = 30,
            split: Boolean = false,
            splitRatio: Float = 0f,
            expandKeypressArea: Boolean = false,
        ) = KeyboardLayout.compute(
            keyDefs = keys,
            allowedWidth = allowedWidth,
            keyHeight = keyHeight,
            keyboardHeight = keyboardHeight,
            keyboardKeyWidth = keyboardKeyWidth,
            maxColumns = maxColumns,
            split = split,
            splitRatio = splitRatio,
            expandKeypressArea = expandKeypressArea,
        )

        test("a single row distributes weights and scales to the keyboard height") {
            val result = layout(listOf(key(25f), key(25f), key(25f), key(25f)))
            result.keys.size shouldBe 4
            result.keys.map { it.x } shouldBe listOf(0, 250, 500, 750)
            result.keys.map { it.width } shouldBe listOf(250, 250, 250, 250)
            result.keys.map { it.height } shouldBe listOf(200, 200, 200, 200)
            result.minWidth shouldBe 1000
            result.height shouldBe 200
            result.keys.first().edgeFlags shouldBe (Keyboard.EDGE_LEFT or Keyboard.EDGE_TOP or Keyboard.EDGE_BOTTOM)
            result.keys.last().edgeFlags shouldBe (Keyboard.EDGE_RIGHT or Keyboard.EDGE_TOP or Keyboard.EDGE_BOTTOM)
        }

        test("rows wrap by column limit and share the scaled height") {
            val result = layout(listOf(key(25f), key(25f), key(25f)), maxColumns = 2)
            result.keys.map { it.row } shouldBe listOf(0, 0, 1)
            result.keys.map { it.y } shouldBe listOf(0, 0, 100)
            result.keys.map { it.height } shouldBe listOf(100, 100, 100)
            result.keys.last().edgeFlags shouldBe (Keyboard.EDGE_RIGHT or Keyboard.EDGE_LEFT or Keyboard.EDGE_BOTTOM)
        }

        test("non-clickable spacers are skipped and can expand neighbors") {
            val keys = listOf(key(25f), key(10f, clickable = false), key(25f))
            val plain = layout(keys)
            plain.keys.size shouldBe 2
            plain.keys.map { it.x } shouldBe listOf(0, 350)

            val expanded = layout(keys, expandKeypressArea = true)
            expanded.keys.first().extraWidthRight shouldBe 50
            expanded.keys.last().extraWidthLeft shouldBe 50
        }

        test("split gap is absorbed by a large key") {
            val result =
                layout(
                    listOf(key(60f), key(40f)),
                    split = true,
                    splitRatio = 0.2f,
                )
            result.keys.map { it.x } shouldBe listOf(0, 665)
            result.keys.first().width shouldBe 665
            result.keys.last().width shouldBe 335
        }
    })
