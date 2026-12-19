/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class PendingReportFormatTest :
    BehaviorSpec({
        Given("PendingReportFormat") {
            Then("round-trips the pid and a multi-line stack trace") {
                val trace = "java.lang.IllegalStateException: boom\n\tat A.b(A.kt:1)"
                PendingReportFormat.decode(PendingReportFormat.encode(42, trace)) shouldBe
                    PendingReport(trace, 42)
            }

            Then("rejects text without a pid line") {
                PendingReportFormat.decode("java.lang.IllegalStateException") shouldBe null
            }

            Then("rejects an empty stack trace") {
                PendingReportFormat.decode("42\n") shouldBe null
            }

            Then("treats a non-positive pid as unknown") {
                PendingReportFormat.decode("0\ntrace") shouldBe PendingReport("trace", null)
            }
        }
    })
