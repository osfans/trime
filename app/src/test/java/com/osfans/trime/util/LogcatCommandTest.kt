/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly

class LogcatCommandTest :
    BehaviorSpec({
        Given("a process id") {
            Then("logcat is filtered by that pid") {
                buildLogcatCommand(42, "-d").toList() shouldContainExactly
                    listOf("logcat", "--pid=42", "-d")
            }
        }

        Given("no process id") {
            Then("the pid argument is omitted instead of being passed as an empty string") {
                buildLogcatCommand(null, "-v", "time").toList() shouldContainExactly
                    listOf("logcat", "-v", "time")
            }
        }
    })
