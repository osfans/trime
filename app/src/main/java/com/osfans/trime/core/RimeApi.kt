/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core

import kotlinx.coroutines.flow.SharedFlow

/** Input context to activate: client app session (null for shared) and learning privacy. */
data class InputContextRequest(
    val pkgName: String?,
    val privateMode: Boolean,
)

interface RimeApi {
    val messageFlow: SharedFlow<RimeMessage<*>>

    val isReady: Boolean

    val schemaCached: RimeSchema

    val statusCached: StatusProto

    val compositionCached: CompositionProto

    val hasMenu: Boolean

    val paging: Boolean

    suspend fun isEmpty(): Boolean

    /**
     * Makes the session of [InputContextRequest.pkgName] active, creating it
     * when needed, and applies [InputContextRequest.privateMode]. The request
     * is remembered for restoration after maintenance. A failure only logs:
     * the previous session stays active, so the next focus retries.
     */
    suspend fun activateSession(request: InputContextRequest)

    /**
     * Whether the session of [pkgName] still has to be activated, so the state
     * read now would be that of the previous one. Native-free, any thread.
     */
    fun isSessionPending(pkgName: String?): Boolean

    /**
     * Forces ASCII for an editor that requires it, remembering the mode to put
     * back. The saved mode belongs to the current session and is released when
     * that session is left, so it never leaks into another app.
     */
    suspend fun forceAsciiMode()

    /** Puts back the mode [forceAsciiMode] replaced; false when nothing was forced. */
    suspend fun restoreAsciiMode(): Boolean

    suspend fun deploy()

    suspend fun updateConfig()

    suspend fun syncUserData(): Boolean

    suspend fun processKey(
        value: Int,
        modifiers: UInt = 0u,
        isVirtual: Boolean = true,
    ): Boolean

    suspend fun processKey(
        value: KeyValue,
        modifiers: KeyModifiers,
        isVirtual: Boolean = true,
    ): Boolean

    suspend fun simulateKeySequence(
        sequence: String,
    ): Boolean

    suspend fun selectCandidate(idx: Int, global: Boolean): Boolean

    suspend fun deleteCandidate(idx: Int, global: Boolean): Boolean

    suspend fun changeCandidatePage(backward: Boolean): Boolean

    suspend fun moveCursorPos(position: Int)

    suspend fun availableSchemata(): Array<SchemaItem>

    suspend fun enabledSchemata(): Array<SchemaItem>

    suspend fun setEnabledSchemata(schemaIds: Array<String>): Boolean

    suspend fun selectedSchemata(): Array<SchemaItem>

    suspend fun selectedSchemaId(): String

    suspend fun selectSchema(schemaId: String): Boolean

    suspend fun currentSchema(): RimeSchema

    suspend fun commitComposition(): Boolean

    suspend fun clearComposition()

    suspend fun getRawInput(): String

    suspend fun setRuntimeOption(
        option: String,
        value: Boolean,
    )

    suspend fun getRuntimeOption(option: String): Boolean

    suspend fun setNullInputType(value: Boolean)

    suspend fun getCandidates(
        startIndex: Int,
        limit: Int,
    ): Array<CandidateProto>

    suspend fun setCandidatePagingMode(enabled: Boolean)
}
