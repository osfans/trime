// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.candidates.unrolled

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.constraintlayout.widget.ConstraintLayout
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.ToolButton
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.bottomToTopOf
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToStartOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.startToEndOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.constraintlayout.topToBottomOf
import splitties.views.dsl.core.add
import splitties.views.dsl.recyclerview.recyclerView

/**
 * The expanded grid, with the board-wide actions in a column on its end side.
 *
 * The column is about as wide as one candidate, so the grid keeps a whole
 * number of columns and never sits underneath the actions. The actions are
 * plain icons: borders, dividers and key backgrounds are left for a future
 * customisation pass.
 */
@SuppressLint("ViewConstructor")
class UnrolledCandidateLayout(
    context: Context,
    private val scope: ThemeScope,
) : ConstraintLayout(context) {
    private val theme: Theme
        get() = scope.theme

    val recyclerView =
        recyclerView {
            // The grid and the column are constrained to each other, so both
            // need an id before either is measured.
            id = View.generateViewId()
            isVerticalScrollBarEnabled = false
        }

    val backButton = stripButton(R.drawable.ic_baseline_arrow_back_24, R.string.candidates_collapse)

    val backspaceButton =
        stripButton(R.drawable.ic_baseline_backspace_24, R.string.candidates_backspace).apply {
            // Holding it keeps deleting, like a held keyboard key.
            isRepeatable = true
        }

    val pageUpBtn = stripButton(R.drawable.ic_baseline_expand_less_24, R.string.candidates_page_up)
    val pageDnBtn = stripButton(R.drawable.ic_baseline_expand_more_24, R.string.candidates_page_down)

    private val buttons = listOf(backButton, backspaceButton, pageUpBtn, pageDnBtn)

    private val strip = constraintLayout {
        id = View.generateViewId()
        buttons.forEachIndexed { index, button ->
            add(
                button,
                lParams {
                    matchConstraintPercentWidth = 1f
                    startOfParent()
                    endOfParent()
                    if (index == 0) topOfParent() else topToBottomOf(buttons[index - 1])
                    if (index == buttons.lastIndex) bottomOfParent() else bottomToTopOf(buttons[index + 1])
                    verticalWeight = 1f
                },
            )
        }
    }

    init {
        id = R.id.unrolled_candidate_view
        background = pageBackground()

        add(
            recyclerView,
            lParams {
                topOfParent()
                bottomOfParent()
                startOfParent()
                endToStartOf(strip)
            },
        )
        add(
            strip,
            lParams {
                matchConstraintPercentWidth = 0.15f
                topOfParent()
                startToEndOf(recyclerView)
                bottomOfParent()
                endOfParent()
            },
        )
    }

    /** Restyles the container and its actions after a scheme switch. */
    fun refreshColors() {
        background = pageBackground()
        buttons.forEach { it.refreshColors() }
    }

    private fun pageBackground() = scope.decorDrawable(
        "candidate_background",
        "candidate_border_color",
        dp(theme.style.candidateBorder),
        dp(theme.style.candidateBorderRound),
    )

    private fun stripButton(
        @DrawableRes icon: Int,
        @StringRes description: Int,
    ) = ToolButton(context, icon, scope).apply {
        id = generateViewId()
        contentDescription = context.getString(description)
    }
}
