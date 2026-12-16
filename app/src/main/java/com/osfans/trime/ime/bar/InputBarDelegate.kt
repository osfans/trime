/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Size
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.ViewAnimator
import android.widget.inline.InlineContentView
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.core.Candidates
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.clip.ClipboardEntity
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.AlwaysUi
import com.osfans.trime.ime.bar.ui.CandidateUi
import com.osfans.trime.ime.bar.ui.TabUi
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.candidates.compact.CompactCandidateDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.KeyBehavior
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.sms.SmsCodeStore
import com.osfans.trime.sms.SmsPermissionActivity
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.min

class InputBarDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {
    private val context: ContextThemeWrapper by instance()
    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme
    private val navigator: InputNavigator by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()
    private val candidate: CompactCandidateDelegate by instance()
    private val rime: RimeConnection by instance()

    val themedHeight = theme.style.run { candidateViewHeight + commentHeight }

    private val prefs = AppPrefs.defaultInstance()

    private val clipboardSuggestion by prefs.clipboard.clipboardSuggestion

    private val clipboardSuggestionTimeout by prefs.clipboard.clipboardSuggestionTimeout

    private val clipboardMaskSensitive by prefs.clipboard.clipboardMaskSensitive

    private var clipboardTimeoutJob: Job? = null

    private var isClipboardFresh: Boolean = false
    private var isInlineSuggestionPresent: Boolean = false

    private val smsCodeSuggestion by prefs.clipboard.smsCodeSuggestion

    // The verification code currently offered in the suggestion slot (null: the slot holds the clipboard).
    private var shownSmsCode: String? = null
    private var shownSmsAt: Long = 0L

    @Keep
    private val onSmsCodeListener = SmsCodeStore.Listener { entry ->
        service.lifecycleScope.launch { showSmsCode(entry) }
    }

    private fun showSmsCode(entry: SmsCodeStore.Entry) {
        if (!smsCodeSuggestion) return
        val remaining = SmsCodeStore.TTL_MS - (System.currentTimeMillis() - entry.receivedAt)
        if (remaining <= 0L) return
        alwaysUi.clipboardUi.text.text = "验证码 ${entry.code}"
        shownSmsCode = entry.code
        shownSmsAt = entry.receivedAt
        isClipboardFresh = true
        launchClipboardTimeoutJob(remaining)
        evalAlwaysUiState()
    }

    // True while the suggestion slot shows the "turn on the SMS permission" hint.
    private var showingSmsHint = false
    private var lastSmsHintAt = 0L

