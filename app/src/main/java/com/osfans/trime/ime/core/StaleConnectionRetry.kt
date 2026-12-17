// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.core

/**
 * Retry budget for a key the editor refused because its `InputConnection` was already replaced.
 *
 * Focusing a field an autofill service can fill — a credit-card name or number, for one — makes
 * the app tear down and rebuild its input connection. A key dispatched in that window goes to the
 * dead connection, `sendKeyEvent` answers false, and the character never reaches the editor. That
 * is why the first letter of every name typed into a card form used to disappear.
 *
 * The decision of whether to try again lives here, away from the service, so it can be tested
 * without an editor attached.
 */
internal object StaleConnectionRetry {
    /** How many times a key is offered before it is reported as dropped. */
    const val ATTEMPTS = 8

    /** Gap between attempts, long enough for the app to bind its new connection. */
    const val DELAY_MS = 25L

    /** Attempts still available after one has been spent. */
    fun remainingAfter(spent: Int, attempts: Int = ATTEMPTS): Int = (attempts - spent).coerceAtLeast(0)

    /**
     * Drives a key through its retry budget.
     *
     * [deliver] answers whether the editor took the key. Each failed attempt is handed to
     * [schedule], which is expected to run it later on the thread that owns the input connection.
     * [onDrop] fires once the budget is gone, so a key that never lands is reported rather than
     * vanishing silently.
     */
    fun deliver(
        attempts: Int = ATTEMPTS,
        deliver: () -> Boolean,
        schedule: (() -> Unit) -> Unit,
        onDrop: () -> Unit = {},
    ) {
        attempt(attempts, 1, deliver, schedule, onDrop)
    }

    private fun attempt(
        attempts: Int,
        spent: Int,
        deliver: () -> Boolean,
        schedule: (() -> Unit) -> Unit,
        onDrop: () -> Unit,
    ) {
        if (deliver()) return
        if (remainingAfter(spent, attempts) == 0) {
            onDrop()
            return
        }
        schedule { attempt(attempts, spent + 1, deliver, schedule, onDrop) }
    }
}
