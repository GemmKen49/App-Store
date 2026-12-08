package com.personal.omnistore.data

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.FdroidApp
import com.personal.omnistore.core.FdroidIndexParser
import com.personal.omnistore.core.FdroidVersion
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.ManualOption
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.RemoteFile
import com.personal.omnistore.core.ResumableDownload
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.SignedEntry
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.TextFormat
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class FdroidSource(
    private val http: Http,
    private val repos: RepoStore,
    private val directory: File,
    private val abis: List<String>,
    private val sdk: Int,
) : AppSource {
    private data class Cache(val timestamp: Long, val syncedAt: Long, val apps: List<FdroidApp>)

    private val memory = ConcurrentHashMap<String, Cache>()
    private val mutex = Mutex()
    private val gson = Gson()

    // The suffix changes whenever the saved fields change, so old caches are rebuilt.
    private fun cacheFile(url: String): File {
        val name = Hashes.sha256(url.toByteArray())
        listOf("$name.json", "$name.v2.json").forEach { File(directory, it).delete() }
        return File(directory, "$name.v3.json")
    }

    private fun readCache(url: String): Cache? = memory[url] ?: runCatching {
        cacheFile(url).reader().use { gson.fromJson<Cache>(it, object : TypeToken<Cache>() {}.type) }
    }.getOrNull()?.also { memory[url] = it }

    fun forget(url: String) {
        memory.remove(url)
        cacheFile(url).delete()
    }

    /** Downloads the repository index, verifying its signature and checksum. */
    suspend fun sync(url: String): Int = mutex.withLock { download(url).apps.size }

    private suspend fun download(url: String): Cache = withContext(Dispatchers.IO) {
        val repo = requireNotNull(repos.find(url)) { "Repository is not configured: $url" }
        directory.mkdirs()
        val jar = File(directory, "entry.jar.tmp")
        val prefix = Hashes.sha256(url.toByteArray()).take(16) + "-"
        var index: File? = null
        try {
            // The small signed entry file must always be fetched fresh.
            jar.delete()
            ResumableDownload.discard(jar)
            http.download("$url/entry.jar", jar)
            val signed = SignedEntry.read(jar)
            val pinned = Hashes.normalizeFingerprint(repo.fingerprint)
            if (pinned.isNotEmpty() && pinned != signed.fingerprint) {
                throw SecurityException("${repo.name} is signed by an unexpected key: ${signed.fingerprint}")
            }
            val entry = FdroidIndexParser.entry(signed.json)
            val previous = readCache(url)
            if (previous != null && entry.timestamp < previous.timestamp) {
                throw SecurityException("${repo.name} served an older index than the one already saved")
            }
            val fresh = if (previous != null && entry.timestamp == previous.timestamp) {
                previous.copy(syncedAt = System.currentTimeMillis())
            } else {
                // Named after the checksum, so an interrupted index download continues only if unchanged.
                val name = prefix + entry.sha256.take(16) + ".tmp"
                directory.listFiles()
                    ?.filter { it.name.startsWith(prefix) && !it.name.startsWith(name) }
                    ?.forEach { it.delete() }
                val file = File(directory, name)
                index = file
                http.download("$url/${entry.indexPath.trimStart('/')}", file, entry.sha256)
                val apps = file.bufferedReader().use { FdroidIndexParser.parse(it, abis, sdk) }
                Cache(entry.timestamp, System.currentTimeMillis(), apps)
            }
            // Trust on first use for repositories added without a fingerprint.
            if (pinned.isEmpty()) repos.put(repo.copy(fingerprint = signed.fingerprint))
            cacheFile(url).writer().use { gson.toJson(fresh, it) }
            memory[url] = fresh
            fresh
        } finally {
            jar.delete()
            index?.delete()
        }
    }

    private suspend fun apps(url: String): List<FdroidApp> = mutex.withLock {
        val cached = withContext(Dispatchers.IO) { readCache(url) }
        if (cached != null && System.currentTimeMillis() - cached.syncedAt < MAX_AGE_MS) {
            cached.apps
        } else {
            download(url).apps
        }
    }

    override suspend fun search(query: String): List<SearchResult> {
        val results = mutableListOf<Pair<Int, SearchResult>>()
        var failure: Exception? = null
        for (repo in repos.repos.value) {
            val list = try {
                apps(repo.url)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: SecurityException) {
                // A bad signature or checksum must never be hidden by results from other repositories.
                throw error
            } catch (error: Exception) {
                failure = error
                continue
            }
            list.forEach { app ->
                val score = when {
                    app.name.equals(query, true) || app.packageName.equals(query, true) -> 0
                    app.name.startsWith(query, true) -> 1
                    app.name.contains(query, true) || app.packageName.contains(query, true) -> 2
                    app.summary.contains(query, true) -> 3
                    else -> return@forEach
                }
                results += score to SearchResult(
                    ref = AppRef(SourceType.FDROID, app.packageName, repo.url),
                    title = app.name,
                    subtitle = "${repo.name} · ${app.versionName} · ${app.summary}",
                    packageName = app.packageName,
                )
            }
        }
        if (results.isEmpty()) failure?.let { throw it }
        return results.sortedBy { it.first }.take(50).map { it.second }
    }

    override suspend fun latest(ref: AppRef): Release {
        val (url, app) = find(ref)
        return release(url, app.packageName, FdroidVersion(app.versionName, app.versionCode, app.apkPath, app.sha256, app.size))
    }

    override suspend fun details(ref: AppRef): AppDetails {
        val (url, app) = find(ref)
        fun address(path: String) = "$url/${path.trimStart('/')}"
        return AppDetails(
            title = app.name,
            packageName = app.packageName,
            developer = app.author.takeIf { it.isNotBlank() },
            description = listOf(app.summary, TextFormat.plain(app.description))
                .filter { it.isNotBlank() }.joinToString("\n\n").takeIf { it.isNotBlank() },
            changelog = TextFormat.plain(app.whatsNew).takeIf { it.isNotBlank() },
            iconUrl = app.iconPath.takeIf { it.isNotBlank() }?.let(::address),
            screenshots = app.screenshotPaths.map(::address),
            versionName = app.versionName,
            size = app.size.takeIf { it > 0 },
            permissions = app.permissions,
        )
    }

    private suspend fun find(ref: AppRef): Pair<String, FdroidApp> {
        val url = requireNotNull(ref.repoUrl) { "Missing repository" }
        val app = apps(url).firstOrNull { it.packageName == ref.id }
            ?: error("${ref.id} has no compatible version in this repository")
        return url to app
    }

    override suspend fun manualOptions(ref: AppRef): List<ManualOption> = find(ref).second.versions.map {
        ManualOption(
            "${Links.fileName(it.apkPath)} · code ${it.versionCode}",
            it.size.takeIf { size -> size > 0 },
            it.versionCode.toString(),
            it.versionName,
        )
    }

    override suspend fun resolveChoice(ref: AppRef, choice: String?): Release {
        if (choice == null) return resolve(ref)
        val (url, app) = find(ref)
        val version = app.versions.firstOrNull { it.versionCode.toString() == choice }
            ?: error("That version is no longer in the repository")
        return release(url, app.packageName, version)
    }

    private fun release(url: String, packageName: String, version: FdroidVersion) = Release(
        versionName = version.versionName,
        marker = version.versionCode.toString(),
        versionCode = version.versionCode,
        packageName = packageName,
        files = listOf(
            RemoteFile("$packageName.apk", "$url/${version.apkPath.trimStart('/')}", version.sha256, version.size),
        ),
    )

    /** Which configured repositories offer each of [packages]. Unreachable repositories are left out. */
    suspend fun offering(packages: Set<String>): Map<String, List<FdroidRepo>> {
        val found = mutableMapOf<String, MutableList<FdroidRepo>>()
        for (repo in repos.repos.value) {
            val list = try {
                apps(repo.url)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: SecurityException) {
                throw error
            } catch (_: Exception) {
                continue
            }
            list.filter { it.packageName in packages }
                .forEach { found.getOrPut(it.packageName) { mutableListOf() }.add(repo) }
        }
        return found
    }

    private companion object {
        const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    }
}
