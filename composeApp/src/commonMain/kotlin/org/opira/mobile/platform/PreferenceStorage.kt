package org.opira.mobile.platform

import org.koin.core.module.Module

/**
 * Key-value persistent storage abstraction for multiplatform preferences.
 */
interface PreferenceStorage {
    fun getString(key: String, defaultValue: String? = null): String?
    fun setString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun setBoolean(key: String, value: Boolean)
    fun remove(key: String)
    fun clear()
}

/**
 * In-memory implementation of [PreferenceStorage] for testing and non-persistent environments.
 */
class InMemoryPreferenceStorage : PreferenceStorage {
    private val storage = mutableMapOf<String, Any>()

    override fun getString(key: String, defaultValue: String?): String? =
        (storage[key] as? String) ?: defaultValue

    override fun setString(key: String, value: String) {
        storage[key] = value
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        (storage[key] as? Boolean) ?: defaultValue

    override fun setBoolean(key: String, value: Boolean) {
        storage[key] = value
    }

    override fun remove(key: String) {
        storage.remove(key)
    }

    override fun clear() {
        storage.clear()
    }
}

/**
 * Target-specific Koin module providing a platform-backed [PreferenceStorage] singleton.
 */
expect val platformPreferenceModule: Module
