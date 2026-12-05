package com.personal.omnistore.data

import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.RemoteFile
import com.personal.omnistore.core.SearchResult

/** A direct APK link, or a web page that lists APK links. */
class DirectSource(private val http: Http, private val abis: List<String>) : AppSource {
    override suspend fun search(query: String): List<SearchResult> = emptyList()

    override suspend fun details(ref: AppRef): AppDetails {
        val release = latest(ref)
        val file = release.files.first()
        val size = runCatching { http.head(file.url).length }.getOrNull()
        return AppDetails(title = Links.fileName(file.url), versionName = release.versionName, size = size)
    }

    override suspend fun latest(ref: AppRef): Release {
        val isApkPath = ref.id.substringBefore('?').endsWith(".apk", ignoreCase = true)
        val head = if (isApkPath) http.head(ref.id) else runCatching { http.head(ref.id) }.getOrNull()
        val isApk = isApkPath || head?.contentType?.startsWith(APK_TYPE) == true
        val url = if (isApk) {
            ref.id
        } else {
            Links.newestApk(Links.apkLinks(http.text(ref.id), ref.id), abis, ref.filter)
                ?: error("No compatible APK link found on that page")
        }
        val fingerprint = when {
            isApk -> head?.fingerprint.orEmpty()
            else -> runCatching { http.head(url).fingerprint }.getOrDefault("")
        }
        val name = Links.fileName(url)
        return Release(versionName = name, marker = "$url|$fingerprint", files = listOf(RemoteFile(name, url)))
    }

    private companion object {
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
