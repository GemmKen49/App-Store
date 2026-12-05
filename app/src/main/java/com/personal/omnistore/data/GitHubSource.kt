package com.personal.omnistore.data

import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.GitHubParser
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.SearchResult
import java.net.URLEncoder

class GitHubSource(
    private val http: Http,
    private val secrets: SecureStore,
    private val abis: List<String>,
) : AppSource {
    private fun headers(): Map<String, String> = buildMap {
        put("Accept", "application/vnd.github+json")
        secrets.get(TOKEN)?.let { put("Authorization", "Bearer $it") }
    }

    override suspend fun search(query: String): List<SearchResult> {
        val encoded = URLEncoder.encode("$query android in:name,description", "UTF-8")
        val json = http.text("$API/search/repositories?q=$encoded&per_page=25", headers())
        return GitHubParser.searchResults(json)
    }

    override suspend fun latest(ref: AppRef): Release {
        val json = http.text("$API/repos/${ref.id}/releases?per_page=15", headers())
        return GitHubParser.latestRelease(json, abis, ref.filter)
            ?: error("No stable release with a compatible APK in ${ref.id}")
    }

    companion object {
        const val TOKEN = "github.token"
        private const val API = "https://api.github.com"
    }
}
