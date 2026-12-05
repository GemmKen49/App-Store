package com.personal.omnistore.core

import com.google.gson.JsonParser

object GitHubParser {
    /** Returns the newest stable release that has an APK suitable for this device. */
    fun latestRelease(json: String, deviceAbis: List<String>, filter: String?): Release? {
        for (element in JsonParser.parseString(json).asJsonArray) {
            val release = element.asJsonObject
            if (release.flag("draft") || release.flag("prerelease")) continue
            val tag = release.string("tag_name") ?: continue
            val assets = release.array("assets")?.map { it.asJsonObject }.orEmpty()
            val asset = ApkSelector.select(assets, deviceAbis, filter) { it.string("name").orEmpty() } ?: continue
            val url = asset.string("browser_download_url") ?: continue
            val digest = asset.string("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            return Release(
                versionName = tag,
                marker = tag,
                files = listOf(RemoteFile(asset.string("name").orEmpty(), url, digest, asset.long("size"))),
            )
        }
        return null
    }

    /** The tag from a ".../releases/tag/<tag>" address, still URL encoded. */
    fun tagFromUrl(url: String): String? =
        url.substringAfter("/releases/tag/", "").substringBefore('?').takeIf { it.isNotEmpty() }

    /** Reads the asset list from GitHub's web page, used when the API is rate limited. */
    fun webRelease(repo: String, tag: String, html: String, deviceAbis: List<String>, filter: String?): Release? {
        val links = Links.apkLinks(html, "https://github.com/")
            .filter { it.startsWith("https://github.com/$repo/releases/download/", ignoreCase = true) }
        val url = ApkSelector.select(links, deviceAbis, filter, Links::fileName) ?: return null
        return Release(versionName = tag, marker = tag, files = listOf(RemoteFile(Links.fileName(url), url)))
    }

    fun searchResults(json: String): List<SearchResult> =
        JsonParser.parseString(json).asJsonObject.array("items")?.mapNotNull { element ->
            val repo = element.asJsonObject
            val fullName = repo.string("full_name") ?: return@mapNotNull null
            SearchResult(
                ref = AppRef(SourceType.GITHUB, fullName),
                title = repo.string("name") ?: fullName,
                subtitle = listOfNotNull(fullName, repo.string("description")).joinToString(" · "),
            )
        }.orEmpty()
}
