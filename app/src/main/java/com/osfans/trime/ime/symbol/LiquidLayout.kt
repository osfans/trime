// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.symbol

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.setPadding
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.theme.model.KeyActionToken
import com.osfans.trime.data.theme.model.LiquidKeyboard
import com.osfans.trime.data.theme.model.TextKeyboard
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.KeyView
import com.osfans.trime.ime.keyboard.KeyViewHost
import com.osfans.trime.ime.keyboard.Keyboard
import com.osfans.trime.ime.popup.PopupDelegate
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.after
import splitties.views.dsl.constraintlayout.before
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.bottomToTopOf
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToStartOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.startToEndOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.constraintlayout.topToBottomOf
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.dsl.recyclerview.recyclerView

@SuppressLint("ViewConstructor")
class LiquidLayout(
    context: Context,
    private val scope: ThemeScope,
    commonKeyboardActionListener: CommonKeyboardActionListener,
    override val service: TrimeInputMethodService,
    override val popup: PopupDelegate,
    private val enterKeyDisplay: EnterKeyDisplayDelegate,
) : ConstraintLayout(context),
    KeyViewHost {
    private val theme: Theme get() = scope.theme

    override val labelEnter: String get() = enterKeyDisplay.keyLabel
    override val keyTextSize: Float get() = theme.style.keyTextSize
    override val keyLongTextSize: Float get() = theme.style.keyLongTextSize.takeIf { it > 0 } ?: keyTextSize
    override val symbolTextSize: Float get() = theme.style.symbolTextSize.takeIf { it > 0 } ?: keyTextSize
    override val popupOnKeyPress by AppPrefs.defaultInstance().keyboard.popupOnKeyPress
    override val hookShiftArrow: Boolean by AppPrefs.defaultInstance().keyboard.hookShiftArrow
    override val hideKeySymbol: Boolean by AppPrefs.defaultInstance().keyboard.hideKeySymbol
    override val hideKeyHint: Boolean by AppPrefs.defaultInstance().keyboard.hideKeyHint

    private val fixedKeyViews = mutableListOf<KeyView>()

    override fun invalidateAllKeys() {
        fixedKeyViews.forEach { it.invalidate() }
    }

    private val fixedKeyNames: List<String> get() = theme.liquidKeyboard.fixedKeyBar.keys

    private val isVerticalBar: Boolean
        get() =
            theme.liquidKeyboard.fixedKeyBar.position in
                setOf(LiquidKeyboard.KeyBar.Position.LEFT, LiquidKeyboard.KeyBar.Position.RIGHT)

    private val fixedKeyKeyboard: Keyboard by lazy {
        val count = maxOf(1, fixedKeyNames.size)
        val keyHeight = theme.liquidKeyboard.keyHeight.takeIf { it > 0 } ?: theme.style.keyHeight
        val width =
            if (isVerticalBar) {
                context.dp(theme.liquidKeyboard.singleWidth).takeIf { it > 0 } ?: context.dp(48)
            } else {
                context.resources.displayMetrics.widthPixels
            }
        val config =
            TextKeyboard(
                columns = if (isVerticalBar) 1 else Int.MAX_VALUE,
                keyboardHeight = if (isVerticalBar) keyHeight * count else keyHeight,
                keys =
                fixedKeyNames.map { name ->
                    TextKeyboard.TextKey(
                        width = if (isVerticalBar) 100f else 100f / count,
                        height = keyHeight.toFloat(),
                        label = theme.presetKeys[name]?.label ?: "",
                        click = KeyActionToken.Plain(name),
                    )
                },
                horizontalGap = 0,
                verticalGap = 0,
            )
        Keyboard(context, theme, width, config)
    }

    private val fixedKeyBar =
        constraintLayout {
            val names = fixedKeyNames
            if (names.isNotEmpty()) {
                val barWidth = fixedKeyKeyboard.allowedWidth
                val btns =
                    Array(names.size) { index ->
                        val key = fixedKeyKeyboard.keys[index]
                        key.x = 0
                        key.y = if (isVerticalBar) index * key.height else 0
                        // For a horizontal bar the keys are laid out with equal
                        // match-constraint weights below, so ConstraintLayout
                        // subtracts the inter-button margins from the available
                        // width. A fixed pixel width here would make the chain
                        // overflow the screen (and clip in floating mode).
                        key.width = if (isVerticalBar) barWidth else 0
                        key.height = fixedKeyKeyboard.keyboardHeight / if (isVerticalBar) names.size else 1
                        // KeyView tracks the key index via Key.index (for popups
                        // and combo detection); the view id must be distinct from
                        // ConstraintLayout.LayoutParams.PARENT_ID (== 0).
                        key.index = index
                        KeyView(context, theme, key, fixedKeyKeyboard, this@LiquidLayout, commonKeyboardActionListener.listener).apply {
                            id = View.generateViewId()
                            fixedKeyViews += this
                        }
                    }
                val marginX = theme.liquidKeyboard.marginX
                when (theme.liquidKeyboard.fixedKeyBar.position) {
                    LiquidKeyboard.KeyBar.Position.LEFT,
                    LiquidKeyboard.KeyBar.Position.RIGHT,
                    -> {
                        btns.forEachIndexed { i, btn ->
                            add(
                                btn,
                                lParams(wrapContent, matchConstraints) {
                                    if (i == 0) {
                                        topOfParent()
                                    } else {
                                        topMargin = dp(marginX).toInt()
                                        below(btns[i - 1])
                                    }
                                    if (i == btns.size - 1) {
                                        bottomOfParent()
                                    } else {
                                        bottomMargin = dp(marginX).toInt()
                                        above(btns[i + 1])
                                    }
                                },
                            )
                        }
                    }

                    LiquidKeyboard.KeyBar.Position.TOP,
                    LiquidKeyboard.KeyBar.Position.BOTTOM,
                    -> {
                        btns.forEachIndexed { i, btn ->
                            add(
                                btn,
                                lParams(matchConstraints, matchConstraints) {
                                    horizontalWeight = 1f
                                    if (i == 0) {
                                        startOfParent()
                                    } else {
                                        leftMargin = dp(marginX).toInt()
                                        after(btns[i - 1])
                                    }
                                    if (i == btns.size - 1) {
                                        endOfParent()
                                    } else {
                                        rightMargin = dp(marginX).toInt()
                                        before(btns[i + 1])
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

    val recyclerView =
        recyclerView {
            val space = dp(theme.liquidKeyboard.marginX.toInt())
            addItemDecoration(SpacesItemDecoration(space))
            setPadding(space)
        }

    val root =
        view(::FrameLayout) {
            add(recyclerView, lParams(matchParent, matchParent))
        }

    val tabsUi = LiquidTabsUi(context, scope)

    init {
        when (theme.liquidKeyboard.fixedKeyBar.position) {
            LiquidKeyboard.KeyBar.Position.TOP -> {
                add(
                    root,
                    lParams {
                        centerHorizontally()
                        topToBottomOf(fixedKeyBar)
                        bottomOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(matchConstraints, wrapContent) {
                        centerHorizontally()
                        topOfParent()
                        bottomToTopOf(root)
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.BOTTOM -> {
                add(
                    root,
                    lParams {
                        centerHorizontally()
                        topOfParent()
                        bottomToTopOf(fixedKeyBar)
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(matchConstraints, wrapContent) {
                        centerHorizontally()
                        topToBottomOf(root)
                        bottomOfParent()
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.LEFT -> {
                add(
                    root,
                    lParams {
                        centerVertically()
                        startToEndOf(fixedKeyBar)
                        endOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(wrapContent, matchConstraints) {
                        centerVertically()
                        startOfParent()
                        endToStartOf(root)
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.RIGHT -> {
                add(
                    root,
                    lParams {
                        centerVertically()
                        startOfParent()
                        endToStartOf(fixedKeyBar)
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(wrapContent, matchConstraints) {
                        centerVertically()
                        startToEndOf(root)
                        endOfParent()
                    },
                )
            }
        }
    }

    fun refreshColors() {
        invalidateAllKeys()
        tabsUi.refreshColors()
        recyclerView.adapter?.notifyDataSetChanged()
    }
}
