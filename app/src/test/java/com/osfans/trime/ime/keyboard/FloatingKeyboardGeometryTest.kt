/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class FloatingKeyboardGeometryTest :
    FunSpec({
        test("height limit caps the floating scale below the width limit") {
            FloatingKeyboardGeometry.maxScalePercent(
                widthPercent = 300,
                availableHeight = 600,
                baseCardHeight = 900,
            ) shouldBe 66
        }

        test("a page without a bar uses the controls strip for its fixed chrome") {
            val fixedHeight =
                FloatingKeyboardGeometry.fixedCardHeight(
                    barVisible = false,
                    barHeight = 120,
                    controlsHeight = 80,
                    bottomPadding = 20,
                )
            fixedHeight shouldBe 100

            val maxScale =
                FloatingKeyboardGeometry.maxScalePercent(
                    widthPercent = 300,
                    availableHeight = 600,
                    baseCardHeight = fixedHeight + 900,
                )
            maxScale shouldBe 60
        }

        test("a page with a bar uses the bar height for its fixed chrome") {
            FloatingKeyboardGeometry.fixedCardHeight(
                barVisible = true,
                barHeight = 120,
                controlsHeight = 80,
                bottomPadding = 20,
            ) shouldBe 140
        }

        test("an overflowing card snaps fully into the available height") {
            FloatingKeyboardGeometry.snapTranslation(
                translation = -120f,
                containerStart = 0,
                containerEnd = 500,
                viewSize = 700,
                basePosition = 100,
                threshold = 50,
                allowStartOverflow = true,
            ) shouldBe -300f
        }
    })
