/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core

import com.osfans.trime.BuildConfig
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.data.opencc.OpenCCDictManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.ime.core.InlinePreeditMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import timber.log.Timber
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes

/**
 * Rime JNI and instance methods
 *
 * @see [librime](https://github.com/rime/librime)
 */
class Rime :
    RimeApi,
    RimeLifecycleOwner {
    private val lifecycleRegistry = RimeLifecycleRegistry()
    override val lifecycle get() = lifecycleRegistry

    override val messageFlow = messageFlow_.asSharedFlow()

    override val isReady: Boolean
        get() = lifecycle.currentState == RimeLifecycle.State.READY

    override var schemaCached = RimeSchema(".default")
        private set

    override var statusCached = StatusProto()
        private set

    override var compositionCached = CompositionProto()
        private set

    override var hasMenu: Boolean = false
        private set

    override var paging: Boolean = false
        private set

    private val sharedInputState by AppPrefs.defaultInstance().general.sharedInputState

    /**
     * Client app the IME last asked for, null for the shared state. Kept across
     * a maintenance round so the session can be restored once Rime is usable.
     */
    private var requestedPkgName: String? = null

    /** Whether the requested editor must not learn; kept for restoration with [requestedPkgName]. */
    private var requestedPrivateMode = false

    /**
     * Session active in the native pool, or null when the native sessions were
     * dropped. A null [ActiveSession.target] is the shared session.
     */
    @Volatile
    private var activeSession: ActiveSession? = null

    /** ASCII mode to put back when the forced one is released. */
    private var asciiBeforeForce: Boolean? = null

    /** `app_options` of the deployed `default` config, loaded on first use. */
    private var appOptions: Map<String, Map<String, Boolean>>? = null

    private val dispatcher =
        RimeDispatcher(
            object : RimeDispatcher.RimeController {
                override fun nativeStartup() {
                    startRime(false)
                    lifecycleRegistry.emitEvent(RimeLifecycle.Event.ON_READY)
                }

                override fun nativeFinalize() {
                    exitRime()
                    onSessionsDropped()
                }
            },
        )

    private val lock = Mutex()

    private val inlinePreeditMode by AppPrefs.defaultInstance().general.inlinePreeditMode
    private val showAsciiSwitchTips by AppPrefs.defaultInstance().general.asciiSwitchTips

    private var asciiSwitchTipsJob: Job? = null
    private var isNullInputType = true
    private var lastAsciiTipsText = ""
    private var pagingMode = false

    init {
        if (lifecycle.currentState != RimeLifecycle.State.STOPPED) {
            throw IllegalStateException("Rime has already been created!")
        }
    }

    private suspend inline fun <T> withRimeContext(crossinline block: suspend () -> T): T = withContext(dispatcher) {
        block()
    }

    /**
     * Runs [block] on the rime thread with an active session, recreating the
     * requested one if a maintenance round dropped it. Returns [default] when
     * activation fails.
     */
    private suspend inline fun <T> withInputSession(default: T, crossinline block: suspend () -> T): T = withRimeContext {
        if (ensureInputSession()) block() else default
    }

    override suspend fun isEmpty(): Boolean = withInputSession(true) {
        getCurrentRimeSchema() == ".default" // 無方案
    }

    override suspend fun deploy() = lock.withLock {
        UserDataManager.sync()
        val deployFinished = CompletableDeferred<Boolean>()
        val deployHandler: (RimeMessage<*>) -> Unit = { message ->
            if (message is RimeMessage.DeployMessage) {
                when (message.data) {
                    RimeMessage.DeployMessage.State.Start -> Unit

                    RimeMessage.DeployMessage.State.Success -> {
                        deployFinished.complete(true)
                    }

                    RimeMessage.DeployMessage.State.Failure -> {
                        deployFinished.complete(false)
                    }
                }
            }
        }
        registerRimeMessageHandler(deployHandler)
        var engineRunning = false
        try {
            withRimeContext {
                exitRime()
                onSessionsDropped()
                startRime(true)
                engineRunning = true
            }
            val success =
                withContext(Dispatchers.IO) {
                    withTimeout(5.minutes) {
                        deployFinished.await()
                    }
                }
            check(success) { "Rime deploy failed" }
        } finally {
            if (engineRunning) withRimeContext { restoreRequestedSession() }
            unregisterRimeMessageHandler(deployHandler)
        }
    }

    override suspend fun updateConfig() = withRimeContext {
        exitRime()
        onSessionsDropped()
        startRime(false)
        restoreRequestedSession()
    }

    override suspend fun syncUserData(): Boolean = lock.withLock {
        UserDataManager.sync()
        // RimeSyncUserData schedules maintenance asynchronously and returns once the
        // worker is started. Wait for DeployMessage so callers (e.g. export) only
        // proceed after sync/<installation_id>/ has been written.
        val syncFinished = CompletableDeferred<Boolean>()
        val syncHandler: (RimeMessage<*>) -> Unit = { message ->
            if (message is RimeMessage.DeployMessage) {
                when (message.data) {
                    RimeMessage.DeployMessage.State.Success -> syncFinished.complete(true)
                    RimeMessage.DeployMessage.State.Failure -> syncFinished.complete(false)
                    else -> {}
                }
            }
        }
        registerRimeMessageHandler(syncHandler)
        val syncOk =
            try {
                val started =
                    withRimeContext {
                        try {
                            syncRimeUserData()
                        } finally {
                            onSessionsDropped()
                        }
                    }
                started && withContext(Dispatchers.IO) {
                    withTimeout(5.minutes) {
                        syncFinished.await()
                    }
                }
            } finally {
                unregisterRimeMessageHandler(syncHandler)
                withRimeContext { restoreRequestedSession() }
            }
        // Mirror the local user data dir back to the external tree, so the
        // userdb dumps written by the maintenance above are pushed out.
        return syncOk && UserDataManager.sync()
    }

    override suspend fun processKey(
        value: Int,
        modifiers: UInt,
        isVirtual: Boolean,
    ): Boolean = withInputSession(false) {
        processKeyInner(value, modifiers.toInt(), isVirtual)
    }

    override suspend fun processKey(
        value: KeyValue,
        modifiers: KeyModifiers,
        isVirtual: Boolean,
    ): Boolean = withInputSession(false) {
        processKeyInner(value.value, modifiers.toInt(), isVirtual)
    }

    override suspend fun simulateKeySequence(sequence: String): Boolean = withInputSession(false) {
        Timber.d("simulateKeySequence: $sequence")
        if (simulateRimeKeySequence(sequence)) {
            val commit = getRimeCommit()
            val input = getRimeRawInput()
            if (!commit.text.isNullOrEmpty() || input.isNotEmpty()) {
                emitResponse(commit)
                true
            } else {
                emitResponse(CommitProto(sequence))
                false
            }
        } else {
            false
        }.also { Timber.d("simulateKeySequence ${if (it) "success" else "failed"}") }
    }

    override suspend fun selectCandidate(idx: Int, global: Boolean): Boolean = withInputSession(false) {
        selectRimeCandidate(idx, global).also { emitResponse() }
    }

    override suspend fun deleteCandidate(idx: Int, global: Boolean): Boolean = withInputSession(false) {
        deleteRimeCandidate(idx, global).also { emitResponse() }
    }

    override suspend fun changeCandidatePage(backward: Boolean): Boolean = withInputSession(false) {
        changeRimeCandidatePage(backward).also { emitResponse() }
    }

    override suspend fun moveCursorPos(position: Int) = withInputSession(Unit) {
        setRimeCaretPos(position)
        emitResponse()
    }

    override suspend fun availableSchemata(): Array<SchemaItem> = withInputSession(emptyArray()) {
        getAvailableRimeSchemaList()
    }

    override suspend fun enabledSchemata(): Array<SchemaItem> = withInputSession(emptyArray()) {
        getSelectedRimeSchemaList()
    }

    override suspend fun setEnabledSchemata(schemaIds: Array<String>) = withInputSession(false) {
        selectRimeSchemas(schemaIds)
    }

    override suspend fun selectedSchemata(): Array<SchemaItem> = withInputSession(emptyArray()) {
        getRimeSchemaList()
    }

    override suspend fun selectedSchemaId(): String = withInputSession("") {
        getCurrentRimeSchema()
    }

    override suspend fun selectSchema(schemaId: String) = withInputSession(false) {
        selectRimeSchema(schemaId)
    }

    override suspend fun currentSchema(): RimeSchema = withInputSession(RimeSchema(".default")) {
        RimeSchema(getCurrentRimeSchema())
    }

    override suspend fun commitComposition(): Boolean = withInputSession(false) {
        commitRimeComposition().also { if (it) emitResponse() }
    }

    override suspend fun clearComposition() = withInputSession(Unit) {
        clearRimeComposition()
        emitResponse()
    }

    override suspend fun getRawInput(): String = withInputSession("") {
        getRimeRawInput()
    }

    override suspend fun setRuntimeOption(
        option: String,
        value: Boolean,
    ): Unit = withInputSession(Unit) {
        setRimeOption(option, value)
    }

    override suspend fun getRuntimeOption(option: String): Boolean = withInputSession(false) {
        getRimeOption(option)
    }

    override suspend fun activateSession(pkgName: String?, privateMode: Boolean) {
        withRimeContext { activateSessionInternal(pkgName, privateMode) }
    }

    override fun isSessionPending(pkgName: String?): Boolean {
        val active = activeSession
        return active == null || active.target != targetSessionOf(pkgName)
    }

    override suspend fun forceAsciiMode() = withInputSession(Unit) {
        if (asciiBeforeForce == null) asciiBeforeForce = getRimeOption(ASCII_MODE)
        if (!getRimeOption(ASCII_MODE)) setRimeOption(ASCII_MODE, true)
    }

    override suspend fun restoreAsciiMode(): Boolean = withInputSession(false) { restoreAsciiModeInternal() }

    override suspend fun setNullInputType(value: Boolean) = withRimeContext {
        isNullInputType = value
    }

    override suspend fun getCandidates(
        startIndex: Int,
        limit: Int,
    ): Array<CandidateProto> = withInputSession(emptyArray()) {
        getRimeCandidates(startIndex, limit)
    }

    override suspend fun setCandidatePagingMode(enabled: Boolean) = withInputSession(Unit) {
        pagingMode = enabled
        emitResponse()
    }

    // client app sessions

    private data class ActiveSession(val target: String?)

    /** Only per-app mode tells apps apart; otherwise every app shares a session. */
    private fun targetSessionOf(pkgName: String?): String? = if (sharedInputState.isPerApp()) pkgName else null

    private fun activateSessionInternal(pkgName: String?, privateMode: Boolean): Boolean {
        requestedPkgName = pkgName
        requestedPrivateMode = privateMode
        val target = targetSessionOf(pkgName)
        val active = activeSession
        if (active != null && active.target == target) {
            applyPrivateMode()
            return true
        }

        // The mode was forced for an editor of the session being left; undo it
        // there, before that session stops being the active one.
        restoreAsciiModeInternal()

        val label = target ?: "shared state"
        val result = activateRimeSession(target)
        if (result < 0) {
            // The previous session stays active, so the next focus tries again.
            Timber.w("Failed to activate session for $label")
            return false
        }
        activeSession = ActiveSession(target)
        if (result == SESSION_CREATED && target != null) {
            // A new session starts from what librime restored (user.yaml), so
            // the app's static overrides are all that is left to apply.
            setRimeProperty("client_app", target)
            appOptionsOf(target).forEach { (name, value) -> setRimeOption(name, value) }
        }
        applyPrivateMode()
        val action = if (result == SESSION_CREATED) "created" else "reused"
        Timber.d("Session for $label $action, pool=${rimeSessionCount()}")
        // Refresh the cached status the UI reads, and keep the mode-switch tip
        // from firing for something the user did not do.
        asciiSwitchTipsJob?.cancel()
        lastAsciiTipsText = asciiTipsText(getRimeStatus())
        emitResponse()
        return true
    }

    /**
     * Reads all of `app_options` once, when the first session needs it. A
     * deployed config is only rewritten while no session is alive, so it can be
     * kept until the sessions are dropped; a live session also pins librime's
     * own copy of the config anyway.
     */
    private fun appOptionsOf(pkgName: String): Map<String, Boolean> {
        val all = appOptions ?: loadAppOptions().also { appOptions = it }
        return all[pkgName].orEmpty()
    }

    private fun loadAppOptions(): Map<String, Map<String, Boolean>> = RimeConfig.openConfig("default").use { config ->
        config.getMap("app_options") { appPath ->
            config.getMap(appPath) { optionPath -> getBool(optionPath) }
        }
    }

    private fun restoreAsciiModeInternal(): Boolean {
        val restore = asciiBeforeForce ?: return false
        asciiBeforeForce = null
        if (getRimeOption(ASCII_MODE) != restore) setRimeOption(ASCII_MODE, restore)
        return true
    }

    private fun applyPrivateMode() {
        if (getRimeOption(PRIVATE_MODE) != requestedPrivateMode) {
            setRimeOption(PRIVATE_MODE, requestedPrivateMode)
        }
    }

    private fun onSessionsDropped() {
        activeSession = null
        // The sessions are gone, so there is nothing left to restore into; the
        // deployed configuration may have changed with them.
        asciiBeforeForce = null
        appOptions = null
    }

    private fun restoreRequestedSession() {
        activateSessionInternal(requestedPkgName, requestedPrivateMode)
    }

    private fun ensureInputSession(): Boolean {
        val active = activeSession
        if (active != null && active.target == targetSessionOf(requestedPkgName)) return true
        return activateSessionInternal(requestedPkgName, requestedPrivateMode)
    }

    private fun startRime(fullCheck: Boolean) {
        DataManager.sync()
        UserDataManager.ensureDefaultCustomConfig()
        val sharedDataDir = DataManager.sharedDataDir.absolutePath
        val userDataDir = UserDataManager.userDataDir.absolutePath
        Timber.d(
            """
            Starting rime with:
            sharedDataDir: $sharedDataDir
            userDataDir: $userDataDir
            fullCheck: $fullCheck
            """.trimIndent(),
        )
        startupRime(
            sharedDataDir,
            userDataDir,
            BuildConfig.BUILD_VERSION_NAME,
            fullCheck,
        )
    }

    private fun processKeyInner(value: Int, modifiers: Int, isVirtual: Boolean): Boolean {
        lastAsciiTipsText = asciiTipsText(getRimeStatus())
        val handled = processRimeKey(value, modifiers)
        emitResponse()
        if (!handled) {
            handleRimeMessage(
                10, // RimeMessage.MessageType.Key,
                arrayOf(value, modifiers, isVirtual),
            )
        }
        return handled
    }

    private fun asciiTipsText(status: StatusProto): String = when {
        status.isAsciiMode -> "En"

        status.schemaName.isNotEmpty() && !status.schemaName.startsWith('.') ->
            status.schemaName.take(2)

        else -> ""
    }

    private fun emitResponse(commit: CommitProto? = null) {
        val response = getRimeResponse(pagingMode)
        handleRimeMessage(4, arrayOf(commit ?: response.commit))
        handlePreedit(response.composition)
        if (response.composition.length <= 0 && lastAsciiTipsText != asciiTipsText(response.status)) {
            showAsciiSwitchTips(response.status)
        }
        when (val candidates = response.candidates) {
            is Candidates.Paged -> handleRimeMessage(7, arrayOf(candidates))
            is Candidates.Bulk -> handleRimeMessage(9, arrayOf(candidates))
        }
        handleRimeMessage(8, arrayOf(response.status))
    }

    private fun handlePreedit(composition: CompositionProto) {
        val mode = if (isNullInputType) {
            InlinePreeditMode.DISABLE
        } else {
            inlinePreeditMode
        }
        val inlinePreedit = when (mode) {
            InlinePreeditMode.DISABLE -> ""
            InlinePreeditMode.COMPOSING_TEXT -> composition.preedit ?: ""
            InlinePreeditMode.COMMIT_TEXT_PREVIEW -> composition.commitTextPreview ?: ""
        }
        val composition = if (mode == InlinePreeditMode.COMPOSING_TEXT) {
            CompositionProto()
        } else {
            composition
        }
        handleRimeMessage(5, arrayOf(inlinePreedit))
        handleRimeMessage(6, arrayOf(composition))
    }

    private fun handleRimeMessage(it: RimeMessage<*>) {
        when (it) {
            is RimeMessage.SchemaMessage -> {
                statusCached = getRimeStatus()
                schemaCached = RimeSchema(it.data.id)
            }

            is RimeMessage.OptionMessage -> {
                // Option change won't trigger response update
                val status = getRimeStatus()
                statusCached = status
                updateSchemaCached(status)
                if (it.data.option == "ascii_mode") {
                    showAsciiSwitchTips(status)
                }
            }

            is RimeMessage.DeployMessage -> {
                if (it.data == RimeMessage.DeployMessage.State.Start) {
                    OpenCCDictManager.buildOpenCCDict()
                }
            }

            is RimeMessage.CompositionMessage -> {
                val composition = it.data
                compositionCached = composition
            }

            is RimeMessage.PagedCandidatesMessage -> {
                val paged = it.data
                paging = paged.hasPrevPage
                hasMenu = paged.candidates.isNotEmpty()
            }

            is RimeMessage.BulkCandidatesMessage -> {
                hasMenu = it.data.candidates.isNotEmpty()
            }

            is RimeMessage.StatusMessage -> {
                statusCached = it.data
                updateSchemaCached(it.data)
            }

            else -> {}
        }
    }

    private fun updateSchemaCached(status: StatusProto) {
        val (schemaId, schemaName) = status
        // Engine response update won't send SchemaMessage, but usually update RimeStatus
        if (schemaId != schemaCached.schemaId) {
            schemaCached = RimeSchema(schemaId)
            // notify downstream consumers that schema has changed
            messageFlow_.tryEmit(
                RimeMessage.SchemaMessage(
                    SchemaItem(schemaId, schemaName),
                ),
            )
        }
    }

    private fun showAsciiSwitchTips(status: StatusProto) {
        if (!showAsciiSwitchTips) return
        val tipsText = asciiTipsText(status)
        if (tipsText.isEmpty()) return

        lastAsciiTipsText = tipsText

        val tips = CompositionProto(tipsText)
        messageFlow_.tryEmit(RimeMessage.CompositionMessage(tips))
        compositionCached = tips
        asciiSwitchTipsJob?.cancel()
        asciiSwitchTipsJob = lifecycleScope.launch {
            delay(1000L)
            // composition must be read on the rime thread, never on Default
            val composition = runCatching { withRimeContext { getRimeContext().composition } }
                .getOrNull() ?: return@launch
            handleRimeMessage(6, arrayOf(composition))
        }
    }

    /**
     * Start the native Rime dispatcher when storage is ready and the lifecycle is stopped.
     *
     * @return true when startup was accepted; false when storage is unavailable or the
     * lifecycle was not stopped.
     */
    fun startup(): Boolean {
        if (!UserDataManager.isStorageAvailable()) {
            Timber.w(
                "Skip starting rime: storage not available! (${UserDataManager.storageStateDescription()})",
            )
            return false
        }
        if (lifecycle.currentState != RimeLifecycle.State.STOPPED) {
            Timber.w("Skip starting rime: not at stopped state!")
            return false
        }
        registerRimeMessageHandler(::handleRimeMessage)
        lifecycleRegistry.emitEvent(RimeLifecycle.Event.ON_START)
        dispatcher.start()
        return true
    }

    fun finalize() {
        if (lifecycle.currentState != RimeLifecycle.State.READY) {
            Timber.w("Skip stopping rime: not at ready state!")
            return
        }
        lifecycleRegistry.emitEvent(RimeLifecycle.Event.ON_STOP)
        Timber.i("Rime finalize()")
        dispatcher.stop().let {
            if (it.isNotEmpty()) {
                Timber.w("${it.size} job(s) didn't get a chance to run!")
            }
        }
        lifecycleRegistry.emitEvent(RimeLifecycle.Event.ON_STOPPED)
        unregisterRimeMessageHandler(::handleRimeMessage)
    }

    companion object {
        /** `SessionPool::kActivateCreated` */
        private const val SESSION_CREATED = 2

        private const val ASCII_MODE = "ascii_mode"

        /** Runtime option checked by librime's memory gear to skip learning. */
        private const val PRIVATE_MODE = "private_mode"

        private val messageFlow_ =
            MutableSharedFlow<RimeMessage<*>>(
                extraBufferCapacity = 15,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )

        private val rimeMessageHandlers = CopyOnWriteArrayList<(RimeMessage<*>) -> Unit>()

        init {
            System.loadLibrary("rime_jni")
        }

        // init
        @JvmStatic
        external fun startupRime(
            sharedDir: String,
            userDir: String,
            versionName: String,
            fullCheck: Boolean,
        )

        @JvmStatic
        external fun exitRime()

        @JvmStatic
        external fun deployRimeSchemaFile(schemaFile: String): Boolean

        @JvmStatic
        external fun deployRimeConfigFile(
            fileName: String,
            versionKey: String,
        ): Boolean

        @JvmStatic
        external fun syncRimeUserData(): Boolean

        // session pool
        @JvmStatic
        external fun activateRimeSession(packageName: String?): Int

        @JvmStatic
        external fun rimeSessionCount(): Int

        // input
        @JvmStatic
        external fun processRimeKey(
            keycode: Int,
            mask: Int,
        ): Boolean

        @JvmStatic
        external fun commitRimeComposition(): Boolean

        @JvmStatic
        external fun clearRimeComposition()

        // output
        @JvmStatic
        external fun getRimeCommit(): CommitProto

        @JvmStatic
        external fun getRimeContext(): ContextProto

        @JvmStatic
        external fun getRimeStatus(): StatusProto

        // runtime options
        @JvmStatic
        external fun setRimeOption(
            option: String,
            value: Boolean,
        )

        @JvmStatic
        external fun getRimeOption(option: String): Boolean

        @JvmStatic
        external fun setRimeProperty(
            name: String,
            value: String,
        )

        @JvmStatic
        external fun getRimeSchemaList(): Array<SchemaItem>

        @JvmStatic
        external fun getCurrentRimeSchema(): String

        @JvmStatic
        external fun selectRimeSchema(schemaId: String): Boolean

        // testing
        @JvmStatic
        external fun simulateRimeKeySequence(keySequence: String): Boolean

        @JvmStatic
        external fun getRimeRawInput(): String

        @JvmStatic
        external fun getRimeCaretPos(): Int

        @JvmStatic
        external fun setRimeCaretPos(caretPos: Int)

        @JvmStatic
        external fun selectRimeCandidate(index: Int, global: Boolean): Boolean

        @JvmStatic
        external fun deleteRimeCandidate(index: Int, global: Boolean): Boolean

        @JvmStatic
        external fun changeRimeCandidatePage(backward: Boolean): Boolean

        @JvmStatic
        external fun getAvailableRimeSchemaList(): Array<SchemaItem>

        @JvmStatic
        external fun getSelectedRimeSchemaList(): Array<SchemaItem>

        @JvmStatic
        external fun selectRimeSchemas(schemaIds: Array<String>): Boolean

        @JvmStatic
        external fun getRimeCandidates(
            startIndex: Int,
            limit: Int,
        ): Array<CandidateProto>

        @JvmStatic
        external fun getRimeResponse(pagingMode: Boolean): RimeResponse

        @JvmStatic
        fun handleRimeMessage(
            type: Int,
            params: Array<Any>,
        ) {
            val message = RimeMessage.nativeCreate(type, params)
            Timber.d("Handling $message")
            rimeMessageHandlers.forEach { it.invoke(message) }
            messageFlow_.tryEmit(message)
        }

        private fun registerRimeMessageHandler(handler: (RimeMessage<*>) -> Unit) {
            if (rimeMessageHandlers.contains(handler)) return
            rimeMessageHandlers.add(handler)
        }

        private fun unregisterRimeMessageHandler(handler: (RimeMessage<*>) -> Unit) {
            rimeMessageHandlers.remove(handler)
        }
    }
}
