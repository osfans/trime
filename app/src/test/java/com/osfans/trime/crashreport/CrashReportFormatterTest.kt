/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class CrashReportFormatterTest :
    BehaviorSpec({
        Given("truncate") {
            Then("keeps text within the limit") {
                CrashReportFormatter.truncate("abc", max = 10) shouldBe "abc"
            }

            Then("marks text that exceeds the limit") {
                CrashReportFormatter.truncate("a".repeat(20), max = 10) shouldBe "aaaaaaaaaa<truncated>"
            }

            Then("treats null as an empty trace") {
                CrashReportFormatter.truncate(null, max = 10) shouldBe ""
            }
        }

        Given("format") {
            val markdown =
                CrashReportFormatter.format(
                    comment = "opened the settings screen",
                    appName = "Trime",
                    deviceInfo = "Package Name: com.osfans.trime",
                    logcat = "I/Trime: hello",
                    stackTrace = "java.lang.IllegalStateException: boom",
                )

            Then("contains every report section") {
                markdown shouldContain "## Issue explanation"
                markdown shouldContain "opened the settings screen"
                markdown shouldContain "* __App Name:__ Trime"
                markdown shouldContain "## Device info"
                markdown shouldContain "## Logcat"
                markdown shouldContain "<b>Crash log</b>"
            }

            Then("does not repeat metadata already present in DeviceInfo") {
                markdown shouldNotContain "__Package:__"
                markdown shouldNotContain "__Version:__"
                markdown shouldNotContain "__OS:__"
                markdown shouldNotContain "__Device:__"
                markdown shouldNotContain "__Model:__"
                markdown shouldNotContain "__Product:__"
            }
        }

        Given("limit") {
            Then("leaves short markdown untouched") {
                CrashReportFormatter.limit("short", max = 100) shouldBe "short"
            }

            Then("appends a truncation notice when the limit is exceeded") {
                val limited = CrashReportFormatter.limit("x".repeat(20), max = 10)
                limited shouldContain "Report truncated"
                limited.startsWith("xxxxxxxxxx") shouldBe true
            }
        }
    })
