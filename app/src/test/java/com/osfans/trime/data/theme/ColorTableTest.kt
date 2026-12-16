/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.theme

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * Semantics of the pre-compiled color table (chain priority, empty-value
 * skipping, image/color domain split, cycle safety, diagnostics) and the
 * classification boundary used when drawables are parsed. Both run on the JVM
 * through [ThemeTestSupport.parseHexColor].
 */
class ColorTableTest :
    BehaviorSpec({
        fun scheme(vararg pairs: Pair<String, String>) = pairs.toMap()

        val parseHex: (String) -> Int? = ThemeTestSupport::parseHexColor

        Given("a scheme that defines only the chain terminal") {
            val table = ColorTable.resolve(scheme("text_color" to "#102030"), emptyMap(), parseHex)
            Then("candidate_text_color resolves through the built-in chain") {
                table[ColorKey.CANDIDATE_TEXT_COLOR].shouldBeInstanceOf<ColorTable.Value.Color>()
                    .argb shouldBe 0xFF102030.toInt()
            }
        }
        Given("a scheme value that is empty") {
            val table =
                ColorTable.resolve(
                    scheme(
                        "candidate_text_color" to "",
                        "text_color" to "#112233",
                    ),
                    emptyMap(),
                    parseHex,
                )
            Then("the empty value is skipped like a missing entry") {
                table[ColorKey.CANDIDATE_TEXT_COLOR].shouldBeInstanceOf<ColorTable.Value.Color>()
                    .argb shouldBe 0xFF112233.toInt()
            }
        }
        Given("a theme fallback_colors entry for a key with a built-in chain") {
            val table =
                ColorTable.resolve(
                    scheme("comment_text_color" to "#334455"),
                    mapOf("key_text_color" to "comment_text_color"),
                    parseHex,
                )
            Then("the theme fallback wins over the built-in chain") {
                table[ColorKey.KEY_TEXT_COLOR].shouldBeInstanceOf<ColorTable.Value.Color>()
                    .argb shouldBe 0xFF334455.toInt()
            }
        }
        Given("a theme fallback pointing at a theme-defined key") {
            val table =
                ColorTable.resolve(
                    scheme("my_base" to "#556677"),
                    mapOf("key_text_color" to "my_base"),
                    parseHex,
                )
            Then("the raw target hop resolves like the legacy walk") {
                table[ColorKey.KEY_TEXT_COLOR].shouldBeInstanceOf<ColorTable.Value.Color>()
                    .argb shouldBe 0xFF556677.toInt()
            }
        }
        Given("an image-valued color key") {
            val table = ColorTable.resolve(scheme("key_back_color" to "bg.png"), emptyMap(), parseHex)
            Then("the entry is an image, not a color") {
                table[ColorKey.KEY_BACK_COLOR].shouldBeInstanceOf<ColorTable.Value.Image>()
                    .path shouldBe "bg.png"
            }
        }
        Given("a scheme value that is neither image nor parseable color") {
            val table = ColorTable.resolve(scheme("candidate_text_color" to "not-a-color"), emptyMap(), parseHex)
            Then("the entry reports an invalid value and resolves to None") {
                table.invalidValues shouldContain ColorKey.CANDIDATE_TEXT_COLOR
                // Keys whose chain ends at the bad value inherit the failure.
                table.invalidValues shouldContain ColorKey.COMMENT_TEXT_COLOR
                table.invalidValues shouldContain ColorKey.KEY_TEXT_COLOR
                table[ColorKey.CANDIDATE_TEXT_COLOR] shouldBe ColorTable.Value.None
            }
        }
        Given("an empty scheme") {
            val table = ColorTable.resolve(scheme(), emptyMap(), parseHex)
            Then("keys with a built-in chain end up unresolved") {
                table.unresolvedKeys shouldContain ColorKey.CANDIDATE_TEXT_COLOR
                table.unresolvedKeys shouldContain ColorKey.HILITED_ON_KEY_BACK_COLOR
                table[ColorKey.CANDIDATE_TEXT_COLOR] shouldBe ColorTable.Value.None
            }
        }
        Given("a cyclic theme fallback_colors") {
            val cyclic =
                mapOf(
                    "key_text_color" to "my_base",
                    "my_base" to "key_text_color",
                )
            Then("resolveRaw terminates and reports the key unresolved") {
                ColorTable.resolveRaw("key_text_color", emptyMap(), cyclic).shouldBeNull()
                val table = ColorTable.resolve(scheme(), cyclic, parseHex)
                table.unresolvedKeys shouldContain ColorKey.KEY_TEXT_COLOR
            }
        }
        Given("the image domain check") {
            Then("supported suffixes are images, colors are not") {
                ColorTable.isImageValue("bg.png") shouldBe true
                ColorTable.isImageValue("bg.9.png") shouldBe true
                ColorTable.isImageValue("bg.PNG") shouldBe false
                ColorTable.isImageValue("#ffffff") shouldBe false
                ColorTable.isImageValue("0xffffff") shouldBe false
            }
        }
        Given("every scheme of the built-in themes") {
            val builtinFallbackStrings = ColorKey.builtinFallbackColors.mapKeys { it.key.key }.mapValues { it.value.key }

            /** The pre-R2 resolveValue walk, replayed for comparison. */
            fun legacyWalk(
                key: String,
                schemeColors: Map<String, String>,
                fallbackColors: Map<String, String>,
            ): String? {
                var current = key
                while (true) {
                    val target = schemeColors[current]
                    if (!target.isNullOrEmpty()) return target
                    val fallback = fallbackColors[current]
                    if (!fallback.isNullOrEmpty()) {
                        current = fallback
                        continue
                    }
                    val altFallback = builtinFallbackStrings[current]
                    if (!altFallback.isNullOrEmpty()) {
                        current = altFallback
                    } else {
                        return null
                    }
                }
            }

            for (themeName in listOf("trime.yaml", "tongwenfeng.trime.yaml")) {
                val theme = ThemeTestSupport.decodeBuiltinTheme(themeName)
                When("the theme $themeName is loaded") {
                    for ((id, colors) in theme.presetColorSchemes) {
                        val table = ColorTable.resolve(colors, theme.fallbackColors, parseHex)
                        Then("scheme '$id' resolves every key like the legacy walk") {
                            for (entry in ColorKey.entries) {
                                val expected = legacyWalk(entry.key, colors, theme.fallbackColors)
                                ColorTable.resolveRaw(entry.key, colors, theme.fallbackColors) shouldBe expected
                                if (expected == null) {
                                    table.unresolvedKeys shouldContain entry
                                } else {
                                    table.unresolvedKeys shouldNotContain entry
                                }
                            }
                        }
                    }
                }
            }
        }
        Given("candidate_border_color, which older themes often leave undefined") {
            When("a scheme provides the general border color") {
                val table =
                    ColorTable.resolve(
                        scheme("border_color" to "#123456"),
                        emptyMap(),
                        parseHex,
                    )
                Then("the candidate border safely falls back to border_color") {
                    table.unresolvedKeys shouldNotContain ColorKey.CANDIDATE_BORDER_COLOR
                    table[ColorKey.CANDIDATE_BORDER_COLOR] shouldBe
                        ColorTable.Value.Color(0x123456)
                }
            }
        }

        Given("the standard theme and all its shipped palettes") {
            val theme = ThemeTestSupport.decodeBuiltinTheme("tongwenfeng.trime.yaml")
            val firstKey = theme.presetKeyboards.getValue("default").keys.first()

            Then("Google+ and tantsing leave missing aliases unresolved and expose usable generic colors") {
                firstKey.keyBackColor shouldBe "bh1"
                firstKey.keyTextColor shouldBe "th1"
                val expected = mapOf(
                    "google_plus" to (0xffffffff.toInt() to 0xffdd4b39.toInt()),
                    "tantsing" to (0xffe3e3e3.toInt() to 0xff000000.toInt()),
                )
                for ((id, pair) in expected) {
                    withClue(id) {
                        val scheme = theme.presetColorSchemes.getValue(id)
                        val table = ColorTable.resolve(scheme, theme.fallbackColors, parseHex)
                        for (alias in listOf(firstKey.keyBackColor, firstKey.keyTextColor)) {
                            ColorTable.resolveRaw(alias, scheme, theme.fallbackColors).shouldBeNull()
                            ColorTable.parseValue(alias, parseHex) shouldBe ColorTable.Value.None
                        }
                        table[ColorKey.KEY_BACK_COLOR] shouldBe ColorTable.Value.Color(pair.first)
                        table[ColorKey.KEY_TEXT_COLOR] shouldBe ColorTable.Value.Color(pair.second)
                    }
                }
            }

            Then("every palette preserves explicit key backgrounds and leaves absent aliases available for fallback") {
                val overrides = theme.presetKeyboards.values
                    .flatMap { it.keys }
                    .flatMap {
                        listOf(
                            it.keyBackColor to ColorKey.KEY_BACK_COLOR,
                            it.hilitedKeyBackColor to ColorKey.HILITED_KEY_BACK_COLOR,
                        )
                    }.filter { it.first.isNotEmpty() && ColorKey.from(it.first) == null }
                    .toSet()
                overrides.isNotEmpty() shouldBe true

                for ((id, scheme) in theme.presetColorSchemes) {
                    val table = ColorTable.resolve(scheme, theme.fallbackColors, parseHex)
                    for ((alias, generic) in overrides) {
                        withClue("$id / $alias -> ${generic.key}") {
                            val raw = ColorTable.resolveRaw(alias, scheme, theme.fallbackColors)
                            val value = ColorTable.parseValue(raw ?: alias, parseHex)
                            val explicit = scheme[alias]
                            if (explicit.isNullOrEmpty()) {
                                raw.shouldBeNull()
                                value shouldBe ColorTable.Value.None
                                // None must leave the generic background usable; it
                                // must not become a successful transparent override.
                                table[generic] shouldNotBe ColorTable.Value.None
                            } else {
                                raw shouldBe explicit
                                value shouldBe ColorTable.Value.Color(requireNotNull(parseHex(explicit)))
                            }
                        }
                    }
                }
            }
        }

        Given("literal drawable values") {
            Then("explicit zero-alpha colors remain colors rather than missing values") {
                for (literal in listOf("0x00", "0x00000000")) {
                    ColorTable.parseValue(literal, parseHex) shouldBe ColorTable.Value.Color(0)
                    val table = ColorTable.resolve(mapOf("key_back_color" to literal), emptyMap(), parseHex)
                    table[ColorKey.KEY_BACK_COLOR] shouldBe ColorTable.Value.Color(0)
                }
                ColorTable.parseValue("#ffffff", parseHex) shouldBe ColorTable.Value.Color(0xffffffff.toInt())
                ColorTable.parseValue("0x224466", parseHex) shouldBe ColorTable.Value.Color(0xff224466.toInt())
            }

            Then("invalid colors and unresolved aliases do not masquerade as transparent") {
                for (value in listOf("", "bh1", "missing_background", "not-a-color", "#zzzzzz", "0x")) {
                    ColorTable.parseValue(value, parseHex) shouldBe ColorTable.Value.None
                }
                ColorTable.resolveRaw("missing_background", emptyMap(), emptyMap()).shouldBeNull()
                val table = ColorTable.resolve(mapOf("key_back_color" to "not-a-color"), emptyMap(), parseHex)
                table[ColorKey.KEY_BACK_COLOR] shouldBe ColorTable.Value.None
            }

            Then("image paths remain images through both entry points") {
                for (path in listOf("paper.png", "paper.9.png", "night.webp", "photo.jpg", "animated.gif")) {
                    ColorTable.parseValue(path, parseHex) shouldBe ColorTable.Value.Image(path)
                    val table = ColorTable.resolve(mapOf("key_back_color" to path), emptyMap(), parseHex)
                    table[ColorKey.KEY_BACK_COLOR] shouldBe ColorTable.Value.Image(path)
                }
            }
        }

        Given("a third-party theme with custom fallback chains") {
            val scheme = mapOf("brand_back" to "#224466", "back_color" to "#ffffff")
            val fallbacks = mapOf(
                "key_back_color" to "custom_back",
                "custom_back" to "brand_back",
            )

            Then("custom chains override the built-in background fallback") {
                val raw = ColorTable.resolveRaw("custom_back", scheme, fallbacks)
                raw shouldBe "#224466"
                ColorTable.parseValue(requireNotNull(raw), parseHex) shouldBe ColorTable.Value.Color(0xff224466.toInt())
                ColorTable.resolve(scheme, fallbacks, parseHex)[ColorKey.KEY_BACK_COLOR] shouldBe
                    ColorTable.Value.Color(0xff224466.toInt())
            }

            Then("a direct custom value keeps priority over its fallback chain") {
                val overridden = scheme + ("custom_back" to "0x00")
                ColorTable.resolveRaw("custom_back", overridden, fallbacks) shouldBe "0x00"
                ColorTable.resolve(overridden, fallbacks, parseHex)[ColorKey.KEY_BACK_COLOR] shouldBe
                    ColorTable.Value.Color(0)
            }
        }
    })
