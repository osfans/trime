/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Files

class SafePathsTest :
    BehaviorSpec({
        Given("a simple file or resource name") {
            Then("ordinary names are accepted") {
                isValidSimpleName("user.txt") shouldBe true
                isValidSimpleName("luna_pinyin") shouldBe true
                isValidSimpleName("theme-1.yaml") shouldBe true
                isValidSimpleName("中文.txt") shouldBe true
            }

            Then("empty, dot, traversal, separator and control names are rejected") {
                isValidSimpleName("") shouldBe false
                isValidSimpleName(".") shouldBe false
                isValidSimpleName("..") shouldBe false
                isValidSimpleName("../user.txt") shouldBe false
                isValidSimpleName("a/b") shouldBe false
                isValidSimpleName("a\\b") shouldBe false
                isValidSimpleName("a\u0000b") shouldBe false
                isValidSimpleName("a\nb") shouldBe false
                isValidSimpleName("a".repeat(MAX_SAFE_NAME_LENGTH + 1)) shouldBe false
            }
        }

        Given("a cache directory") {
            val root = Files.createTempDirectory("trime-safe-paths").toFile()
            val cache = File(root, "cache").also { it.mkdirs() }
            val outside = File(root, "outside.txt").also { it.writeText("secret") }

            afterSpec {
                root.deleteRecursively()
            }

            Then("a valid child resolves directly inside the directory") {
                val child = safeChildFile(cache, "user.txt", "snapshot")
                child.canonicalFile shouldBe File(cache.canonicalFile, "user.txt")
                child.parentFile shouldBe cache.canonicalFile
            }

            Then("traversal names are rejected") {
                shouldThrow<IllegalArgumentException> {
                    safeChildFile(cache, "../outside.txt", "snapshot")
                }
            }

            Then("a symlink pointing outside the directory is rejected") {
                val link = File(cache, "link.txt")
                Files.createSymbolicLink(link.toPath(), outside.toPath())
                shouldThrow<IllegalArgumentException> {
                    safeChildFile(cache, "link.txt", "snapshot")
                }
            }
        }
    })
