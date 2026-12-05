// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.core

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

/**
 * A key that lands on a replaced InputConnection must be offered again rather than dropped.
 * These cases pin the retry budget, since the service itself cannot be constructed here.
 */
class StaleConnectionRetryTest :
    BehaviorSpec({
        Given("a key the editor accepts straight away") {
            When("it is dispatched") {
                Then("it is delivered once and never scheduled") {
                    var deliveries = 0
                    var scheduled = 0
                    StaleConnectionRetry.deliver(
                        deliver = {
                            deliveries += 1
                            true
                        },
                        schedule = { scheduled += 1 },
                    )
                    deliveries shouldBe 1
                    scheduled shouldBe 0
                }
            }
        }

        Given("a key the editor refuses while its connection is being rebuilt") {
            When("the connection comes back on the third attempt") {
                Then("the key still lands and no drop is reported") {
                    var deliveries = 0
                    var dropped = false
                    val queued = ArrayDeque<() -> Unit>()
                    StaleConnectionRetry.deliver(
                        deliver = {
                            deliveries += 1
                            deliveries >= 3
                        },
                        schedule = { queued.addLast(it) },
                        onDrop = { dropped = true },
                    )
                    while (queued.isNotEmpty()) queued.removeFirst().invoke()
                    deliveries shouldBe 3
                    dropped shouldBe false
                }
            }

            When("the connection never comes back") {
                Then("the key is offered the full budget and then reported dropped") {
                    var deliveries = 0
                    var dropped = false
                    val queued = ArrayDeque<() -> Unit>()
                    StaleConnectionRetry.deliver(
                        deliver = {
                            deliveries += 1
                            false
                        },
                        schedule = { queued.addLast(it) },
                        onDrop = { dropped = true },
                    )
                    while (queued.isNotEmpty()) queued.removeFirst().invoke()
                    deliveries shouldBe StaleConnectionRetry.ATTEMPTS
                    dropped shouldBe true
                }
            }
        }

        Given("the retry budget") {
            When("nothing has been spent yet") {
                Then("every attempt is still available") {
                    StaleConnectionRetry.remainingAfter(0) shouldBe StaleConnectionRetry.ATTEMPTS
                }
            }
            When("the last attempt has failed") {
                Then("no attempt remains, so the key is not retried forever") {
                    StaleConnectionRetry.remainingAfter(StaleConnectionRetry.ATTEMPTS) shouldBe 0
                }
            }
            When("more attempts are spent than the budget allows") {
                Then("the remainder floors at zero") {
                    StaleConnectionRetry.remainingAfter(StaleConnectionRetry.ATTEMPTS + 3) shouldBe 0
                }
            }
        }
    })
