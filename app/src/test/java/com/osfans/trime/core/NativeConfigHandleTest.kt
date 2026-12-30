/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class NativeConfigHandleTest :
    StringSpec({
        "close releases a non-zero handle exactly once" {
            val released = mutableListOf<Long>()
            val handle = NativeConfigHandle(42L) { released += it }
            handle.close()
            handle.close()
            released shouldBe listOf(42L)
        }

        "close does not release a zero handle" {
            val released = mutableListOf<Long>()
            NativeConfigHandle(0L) { released += it }.close()
            released shouldBe emptyList()
        }

        "operations see the peer while open and reject use after close" {
            val handle = NativeConfigHandle(42L) {}
            handle.withPeer { it } shouldBe 42L
            handle.close()
            shouldThrow<IllegalStateException> {
                handle.withPeer { it }
            }
        }
    })
