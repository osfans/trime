// SPDX-FileCopyrightText: 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.data.prefs

import android.content.SharedPreferences
import androidx.core.content.edit
import com.osfans.trime.util.WeakHashSet
import timber.log.Timber
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

open class PreferenceDelegate<T : Any>(
    val sharedPreferences: SharedPreferences,
    val key: String,
    val defaultValue: T,
) : ReadWriteProperty<Any?, T> {
    @Suppress("UNCHECKED_CAST")
    open fun getValue(): T = try {
        when (defaultValue) {
            is Int -> sharedPreferences.getInt(key, defaultValue)
            is Long -> sharedPreferences.getLong(key, defaultValue)
            is Float -> sharedPreferences.getFloat(key, defaultValue)
            is Boolean -> sharedPreferences.getBoolean(key, defaultValue)
            is String -> sharedPreferences.getString(key, defaultValue) ?: defaultValue
            else -> null
        } as T
    } catch (e: Exception) {
        // Never write to SharedPreferences from a getter: composables read delegates
        // during composition, where side effects and state writes are forbidden.
        Timber.w(e, "Corrupt preference value for %s", key)
        defaultValue
    }

    open fun setValue(value: T) {
        sharedPreferences.edit {
            when (value) {
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Boolean -> putBoolean(key, value)
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.map { it.toString() }.toHashSet())
            }
        }
    }

    open fun putValueTo(editor: SharedPreferences.Editor) {
        with(editor) {
            when (val value = getValue()) {
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Boolean -> putBoolean(key, value)
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.map { it.toString() }.toHashSet())
            }
        }
    }

    override fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): T = getValue()

    override fun setValue(
        thisRef: Any?,
        property: KProperty<*>,
        value: T,
    ) = setValue(value)

    interface Serializer<T : Any> {
        fun serialize(t: T): String

        fun deserialize(raw: String): T?
    }

    class SerializableDelegate<T : Any>(
        sharedPreferences: SharedPreferences,
        key: String,
        defaultValue: T,
        private val serializer: Serializer<T>,
    ) : PreferenceDelegate<T>(sharedPreferences, key, defaultValue) {
        override fun setValue(value: T) {
            sharedPreferences.edit { putString(key, serializer.serialize(value)) }
        }

        override fun getValue(): T = try {
            sharedPreferences.getString(key, null)?.let {
                serializer.deserialize(it)
            } ?: defaultValue
        } catch (e: Exception) {
            Timber.w(e, "Corrupt preference value for %s", key)
            defaultValue
        }
    }

    fun interface OnChangeListener<in T : Any> {
        fun onChange(
            key: String,
            value: T,
        )
    }

    private lateinit var listeners: MutableSet<OnChangeListener<T>>

    /**
     * **WARN:** No anonymous listeners, please **KEEP** the reference!
     *
     * You may need to reference the listener once outside of it's container's constructor,
     * to prevent R8 from removing the field;
     * or simply mark the listener with [@Keep][androidx.annotation.Keep] .
     */
    fun registerOnChangeListener(listener: OnChangeListener<T>) {
        if (!::listeners.isInitialized) {
            listeners = WeakHashSet()
        }
        listeners.add(listener)
    }

    fun unregisterOnChangeListener(listener: OnChangeListener<T>) {
        if (!::listeners.isInitialized || listeners.isEmpty()) return
        listeners.remove(listener)
    }

    fun notifyChange() {
        if (!::listeners.isInitialized || listeners.isEmpty()) return
        val newValue = getValue()
        listeners.forEach { it.onChange(key, newValue) }
    }
}

/**
 * Resolves the [PreferenceDelegate] on the first read instead of at property
 * construction time, so the preference store may still be uninitialized when
 * the property is declared.
 */
class LazyPreferenceDelegate<T : Any>(
    private val provider: () -> PreferenceDelegate<T>,
) : ReadWriteProperty<Any?, T> {
    private val delegate by lazy(LazyThreadSafetyMode.NONE) { provider() }

    override fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): T = delegate.getValue(thisRef, property)

    override fun setValue(
        thisRef: Any?,
        property: KProperty<*>,
        value: T,
    ) = delegate.setValue(thisRef, property, value)
}
