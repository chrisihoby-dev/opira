package org.opira.mobile.platform

import android.content.Context
import android.content.SharedPreferences
import org.koin.core.module.Module
import org.koin.dsl.module

private const val PREFS_FILE_NAME = "opira_preferences"

/**
 * Android implementation of [PreferenceStorage] backed by [SharedPreferences].
 */
class AndroidPreferenceStorage(context: Context) : PreferenceStorage {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue) ?: defaultValue

    override fun setString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun setBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}

actual val platformPreferenceModule: Module = module {
    single<PreferenceStorage> { AndroidPreferenceStorage(get()) }
}
