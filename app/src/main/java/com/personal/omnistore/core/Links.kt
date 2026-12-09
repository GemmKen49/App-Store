package com.personal.omnistore.core

import java.net.URI

object Links {
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val href = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val playId = Regex("/store/apps/details\\?id=([A-Za-z0-9_.]+)")

    const val FDROID_REPO = "https://f-droid.org/repo"
    const val IZZY_REPO = "https://apt.izzysoft.de/fdroid/repo"

    fun isPackageName(value: String) = packageName.matches(value)

    /** Turns a pasted URL into the matching source. Only HTTPS is accepted. */
    // First path parts on github.com that are site pages rather than a user or organisation.
    private val GITHUB_PAGES = setOf(
        "orgs", "topics", "features", "settings", "marketplace", "sponsors", "apps", "collections", "about",
        "pricing", "login", "explore", "notifications", "pulls", "issues", "search", "trending", "enterprise",
        "security", "new", "codespaces", "events", "sitemap", "site", "customer-stories", "solutions",
        "resources", "contact", "join", "signup", "users", "organizations", "stars", "watching", "readme",
    )

    fun classify(input: String, filter: String? = null): AppRef? {
        val text = input.trim()
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val cleanFilter = filter?.trim()?.takeIf { it.isNotEmpty() }
        val isApk = uri.path.orEmpty().endsWith(".apk", ignoreCase = true)

        if (host == "github.com" && parts.size >= 2 && !isApk && parts[0].lowercase() !in GITHUB_PAGES) {
            return AppRef(SourceType.GITHUB, "${parts[0]}/${parts[1].removeSuffix(".git")}", filter = cleanFilter)
        }
        if (host == "play.google.com") {
            val id = uri.query.orEmpty().split('&').firstOrNull { it.startsWith("id=") }?.removePrefix("id=")
            return id?.takeIf(::isPackageName)?.let { AppRef(SourceType.PLAY, it) }
        }
        val last = parts.lastOrNull()
        if (!isApk && last != null && isPackageName(last)) {
            if (host == "f-droid.org" && "packages" in parts) return AppRef(SourceType.FDROID, last, FDROID_REPO)
            if (host == "apt.izzysoft.de" && "apk" in parts) return AppRef(SourceType.FDROID, last, IZZY_REPO)
        }
        return AppRef(SourceType.DIRECT, text, filter = cleanFilter)
    }

    fun apkLinks(html: String, baseUrl: String): List<String> {
        val base = URI(baseUrl)
        return href.findAll(html)
            .map { it.groupValues[1].replace("&amp;", "&") }
            .mapNotNull { runCatching { base.resolve(it) }.getOrNull() }
            .filter { it.scheme == "https" && it.path.orEmpty().endsWith(".apk", ignoreCase = true) }
            .map { it.toString() }
            .distinct()
            .toList()
    }

    /** The public page for an app, used for sharing. */
    fun shareLink(ref: AppRef): String = when (ref.source) {
        SourceType.GITHUB -> "https://github.com/${ref.id}"
        SourceType.PLAY -> "https://play.google.com/store/apps/details?id=${ref.id}"
        SourceType.DIRECT -> ref.id
        SourceType.FDROID -> when (ref.repoUrl) {
            FDROID_REPO -> "https://f-droid.org/packages/${ref.id}/"
            IZZY_REPO -> "https://apt.izzysoft.de/fdroid/index/apk/${ref.id}"
            else -> "${ref.id} in ${ref.repoUrl}"
        }
    }

    fun fileName(url: String): String =
        runCatching { URI(url).path.substringAfterLast('/') }.getOrNull()?.takeIf { it.isNotBlank() } ?: "download.apk"

    /** Highest version-looking file name first, then the best match for this device. */
    fun newestApk(links: List<String>, deviceAbis: List<String>, filter: String?): String? {
        val usable = links.filter { ApkSelector.select(listOf(it), deviceAbis, filter, ::fileName) != null }
        if (usable.isEmpty()) return null
        fun versionPart(url: String) =
            Regex("\\d+(\\.\\d+)+").find(fileName(url))?.value.orEmpty()
        val newest = usable.map(::versionPart).maxWithOrNull(Versions::compare).orEmpty()
        return ApkSelector.select(usable.filter { versionPart(it) == newest }, deviceAbis, filter, ::fileName)
    }

    fun playSearchIds(html: String, limit: Int = 20): List<String> =
        playId.findAll(html).map { it.groupValues[1] }.filter(::isPackageName).distinct().take(limit).toList()
}
