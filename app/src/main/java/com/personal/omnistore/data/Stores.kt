package com.personal.omnistore.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.TrackedApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FdroidRepo(
    val url: String,
    val name: String,
    /** SHA-256 of the signing certificate. Blank until first sync for repos added without one. */
    val fingerprint: String,
)

class TrackedStore(context: Context) {
    private val prefs = context.getSharedPreferences("tracked", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val state = MutableStateFlow(load())
    val apps: StateFlow<List<TrackedApp>> = state.asStateFlow()

    private fun load(): List<TrackedApp> = runCatching {
        val type = object : TypeToken<List<TrackedApp>>() {}.type
        gson.fromJson<List<TrackedApp>>(prefs.getString(KEY, "[]"), type)
    }.getOrNull().orEmpty()

    private fun save(list: List<TrackedApp>) {
        state.value = list
        prefs.edit().putString(KEY, gson.toJson(list)).apply()
    }

    fun find(key: String): TrackedApp? = state.value.firstOrNull { it.ref.key == key }

    @Synchronized
    fun add(app: TrackedApp) {
        if (find(app.ref.key) == null) save(state.value + app)
    }

    @Synchronized
    fun update(key: String, change: (TrackedApp) -> TrackedApp) {
        save(state.value.map { if (it.ref.key == key) change(it) else it })
    }

    @Synchronized
    fun remove(key: String) {
        save(state.value.filterNot { it.ref.key == key })
    }

    private companion object {
        const val KEY = "apps"
    }
}

/** Installs that have been asked for and not yet finished. Survives restarts. */
class InstallQueue(context: Context) {
    private val prefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getStringSet(KEY, emptySet()).orEmpty().toSet())
    val keys: StateFlow<Set<String>> = state.asStateFlow()

    /** The particular version asked for, or null for the newest. */
    fun choice(key: String): String? = prefs.getString(CHOICE + key, null)

    @Synchronized
    fun add(key: String, choice: String? = null) {
        state.value = state.value + key
        prefs.edit().putStringSet(KEY, state.value).putString(CHOICE + key, choice).apply()
    }

    @Synchronized
    fun remove(key: String) {
        state.value = state.value - key
        prefs.edit().putStringSet(KEY, state.value).remove(CHOICE + key).apply()
    }

    private companion object {
        const val KEY = "keys"
        const val CHOICE = "choice:"
    }
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val wifiState = MutableStateFlow(prefs.getBoolean(WIFI_ONLY, false))
    val wifiOnly: StateFlow<Boolean> = wifiState.asStateFlow()
    private val nightlyState = MutableStateFlow(prefs.getBoolean(NIGHTLY_WIFI_ONLY, false))
    val nightlyWifiOnly: StateFlow<Boolean> = nightlyState.asStateFlow()

    fun setNightlyWifiOnly(value: Boolean) {
        nightlyState.value = value
        prefs.edit().putBoolean(NIGHTLY_WIFI_ONLY, value).apply()
    }

    fun setWifiOnly(value: Boolean) {
        wifiState.value = value
        prefs.edit().putBoolean(WIFI_ONLY, value).apply()
    }

    private companion object {
        const val WIFI_ONLY = "wifiOnly"
        const val NIGHTLY_WIFI_ONLY = "nightlyWifiOnly"
    }
}

class RepoStore(context: Context) {
    private val prefs = context.getSharedPreferences("repos", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val state = MutableStateFlow(load())
    val repos: StateFlow<List<FdroidRepo>> = state.asStateFlow()

    private fun load(): List<FdroidRepo> {
        val saved = prefs.getString(KEY, null) ?: return DEFAULTS
        return runCatching {
            val type = object : TypeToken<List<FdroidRepo>>() {}.type
            gson.fromJson<List<FdroidRepo>>(saved, type)
        }.getOrNull() ?: DEFAULTS
    }

    private fun save(list: List<FdroidRepo>) {
        state.value = list
        prefs.edit().putString(KEY, gson.toJson(list)).apply()
    }

    fun find(url: String): FdroidRepo? = state.value.firstOrNull { it.url == url }

    @Synchronized
    fun put(repo: FdroidRepo) {
        val exists = find(repo.url) != null
        save(if (exists) state.value.map { if (it.url == repo.url) repo else it } else state.value + repo)
    }

    @Synchronized
    fun remove(url: String) {
        save(state.value.filterNot { it.url == url })
    }

    private companion object {
        const val KEY = "repos"
        val DEFAULTS = listOf(
            FdroidRepo(Links.FDROID_REPO, "F-Droid", "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"),
            FdroidRepo(Links.IZZY_REPO, "IzzyOnDroid", "3bf0d6abfeae2f401707b6d966be743bf0eee49c2561b9ba39073711f628937a"),
        )
    }
}
