/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core

import timber.log.Timber

/**
 * Owns a native pointer and guarantees it is released at most once.
 * Kept separate from [RimeConfig] so its lifecycle can be tested on the JVM.
 */
internal class NativeConfigHandle(
    initialPeer: Long,
    private val release: (Long) -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private var peer = initialPeer
    private var closed = false

    fun <T> withPeer(block: (Long) -> T): T = synchronized(lock) {
        check(!closed) { "RimeConfig is closed" }
        block(peer)
    }

    override fun close() {
        val handle = synchronized(lock) {
            if (closed) return
            closed = true
            peer.also { peer = 0L }
        }
        if (handle != 0L) release(handle)
    }
}

class RimeConfig private constructor(
    peer: Long,
) : AutoCloseable {
    private val handle = NativeConfigHandle(peer) { closeRimeConfig(it) }

    fun getInt(key: String) = handle.withPeer { getRimeConfigInt(it, key) }

    fun getString(key: String) = handle.withPeer { getRimeConfigString(it, key) }

    fun getBool(key: String): Boolean? = handle.withPeer { getRimeConfigBool(it, key) }

    /** Values of the members of the map at [key], for the ones non-null. */
    fun <V : Any> getMap(key: String, getMember: RimeConfig.(String) -> V?): Map<String, V> {
        val paths = handle.withPeer { getRimeConfigMapItemPath(it, key) }
        val values = LinkedHashMap<String, V>(paths.size)
        for (path in paths) {
            val value = getMember(this, path) ?: continue
            values[path.substringAfterLast('/')] = value
        }
        return values
    }

    fun <E : Any> getList(key: String, getAction: RimeConfig.(String) -> E?): List<E> {
        val paths = handle.withPeer { getRimeConfigListItemPath(it, key) }
        val values = ArrayList<E>(paths.size)
        for (path in paths) {
            val value = getAction(this, path)
            if (value == null) {
                Timber.w("Failed to get value '${getString(path)}' as expected on path '$path'")
                continue
            }
            values.add(value)
        }
        return values
    }

    fun setBool(key: String, value: Boolean) = handle.withPeer { setRimeConfigBool(it, key, value) }

    override fun close() = handle.close()

    companion object {
        fun openConfig(configId: String): RimeConfig = RimeConfig(openRimeConfig(configId))

        fun openUserConfig(configId: String): RimeConfig = RimeConfig(openRimeUserConfig(configId))

        fun openSchema(schemaId: String): RimeConfig = RimeConfig(openRimeSchema(schemaId))

        @JvmStatic
        private external fun openRimeConfig(configId: String): Long

        @JvmStatic
        private external fun openRimeUserConfig(configId: String): Long

        @JvmStatic
        private external fun openRimeSchema(schemaId: String): Long

        @JvmStatic
        private external fun getRimeConfigInt(peer: Long, key: String): Int?

        @JvmStatic
        private external fun getRimeConfigBool(peer: Long, key: String): Boolean?

        @JvmStatic
        private external fun getRimeConfigString(peer: Long, key: String): String?

        @JvmStatic
        private external fun getRimeConfigListItemPath(peer: Long, key: String): Array<String>

        @JvmStatic
        private external fun getRimeConfigMapItemPath(peer: Long, key: String): Array<String>

        @JvmStatic
        private external fun setRimeConfigBool(peer: Long, key: String, value: Boolean)

        @JvmStatic
        private external fun closeRimeConfig(peer: Long)
    }
}
