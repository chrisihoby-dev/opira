package org.opira.mobile.platform

import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSUserDefaults

/**
 * iOS implementation of [PreferenceStorage] backed by [NSUserDefaults].
 */
class IosPreferenceStorage(
    private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults,
) : PreferenceStorage {

    override fun getString(key: String, defaultValue: String?): String? =
        defaults.stringForKey(key) ?: defaultValue

    override fun setString(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        return if (defaults.objectForKey(key) != null) {
            defaults.boolForKey(key)
        } else {
            defaultValue
        }
    }

    override fun setBoolean(key: String, value: Boolean) {
        defaults.setBool(value, forKey = key)
    }

    override fun remove(key: String) {
        defaults.removeObjectForKey(key)
    }

    override fun clear() {
        val keys = defaults.dictionaryRepresentation().keys
        for (key in keys) {
            (key as? String)?.let { defaults.removeObjectForKey(it) }
        }
    }
}

actual val platformPreferenceModule: Module = module {
    single<PreferenceStorage> { IosPreferenceStorage() }
}
