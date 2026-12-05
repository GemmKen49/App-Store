package com.personal.omnistore

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.personal.omnistore.background.CheckScheduler
import com.personal.omnistore.background.Notifications
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.Retry
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus
import com.personal.omnistore.core.Versions
import com.personal.omnistore.data.AppSource
import com.personal.omnistore.data.DeviceProperties
import com.personal.omnistore.data.DirectSource
import com.personal.omnistore.data.FdroidSource
import com.personal.omnistore.data.GitHubAuth
import com.personal.omnistore.data.GitHubSource
import com.personal.omnistore.data.GoogleAuth
import com.personal.omnistore.data.Http
import com.personal.omnistore.data.InstallQueue
import com.personal.omnistore.data.PlaySource
import com.personal.omnistore.data.RepoStore
import com.personal.omnistore.data.SecureStore
import com.personal.omnistore.data.TrackedStore
import com.personal.omnistore.install.ApkInstaller
import com.personal.omnistore.install.InstalledApps
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

class OmniApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.scheduler.ensure()
    }
}

/** Manual dependency wiring; the app is small enough not to need a DI library. */
class AppContainer(context: Context) {
    private val abis = Build.SUPPORTED_ABIS.toList()
    private val http = Http()
    // Not in the cache folder: Android may empty that, which would lose partial downloads.
    private val downloads = File(context.noBackupFilesDir, "downloads")
    private val messageState = MutableStateFlow<String?>(null)
    private val busyState = MutableStateFlow<Map<String, String>>(emptyMap())
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val queue = InstallQueue(context)
    val notifications = Notifications(context)
    val scheduler = CheckScheduler(context)
    val installResults = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    /** Progress text for each running task, keyed by app or task id. */
    val busy: StateFlow<Map<String, String>> = busyState.asStateFlow()

    fun setBusy(id: String, text: String?) {
        busyState.update { if (text == null) it - id else it + (id to text) }
    }

    val secrets = SecureStore(context)
    val tracked = TrackedStore(context)
    val repos = RepoStore(context)
    val installed = InstalledApps(context)
    private val installer = ApkInstaller(context)

    val github = GitHubSource(http, secrets, File(context.cacheDir, "github"), abis)
    val githubAuth = GitHubAuth(http)
    val googleAuth = GoogleAuth()
    val fdroid = FdroidSource(http, repos, File(context.filesDir, "fdroid"), abis, Build.VERSION.SDK_INT)
    val play = PlaySource(http, secrets, DeviceProperties(context))
    private val direct = DirectSource(http, abis)

    val message: StateFlow<String?> = messageState.asStateFlow()

    fun report(text: String?) {
        messageState.value = text
    }

    fun source(type: SourceType): AppSource = when (type) {
        SourceType.GITHUB -> github
        SourceType.FDROID -> fdroid
        SourceType.PLAY -> play
        SourceType.DIRECT -> direct
    }

    suspend fun check(ref: AppRef) {
        val release = source(ref.source).latest(ref)
        tracked.update(ref.key) {
            it.copy(
                packageName = release.packageName ?: it.packageName,
                latestMarker = release.marker,
                latestVersionName = release.versionName,
                latestVersionCode = release.versionCode,
            )
        }
    }

    fun deleteDownloads(key: String) {
        folder(key).deleteRecursively()
    }

    private fun folder(key: String) = File(downloads, Hashes.sha256(key.toByteArray()))

    /**
     * Downloads the newest release, checks it is the expected app, hands it to Android and waits for
     * the result. Interrupted downloads are retried and continue where they stopped.
     */
    suspend fun install(app: TrackedApp, onProgress: (String) -> Unit) {
        val ref = app.ref
        val folder = folder(ref.key)
        var attempt = 0
        var bytesBefore = 0L
        while (true) {
            try {
                onProgress("Looking up the latest version")
                val release = source(ref.source).resolve(ref)
                val files = download(ref, release, folder, onProgress)
                handOver(app, release, files, onProgress)
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                folder.deleteRecursively()
                throw error
            } catch (error: Exception) {
                if (!Retry.isTransient(error)) throw error
                val bytes = folder.listFiles()?.sumOf { it.length() } ?: 0L
                // Progress since the last failure earns a fresh set of retries.
                if (bytes > bytesBefore) attempt = 0
                bytesBefore = bytes
                val wait = Retry.DELAYS_SECONDS.getOrNull(attempt++) ?: throw error
                onProgress("Connection problem, retrying in $wait s")
                delay(wait * 1000)
            }
        }
    }

