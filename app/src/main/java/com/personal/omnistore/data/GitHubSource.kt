package com.personal.omnistore.data

import com.google.gson.Gson
import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.GitHubLimits
import com.personal.omnistore.core.GitHubParser
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.HttpException
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.ManualOption
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.RemoteFile
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.TextFormat
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * GitHub releases. To stay within the rate limit, replies are cached and revalidated with ETags.
 * When the API refuses anyway, update checks and installs fall back to the public release pages.
 */
class GitHubSource(
    private val http: Http,
    private val secrets: SecureStore,
    private val directory: File,
    private val abis: List<String>,
) : AppSource {
    private data class Cached(val etag: String?, val body: String, val fetchedAt: Long)

    private class RateLimited(val retryAt: Long, val stale: String?) : IOException(
        "GitHub rate limit reached. Try again in ${minutesUntil(retryAt)} min, or sign in to GitHub in Settings.",
    )

    private val gson = Gson()

    /** Separate limits apply to search and to everything else. */
    @Volatile private var searchBlockedUntil = 0L
    @Volatile private var coreBlockedUntil = 0L

    fun resetLimits() {
        searchBlockedUntil = 0L
        coreBlockedUntil = 0L
    }

    private fun headers(etag: String?): Map<String, String> = buildMap {
        put("Accept", "application/vnd.github+json")
        secrets.get(TOKEN)?.let { put("Authorization", "Bearer $it") }
        etag?.let { put("If-None-Match", it) }
    }

    private suspend fun api(url: String, isSearch: Boolean): String {
        val file = File(directory, Hashes.sha256(url.toByteArray()) + ".json")
        val cached = withContext(Dispatchers.IO) {
            runCatching { gson.fromJson(file.readText(), Cached::class.java) }.getOrNull()
        }
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.fetchedAt in 0 until FRESH_MS) return cached.body

        val blockedUntil = if (isSearch) searchBlockedUntil else coreBlockedUntil
        if (now < blockedUntil) throw RateLimited(blockedUntil, cached?.body)

        val reply = http.reply(url, headers(cached?.etag))
        if (reply.code == 304 && cached != null) {
            save(file, cached.copy(fetchedAt = now))
            return cached.body
        }
        if (reply.code in 200..299) {
            save(file, Cached(reply.etag, reply.body, now))
            return reply.body
        }
        val retryAt = GitHubLimits.retryAt(
            reply.code, reply.retryAfter, reply.rateRemaining, reply.rateReset, reply.body, now,
        )
        if (retryAt != null) {
            if (isSearch) searchBlockedUntil = retryAt else coreBlockedUntil = retryAt
            throw RateLimited(retryAt, cached?.body)
        }
        if (reply.code == 401) throw HttpException(401, "GitHub rejected the saved sign-in. Sign in again in Settings.")
        throw HttpException(reply.code, "HTTP ${reply.code} from GitHub")
    }

    private suspend fun save(file: File, value: Cached) = withContext(Dispatchers.IO) {
        runCatching {
            directory.mkdirs()
            file.writeText(gson.toJson(value))
        }
        Unit
    }

    override suspend fun search(query: String): List<SearchResult> {
        val encoded = URLEncoder.encode("$query android in:name,description", "UTF-8")
        val json = try {
            api("$API/search/repositories?q=$encoded&per_page=25", isSearch = true)
        } catch (limit: RateLimited) {
            limit.stale ?: throw limit
        }
        return GitHubParser.searchResults(json)
    }

    private fun releasesUrl(ref: AppRef) = "$API/repos/${ref.id}/releases?per_page=15"

    override suspend fun latest(ref: AppRef): Release {
        val json = try {
            api(releasesUrl(ref), isSearch = false)
        } catch (limit: RateLimited) {
            fromWeb(ref)?.let { return it }
            limit.stale ?: throw limit
        }
        return GitHubParser.latestRelease(json, abis, ref.filter)
            ?: error("No stable release with a compatible APK in ${ref.id}")
    }

    private suspend fun cachedApi(url: String): String = try {
        api(url, isSearch = false)
    } catch (limit: RateLimited) {
        limit.stale ?: throw limit
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    override suspend fun details(ref: AppRef): AppDetails {
        val info = optional { GitHubParser.repoInfo(cachedApi("$API/repos/${ref.id}")) }
        val readme = optional { GitHubParser.readme(cachedApi("$API/repos/${ref.id}/readme")) }
            ?: optional { http.text("https://raw.githubusercontent.com/${ref.id}/HEAD/README.md") }
        val releases = optional { cachedApi(releasesUrl(ref)) }
        val release = releases?.let { GitHubParser.latestRelease(it, abis, ref.filter) } ?: optional { latest(ref) }
        val notes = if (releases != null && release != null) {
            GitHubParser.releaseNotes(releases, release.versionName)
        } else {
            null
        }
        val description = listOfNotNull(info?.description, readme?.let(TextFormat::plain))
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        return AppDetails(
            title = info?.name ?: ref.id.substringAfter('/'),
            developer = info?.owner ?: ref.id.substringBefore('/'),
            description = description.takeIf { it.isNotBlank() }?.let(TextFormat::shorten),
            changelog = notes?.let(TextFormat::plain),
            iconUrl = info?.avatar,
            screenshots = readme
                ?.let { TextFormat.readmeImages(it, "https://raw.githubusercontent.com/${ref.id}/HEAD/") }
                .orEmpty(),
            versionName = release?.versionName,
            size = release?.files?.firstOrNull()?.size,
        )
    }

    override suspend fun manualOptions(ref: AppRef): List<ManualOption> =
        GitHubParser.apkOptions(cachedApi(releasesUrl(ref)))

    override suspend fun resolveChoice(ref: AppRef, choice: String?): Release {
        if (choice == null) return resolve(ref)
        val name = Links.fileName(choice)
        val tag = choice.substringBeforeLast('/').substringAfterLast('/')
        return Release(versionName = tag, marker = choice, files = listOf(RemoteFile(name, choice)))
    }

    private suspend fun fromWeb(ref: AppRef): Release? = try {
        val tag = GitHubParser.tagFromUrl(http.finalUrl("$WEB/${ref.id}/releases/latest"))
        if (tag == null) {
            null
        } else {
            val html = http.text("$WEB/${ref.id}/releases/expanded_assets/$tag")
            // "+" is literal in a path, so protect it from form decoding.
            val name = URLDecoder.decode(tag.replace("+", "%2B"), "UTF-8")
            GitHubParser.webRelease(ref.id, name, html, abis, ref.filter)
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    companion object {
        const val TOKEN = "github.token"
        private const val API = "https://api.github.com"
        private const val WEB = "https://github.com"
        private const val FRESH_MS = 5 * 60 * 1000L

        private fun minutesUntil(time: Long): Long =
            ((time - System.currentTimeMillis()).coerceAtLeast(0) + 59_999) / 60_000
    }
}
