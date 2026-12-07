package com.menachem.camdeck.data

import android.content.Context
import android.content.SharedPreferences
import com.menachem.camdeck.AppState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Settings storage. Everything is one JSON document so it can be exported and imported. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings
    val current: AppSettings get() = _settings.value

    fun init(context: Context) {
        sp = context.getSharedPreferences("camdeck", Context.MODE_PRIVATE)
        _settings.value = load()
    }

    private fun load(): AppSettings {
        val raw = sp.getString("settings", null) ?: return AppSettings()
        return try { AppSettings.fromJson(JSONObject(raw)) } catch (_: Exception) { AppSettings() }
    }

    /** Changes settings. Also counts as activity, so an idle timer doesn't close a screen mid-edit. */
    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        AppState.touch()
        sp.edit().putString("settings", next.toJson().toString()).apply()
    }

    fun getCache(key: String): String? = if (::sp.isInitialized) sp.getString("cache_$key", null) else null

    fun putCache(key: String, value: String) {
        if (::sp.isInitialized) sp.edit().putString("cache_$key", value).apply()
    }
}