    /** Without the SMS permission no code can be read, so offer a tap-to-enable hint (at most every 30 min). */
    private fun showSmsPermissionHint() {
        if (!smsCodeSuggestion) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastSmsHintAt < 30 * 60_000L) return
        lastSmsHintAt = now
        alwaysUi.clipboardUi.text.text = "点此开启短信权限，自动读取验证码"
        shownSmsCode = null
        showingSmsHint = true
        isClipboardFresh = true
        launchClipboardTimeoutJob(15_000L)
        evalAlwaysUiState()
    }

    @Keep
    private val onClipboardUpdateListener = ClipboardHelper.OnClipboardUpdateListener {
        if (!clipboardSuggestion) return@OnClipboardUpdateListener
        service.lifecycleScope.launch {
            if (it.text.isEmpty()) {
                isClipboardFresh = false
            } else {
                shownSmsCode = null
                showingSmsHint = false
                alwaysUi.clipboardUi.text.text = if (it.sensitive && clipboardMaskSensitive) {
                    ClipboardEntity.BULLET.repeat(min(42, it.text.length))
                } else {
                    it.text.take(42)
                }
                isClipboardFresh = true
                launchClipboardTimeoutJob()
            }
            evalAlwaysUiState()
        }
    }

    private fun launchClipboardTimeoutJob(timeout: Long = clipboardSuggestionTimeout * 1000L) {
        clipboardTimeoutJob?.cancel()
        if (timeout < 0L) return
        clipboardTimeoutJob = service.lifecycleScope.launch {
            delay(timeout)
            shownSmsCode = null
            showingSmsHint = false
            isClipboardFresh = false
            clipboardTimeoutJob = null
            evalAlwaysUiState()
        }
    }

    private fun evalAlwaysUiState() {
        val newState =
            when {
                isClipboardFresh -> AlwaysUi.State.Clipboard
                isInlineSuggestionPresent -> AlwaysUi.State.InlineSuggestion
                else -> AlwaysUi.State.Toolbar
            }
        if (newState == alwaysUi.currentState) return
        alwaysUi.updateState(newState)
    }

    private val swipeDownHideKeyboardCallback: ((KeyBehavior) -> Unit) = { d ->
        if (d == KeyBehavior.SWIPE_DOWN) {
            service.requestHideSelf(0)
        }
    }

    private val alwaysUi: AlwaysUi by lazy {
        AlwaysUi(context, scope) { action ->
            // A touch that started on the toolbar can finish after candidates replace it.
            // ViewAnimator keeps that touch target even when its child becomes GONE.
            if (barStateMachine.currentState != InputBarStateMachine.State.Always) return@AlwaysUi
            if (action.isNotEmpty()) {
                commonKeyboardActionListener.listener.onAction(theme.resolveAction(action))
            } else {
                navigator.open(InputRoute.Switches)
            }
        }.apply {
            hideKeyboardButton.apply {
                setOnClickListener { service.requestHideSelf(0) }
                onSwipe = swipeDownHideKeyboardCallback
            }
            floatingToggleButton.apply {
                contentDescription = context.getString(R.string.floating_keyboard_float)
                setOnClickListener {
                    service.requestFloatingMode(!service.isFloatingKeyboardActive)
                }
            }
            clipboardUi.suggestionView.apply {
                setOnClickListener {
                    if (showingSmsHint) {
                        context.startActivity(
                            Intent(context, SmsPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                        dismissClipboardSuggestion()
                        return@setOnClickListener
                    }
                    val content = shownSmsCode ?: ClipboardHelper.lastEntity?.text
                    content?.let { service.commitText(it) }
                    dismissClipboardSuggestion()
                }
                setOnLongClickListener {
                    if (shownSmsCode != null || showingSmsHint) return@setOnLongClickListener true
                    ClipboardHelper.lastEntity?.let {
                        AppUtils.launchClipEdit(context, it.id, ClipEditActivity.FROM_CLIPBOARD)
                    }
                    true
                }
            }
            clipboardUi.dismiss.setOnClickListener {
                dismissClipboardSuggestion()
            }
        }
    }

    private fun dismissClipboardSuggestion() {
        showingSmsHint = false
        if (shownSmsCode != null) {
            // A code that was used or dismissed is not offered again.
            SmsCodeStore.clear(context)
            shownSmsCode = null
        }
        clipboardTimeoutJob?.cancel()
        clipboardTimeoutJob = null
        isClipboardFresh = false
        evalAlwaysUiState()
    }

    private val candidateUi by lazy {
        CandidateUi(context, scope, candidate.view).apply {
            unrollButton.apply {
                onSwipe = swipeDownHideKeyboardCallback
            }
        }
    }

    private val tabUi by lazy {
        TabUi(context, scope)
    }

    private val barStateMachine =
        InputBarStateMachine.new {
            switchUiByState(it)
        }

    private fun initUnrollButton() {
        candidateUi.unrollButton.setOnClickListener {
            navigator.open(InputRoute.Candidates)
        }
        candidateUi.unrollButton.setIcon(R.drawable.ic_baseline_expand_more_24)
    }

    init {
        initUnrollButton()
        candidate.onCanExpandChanged = { enabled ->
            candidateUi.unrollButton.visibility = if (enabled) View.VISIBLE else View.INVISIBLE
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        barStateMachine.push(
            InputBarStateMachine.TransitionEvent.CandidatesUpdated,
            InputBarStateMachine.BooleanKey.CandidateEmpty to data.candidates.isEmpty(),
        )
    }

    private fun switchUiByState(state: InputBarStateMachine.State) {
        val index = state.ordinal
        if (view.displayedChild == index) return
        val new = view.getChildAt(index)
        if (new != tabUi.root) {
            tabUi.setBackButtonOnClickListener { }
            tabUi.setTitle("")
            tabUi.removeExternal()
        }
        view.displayedChild = index
    }

    val view by lazy {
        ViewAnimator(context).apply {
            background =
                scope.decorDrawable(
                    "candidate_background",
                    "candidate_border_color",
                    dp(theme.style.candidateBorder),
                    dp(theme.style.candidateBorderRound),
                )
            add(alwaysUi.root, lParams(matchParent, matchParent))
            add(candidateUi.root, lParams(matchParent, matchParent))
            add(tabUi.root, lParams(matchParent, matchParent))

            evalAlwaysUiState()
            ClipboardHelper.addOnUpdateListener(onClipboardUpdateListener)
            SmsCodeStore.addListener(onSmsCodeListener)
            syncToolbarOptionStates()
        }
    }

    fun setFloatingActive(active: Boolean) {
        alwaysUi.setFloatingActive(active)
    }

    /** Restyles the bar after a scheme switch without rebuilding its views. */
    fun refreshColors() {
        view.background =
            scope.decorDrawable(
                "candidate_background",
                "candidate_border_color",
                context.dp(theme.style.candidateBorder),
                context.dp(theme.style.candidateBorderRound),
            )
        alwaysUi.refreshColors()
        candidateUi.refreshColors()
        // the compact candidate rows live inside candidateUi and re-bind via the delegate
        candidate.refreshColors()
        tabUi.refreshColors()
    }

    override fun onStartInput(info: EditorInfo) {
        // A code that arrived while the keyboard was away is offered as soon as it opens.
        val pending = SmsCodeStore.fresh(context)
        if (pending != null) {
            if (pending.receivedAt != shownSmsAt) showSmsCode(pending)
        } else {
            showSmsPermissionHint()
        }
        evalAlwaysUiState()
    }

    /**
     * Binds the bar to the page on screen. The host calls this after a page was
     * shown, so the bar no longer depends on broadcast event ordering.
     */
    fun bindPage(page: InputPage?) {
        // Whether the bar is shown at all is the host's decision; here only its
        // contents are bound, so both happen in the same layout pass.
        val spec = page?.takeIf { it.showsBar }?.barSpec()
        if (spec == null) {
            barStateMachine.push(InputBarStateMachine.TransitionEvent.PageHidden)
            return
        }
        // Another page with a bar may have left its extra view behind; the
        // state machine only clears it when the bar leaves the tab state.
        tabUi.removeExternal()
        tabUi.setTitle(spec.title)
        tabUi.setBackButtonOnClickListener { navigator.back() }
        spec.external?.let { tabUi.addExternal(it, spec.showTitle) }
        barStateMachine.push(InputBarStateMachine.TransitionEvent.PageWithBarShown)
    }

    private val suggestionSize by lazy {
        Size(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(themedHeight))
    }

    private val directExecutor by lazy {
        Executor { it.run() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleInlineSuggestions(response: InlineSuggestionsResponse): Boolean {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            isInlineSuggestionPresent = false
            return true
        }
        var pinned: InlineSuggestion? = null
        val scrollable = mutableListOf<InlineSuggestion>()
        var extraPinnedCount = 0
        suggestions.forEach {
            if (it.info.isPinned) {
                if (pinned == null) {
                    pinned = it
                } else {
                    scrollable.add(extraPinnedCount++, it)
                }
            } else {
                scrollable.add(it)
            }
        }
        service.lifecycleScope.launch {
            alwaysUi.inlineSuggestionsUi.setPinnedView(
                pinned?.let { inflateInlineContentView(it) },
            )
        }
        service.lifecycleScope.launch {
            val views = scrollable.map { s ->
                service.lifecycleScope.async {
                    inflateInlineContentView(s)
                }
            }.awaitAll()
            alwaysUi.inlineSuggestionsUi.setScrollableViews(views)
        }
        isInlineSuggestionPresent = true
        evalAlwaysUiState()
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun inflateInlineContentView(suggestion: InlineSuggestion): InlineContentView? = suspendCancellableCoroutine { c ->
        // callback view might be null
        suggestion.inflate(context, suggestionSize, directExecutor) { v ->
            c.resume(v)
        }
    }

    /**
     * Seed the toolbar toggle buttons with the current value of their rime
     * options. Rime access stays here in the delegate: the buttons themselves
     * are pure views and only react to [updateButtonsStyle].
     */
    private fun syncToolbarOptionStates() {
        val options = alwaysUi.toggleOptions()
        if (options.isEmpty()) return
        rime.launchOnReady { api ->
            val states = options.associateWith { api.getRuntimeOption(it) }
            ContextCompat.getMainExecutor(context).execute {
                states.forEach { (option, enabled) ->
                    alwaysUi.updateButtonsStyle(option, enabled)
                }
            }
        }
    }

    override fun onRimeOptionUpdated(value: RimeMessage.OptionMessage.Data) {
        alwaysUi.updateButtonsStyle(value.option, value.value)
    }
}
