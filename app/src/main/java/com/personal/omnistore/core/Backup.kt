package com.personal.omnistore.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class BackupRepo(val url: String, val name: String, val fingerprint: String)

/** The app list and repositories. Sign-ins and tokens are never part of a backup. */
data class BackupData(
    val apps: List<TrackedApp>,
    val repos: List<BackupRepo>,
    val wifiOnly: Boolean = false,
    /** Entries that were unreadable and left out. */
    val skipped: Int = 0,
)

object Backup {
    private const val VERSION = 1
    private val repoPath = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
    private val fingerprint = Regex("[0-9a-f]{64}")

    fun write(data: BackupData): String = Gson().toJson(
        mapOf("omnistore" to VERSION, "apps" to data.apps, "repos" to data.repos, "wifiOnly" to data.wifiOnly),
    )

    /** A backup file may have been edited or come from elsewhere, so every entry is checked. */
    fun read(text: String): BackupData {
        val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
        require(root != null && root.long("omnistore") == VERSION.toLong()) { "That is not a backup from this app" }
        var skipped = 0
        fun <T> entries(name: String, convert: (JsonObject) -> T?): List<T> =
            root.array(name)?.mapNotNull { element ->
                val result = runCatching { convert(element.asJsonObject) }.getOrNull()
                if (result == null) skipped++
                result
            }.orEmpty()
        val apps = entries("apps", ::app)
        val repos = entries("repos", ::repo)
        return BackupData(apps, repos, root.flag("wifiOnly"), skipped)
    }

    private fun secure(url: String) = url.startsWith("https://") && url.none { it.isWhitespace() }

    private fun app(json: JsonObject): TrackedApp? {
        val ref = json.obj("ref") ?: return null
        val source = SourceType.valueOf(ref.string("source") ?: return null)
        val id = ref.string("id") ?: return null
        val repoUrl = ref.string("repoUrl")
        val filter = ref.string("filter")
        if (filter != null) Regex(filter)
        val valid = when (source) {
            SourceType.GITHUB -> repoPath.matches(id)
            SourceType.PLAY -> Links.isPackageName(id)
            SourceType.FDROID -> Links.isPackageName(id) && repoUrl != null && secure(repoUrl)
            SourceType.DIRECT -> secure(id)
        }
        if (!valid) return null
        return TrackedApp(
            ref = AppRef(source, id, repoUrl, filter),
            title = json.string("title")?.takeIf { it.isNotBlank() } ?: id,
            packageName = json.string("packageName")?.takeIf(Links::isPackageName),
            installedMarker = json.string("installedMarker"),
            latestMarker = json.string("latestMarker"),
            latestVersionName = json.string("latestVersionName"),
            latestVersionCode = json.long("latestVersionCode"),
            excluded = json.flag("excluded"),
            ignoredMarker = json.string("ignoredMarker"),
        )
    }

    private fun repo(json: JsonObject): BackupRepo? {
        val url = json.string("url")?.trimEnd('/')?.takeIf(::secure) ?: return null
        val print = json.string("fingerprint").orEmpty().lowercase()
        if (print.isNotEmpty() && !fingerprint.matches(print)) return null
        return BackupRepo(url, json.string("name") ?: url, print)
    }
}