    private suspend fun download(
        ref: AppRef,
        release: Release,
        folder: File,
        onProgress: (String) -> Unit,
    ): List<File> {
        val note = File(folder, "release.txt")
        if (!note.exists() || note.readText() != release.marker) folder.deleteRecursively()
        folder.mkdirs()
        // A link without any server fingerprint may have changed, so finished files are fetched again.
        if (release.marker.endsWith("|")) folder.listFiles()?.filter { it.name.endsWith(".apk") }?.forEach { it.delete() }
        note.writeText(release.marker)
        return release.files.mapIndexed { index, remote ->
            val target = File(folder, "$index-${Hashes.sha256(remote.name.toByteArray()).take(12)}.apk")
            http.download(remote.url, target, remote.sha256, ref.source == SourceType.PLAY) { percent ->
                onProgress("Downloading ${index + 1}/${release.files.size}: $percent%")
            }
            target
        }
    }

    private suspend fun handOver(app: TrackedApp, release: Release, files: List<File>, onProgress: (String) -> Unit) {
        val key = app.ref.key
        val found = files.firstNotNullOfOrNull { installed.archivePackageName(it.absolutePath) }
        if (found == null) {
            deleteDownloads(key)
            error("The download is not a valid APK")
        }
        val expected = release.packageName ?: app.packageName
        if (expected != null && expected != found) {
            throw SecurityException("Expected $expected but the download is $found")
        }
        tracked.update(key) {
            it.copy(
                packageName = found,
                latestMarker = release.marker,
                latestVersionName = release.versionName,
                latestVersionCode = release.versionCode,
            )
        }
        onProgress("Installing")
        val result = CompletableDeferred<Boolean>()
        installResults[key] = result
        try {
            installer.install(files, found, key, release.marker)
            onProgress("Waiting for Android, confirm the prompt or notification")
            // If nobody answers, the notification stays and the receiver still records a later answer.
            withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { result.await() }
        } finally {
            installResults.remove(key, result)
        }
    }

    /** Checks every tracked app. Anything that failed for a passing reason is retried in an hour. */
    suspend fun runCheck(onProgress: (String) -> Unit) {
        scheduler.checkStarted()
        val apps = tracked.apps.value
        var retryable = 0
        val problems = mutableListOf<String>()

        fun record(title: String, error: Throwable) {
            if (Retry.isTransient(error) || !isOnline()) {
                retryable++
            } else {
                problems += "$title: ${error.message ?: Errors.detail(error)}"
            }
        }

        val brokenRepos = mutableMapOf<String, Exception>()
        apps.filter { it.ref.source == SourceType.FDROID }.mapNotNull { it.ref.repoUrl }.distinct().forEach { url ->
            onProgress("Refreshing repositories")
            try {
                fdroid.sync(url)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                brokenRepos[url] = error
            }
        }
        apps.forEachIndexed { index, app ->
            onProgress("Checking ${index + 1}/${apps.size}")
            val broken = app.ref.repoUrl?.let(brokenRepos::get)
            if (broken != null) {
                record(app.title, broken)
                return@forEachIndexed
            }
            try {
                check(app.ref)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                record(app.title, error)
            }
        }
        val updates = tracked.apps.value.filter {
            Versions.status(it, it.packageName?.let(installed::info)) == UpdateStatus.UPDATE_AVAILABLE
        }
        val summary = buildString {
            append("${updates.size} update(s) available")
            if (retryable > 0) append(". $retryable app(s) not reachable, retrying in an hour")
            if (problems.isNotEmpty()) append(". ${problems.size} problem(s): ${problems.first()}")
        }
        scheduler.checkFinished(retryable == 0, summary)
        notifications.updates(
            names = updates.map { "${it.title} ${it.latestVersionName.orEmpty()}" },
            signature = (updates.map { "${it.ref.key}@${it.latestMarker}" } + problems).sorted().joinToString(),
            complete = retryable == 0,
            problems = problems,
        )
        report(summary)
    }

    private fun isOnline(): Boolean {
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    companion object {
        const val CHECK_ALL = "check-all"
        private const val CONFIRM_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
