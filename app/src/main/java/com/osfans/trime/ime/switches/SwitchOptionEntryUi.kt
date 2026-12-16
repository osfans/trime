/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.switches

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import com.osfans.trime.data.theme.ColorKey
import com.osfans.trime.data.theme.ColorTable
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.AutoScaleTextView
import com.osfans.trime.ime.keyboard.GestureFrame
import splitties.dimensions.dp
import splitties.resources.drawable
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerOn
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.gravityCenter
import splitties.views.imageDrawable

class SwitchOptionEntryUi(
    override val ctx: Context,
    private val scope: ThemeScope,
) : Ui {
    private val theme: Theme get() = scope.theme

    val bkg =
        frameLayout {
            background =
                scope.decorDrawable(
                    "key_back_color",
                    "key_border_color",
                    dp(theme.style.keyBorder),
                    dp(theme.style.roundCorner),
                )
        }

    val icon =
        imageView {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

    val textIcon =
        view(::AutoScaleTextView) {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            // keep original typeface, apply textStyle only
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // 600 = Semi Bold, 700 = Bold which is too heavy
                typeface = Typeface.create(typeface, 600, false)
            } else {
                setTypeface(typeface, Typeface.BOLD)
            }
        }

    val label =
        textView {
            textSize = 12f
            gravity = gravityCenter
            setTextColor(labelColor())
        }

    // Only the icon sits on key_back_color. The caption below it sits on the keyboard.
    private fun labelColor(): Int {
        val text = scope.colors.keyTextColor
        val background = scope.colorTable?.get(ColorKey.KEYBOARD_BACKGROUND) as? ColorTable.Value.Color ?: return text
        if (Color.alpha(background.argb) != 255 || Color.alpha(text) != 255) return text
        if (ColorUtils.calculateContrast(text, background.argb) >= 4.5) return text
        return if (ColorUtils.calculateContrast(Color.BLACK, background.argb) >= 4.5) Color.BLACK else Color.WHITE
    }

    override val root =
        object : GestureFrame(ctx) {
            val content =
                constraintLayout {
                    add(
                        bkg,
                        lParams(dp(48), dp(48)) {
                            topOfParent(dp(4))
                            centerHorizontally()
                            above(label)
                        },
                    )
                    add(
                        icon,
                        lParams {
                            centerOn(bkg)
                        },
                    )
                    add(
                        textIcon,
                        lParams(wrapContent, wrapContent) {
                            centerOn(bkg)
                        },
                    )
                    add(
                        label,
                        lParams(wrapContent, wrapContent) {
                            below(bkg, dp(6))
                            centerHorizontally()
                        },
                    )
                }

            init {
                add(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, dp(96))
            }
        }

    /** Restyles the row after a scheme switch; the icon/text-icon colors are live. */
    fun refreshColors() {
        bkg.background =
            scope.decorDrawable(
                "key_back_color",
                "key_border_color",
                ctx.dp(theme.style.keyBorder),
                ctx.dp(theme.style.roundCorner),
            )
        label.setTextColor(labelColor())
    }

    fun setEntry(entry: SwitchOptionEntry) {
        if (entry.icon != 0) {
            icon.visibility = View.VISIBLE
            textIcon.visibility = View.GONE
            icon.imageDrawable = ctx.drawable(entry.icon)!!.apply {
                mutate()
                setTint(scope.colors.keyTextColor)
            }
        } else {
            icon.visibility = View.GONE
            textIcon.visibility = View.VISIBLE
            textIcon.text = getFirstCharacter(entry.label)
            textIcon.setTextColor(scope.colors.keyTextColor)
        }
        label.text = entry.label
    }

    private fun getFirstCharacter(s: String): String {
        if (s.isEmpty()) return ""
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(s)
        return s.substring(iterator.first(), iterator.next())
    }
}
