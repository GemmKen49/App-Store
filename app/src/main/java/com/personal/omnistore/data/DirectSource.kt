package com.personal.omnistore.data

import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.ManualOption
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

    /** Every APK a page links to; a direct APK link has only itself. */
    override suspend fun manualOptions(ref: AppRef): List<ManualOption> {
        val release = latest(ref)
        val newest = release.files.first().url
        if (newest == ref.id) return listOf(ManualOption(release.versionName, null, null))
        return Links.apkLinks(http.text(ref.id), ref.id).map {
            ManualOption(
                Links.fileName(it),
                null,
                it.takeUnless { url -> url == newest },
                Regex("\\d+(\\.\\d+)+").find(Links.fileName(it))?.value.orEmpty(),
            )
        }
    }

    override suspend fun resolveChoice(ref: AppRef, choice: String?): Release =
        if (choice == null) resolve(ref) else releaseFor(choice, runCatching { http.head(choice).fingerprint }.getOrDefault(""))

    private fun releaseFor(url: String, fingerprint: String): Release {
        val name = Links.fileName(url)
        return Release(versionName = name, marker = "$url|$fingerprint", files = listOf(RemoteFile(name, url)))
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
        return releaseFor(url, fingerprint)
    }

    private companion object {
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
