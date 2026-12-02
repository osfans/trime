/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

class InputBackStackTest :
    BehaviorSpec({
        Given("a new back stack") {
            val stack = InputBackStack()

            Then("it is rooted at the keyboard") {
                stack.current shouldBe InputRoute.Keyboard
                stack.depth shouldBe 1
            }

            Then("pop leaves the root in place") {
                stack.pop() shouldBe null
                stack.current shouldBe InputRoute.Keyboard
            }
        }

        Given("a stack with pages above the keyboard") {
            val stack = InputBackStack()
            stack.push(InputRoute.Clipboard(0))
            stack.push(InputRoute.Segments("text"))

            Then("back returns to the page below") {
                stack.pop() shouldBe InputRoute.Segments("text")
                stack.current shouldBe InputRoute.Clipboard(0)
            }
        }

        Given("a route that is replaced") {
            val stack = InputBackStack()
            stack.push(InputRoute.Clipboard(0))

            When("replace is called") {
                val replaced = stack.replace(InputRoute.Clipboard(1))

                Then("the old route is returned for disposal") {
                    replaced shouldBe InputRoute.Clipboard(0)
                    stack.current shouldBe InputRoute.Clipboard(1)
                    stack.depth shouldBe 2
                }
            }
        }

        Given("a reset to the keyboard") {
            val stack = InputBackStack()
            stack.push(InputRoute.Clipboard(0))
            stack.push(InputRoute.Switches)

            When("the stack is reset") {
                val disposed = stack.reset(InputRoute.Keyboard)

                Then("every old entry is reported once") {
                    disposed shouldContainExactly
                        listOf(
                            InputRoute.Keyboard,
                            InputRoute.Clipboard(0),
                            InputRoute.Switches,
                        )
                    stack.current shouldBe InputRoute.Keyboard
                    stack.depth shouldBe 1
                }
            }
        }

        Given("more pushes than the depth limit") {
            val stack = InputBackStack()
            stack.push(InputRoute.Candidates(0), maxDepth = 2)

            When("a third page is pushed") {
                val dropped = stack.push(InputRoute.Switches, maxDepth = 2)

                Then("the oldest page above the root leaves, and the root stays") {
                    dropped shouldContainExactly listOf(InputRoute.Candidates(0))
                    stack.current shouldBe InputRoute.Switches
                    stack.depth shouldBe 2
                    stack.pop() shouldBe InputRoute.Switches
                    stack.current shouldBe InputRoute.Keyboard
                    stack.pop() shouldBe null
                }
            }
        }
    })
