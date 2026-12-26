package com.personal.omnistore

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.personal.omnistore.background.CheckScheduler
import com.personal.omnistore.background.Notifications
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Backup
import com.personal.omnistore.core.BackupData
import com.personal.omnistore.core.BackupRepo
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.ResumableDownload
import com.personal.omnistore.core.Retry
import com.personal.omnistore.core.Signatures
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.SpeedMeter
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus
import com.personal.omnistore.core.Versions
import com.personal.omnistore.core.ZipApks
import com.personal.omnistore.data.AppSettings
import com.personal.omnistore.data.AppSource
import com.personal.omnistore.data.DeviceProperties
import com.personal.omnistore.data.DirectSource
import com.personal.omnistore.data.Exporter
import com.personal.omnistore.data.FdroidRepo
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Raised when "Wi-Fi only" is on and the connection is metered. The download resumes later. */
class WaitingForWifi : IOException("Waiting for Wi-Fi (Wi-Fi only is on)")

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
    private val appContext = context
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
        if (text == null) fractionState.update { it - id }
    }

    private val fractionState = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** How far each running download is, from 0 to 1. */
    val fractions: StateFlow<Map<String, Float>> = fractionState.asStateFlow()

    /** Apps opened or saved without being added to "My apps". */
    val viewed = ConcurrentHashMap<String, TrackedApp>()

    fun appFor(key: String): TrackedApp? = tracked.find(key) ?: viewed[key]

    val secrets = SecureStore(context)
    val tracked = TrackedStore(context)
    val repos = RepoStore(context)
    val settings = AppSettings(context)
    val installed = InstalledApps(context)
    private val exporter = Exporter(context)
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

    private val permissionState = MutableStateFlow<Map<String, List<String>>>(emptyMap())

    /** Permissions read from downloaded files, for sources that do not list them. */
    val permissions: StateFlow<Map<String, List<String>>> = permissionState.asStateFlow()

    /** Downloads the newest release and reads its permissions. Installing afterwards reuses the files. */
    suspend fun inspect(app: TrackedApp, onProgress: (String) -> Unit) {
        val ref = app.ref
        val folder = folder(ref.key)
        withRetries(folder, onProgress) {
            onProgress("Looking up the latest version")
            val release = source(ref.source).resolve(ref)
            val files = download(ref.key, ref, release, folder, onProgress)
            val found = files.flatMap { installed.archivePermissions(it.absolutePath) }.distinct()
            permissionState.update { it + (ref.key to found) }
        }
    }

    /** Backup of the app list and repositories. */
    fun backup(): String = Backup.write(
        BackupData(
            apps = tracked.apps.value,
            repos = repos.repos.value.map { BackupRepo(it.url, it.name, it.fingerprint) },
            wifiOnly = settings.wifiOnly.value,
        ),
    )

    /** Adds what is missing; entries already here keep their current settings. */
    fun restore(text: String): String {
        val data = Backup.read(text)
        val newRepos = data.repos.filter { repos.find(it.url) == null }
        newRepos.forEach { repos.put(FdroidRepo(it.url, it.name, it.fingerprint)) }
        val newApps = data.apps.filter { tracked.find(it.ref.key) == null }
        newApps.forEach(tracked::add)
        if (data.wifiOnly) settings.setWifiOnly(true)
        val skipped = if (data.skipped > 0) ", ${data.skipped} unreadable entries skipped" else ""
        return "Restored ${newApps.size} app(s) and ${newRepos.size} repositories$skipped"
    }

    /** Several apps download at once, but Android's confirmation prompts are handled one at a time. */
    private val downloadSlots = Semaphore(PARALLEL_DOWNLOADS)
    private val installLock = Mutex()

    private val imageCache = File(appContext.cacheDir, "image_cache")

    private fun sizeOf(directory: File) = directory.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Space used by downloads and cached pictures. */
    fun storageUsed(): Long = sizeOf(downloads) + sizeOf(imageCache)

    /** Clears leftovers. Installs that are running or paused keep their files. False if busy saving. */
    fun clearStorage(): Boolean {
        val active = busyState.value.keys
        if (active.any { it.startsWith("save:") || it.startsWith("image:") || it.startsWith("file:") }) return false
        val keep = (queue.keys.value + active).map { Hashes.sha256(it.toByteArray()) }.toSet()
        downloads.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
        imageCache.deleteRecursively()
        return true
    }

    fun deleteDownloads(key: String) {
        folder(key).deleteRecursively()
    }

    private fun folder(key: String) = File(downloads, Hashes.sha256(key.toByteArray()))

    /**
     * Downloads the newest release, checks it is the expected app, hands it to Android and waits for
     * the result. Interrupted downloads are retried and continue where they stopped.
     */
    suspend fun install(app: TrackedApp, choice: String?, onProgress: (String) -> Unit) {
        val ref = app.ref
        val folder = folder(ref.key)
        var prepared: Pair<Release, List<File>>? = null
        withRetries(folder, onProgress) {
            onProgress(if (choice == null) "Looking up the latest version" else "Looking up that version")
            val release = source(ref.source).resolveChoice(ref, choice)
            prepared = release to download(ref.key, ref, release, folder, onProgress)
        }
        val (release, files) = requireNotNull(prepared)
        // Only the confirmation is one at a time; other downloads carry on while this one waits.
        if (installLock.isLocked) onProgress("Downloaded, waiting for the other installs to be confirmed")
        installLock.withLock { handOver(app, release, files, choice != null, onProgress) }
    }

    /** Downloads without installing and copies the files to the phone's Download folder. */
    suspend fun save(app: TrackedApp, choice: String?, taskId: String, onProgress: (String) -> Unit) {
        val ref = app.ref
        val folder = folder("save|${ref.key}|${choice.orEmpty()}")
        withRetries(folder, onProgress) {
            onProgress("Looking up the download")
            val release = source(ref.source).resolveChoice(ref, choice)
            val files = download(taskId, ref, release, folder, onProgress)
            onProgress("Saving")
            val saved = files.mapIndexed { index, file ->
                val original = release.files[index].name.removeSuffix(".apk")
                val name = "${app.title} ${release.versionName} $original".replace(Regex("[^A-Za-z0-9._ -]"), "_")
                exporter.toDownloads(file, "${name.take(120)}.apk")
            }
            folder.deleteRecursively()
            val text = if (saved.size == 1) "Saved to ${saved.first()}" else "Saved ${saved.size} APK parts to Download/AppManager"
            report(text)
            notifications.installResult(taskId, text)
        }
    }

    suspend fun saveImage(url: String) {
        val file = File(downloads, "image-${Hashes.sha256(url.toByteArray()).take(16)}")
        try {
            http.download(url, file)
            val (extension, type) = withContext(Dispatchers.IO) { imageType(file) }
            val where = withContext(Dispatchers.IO) { exporter.toPictures(file, "${file.name}.$extension", type) }
            report("Saved to $where")
        } finally {
            file.delete()
            ResumableDownload.discard(file)
        }
    }

    private fun imageType(file: File): Pair<String, String> {
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        return when {
            head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() -> "png" to "image/png"
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "jpg" to "image/jpeg"
            head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() -> "webp" to "image/webp"
            head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() -> "gif" to "image/gif"
            else -> throw IOException("That link is not a supported picture")
        }
    }

    private suspend fun withRetries(folder: File, onProgress: (String) -> Unit, block: suspend () -> Unit) {
        var attempt = 0
        var bytesBefore = 0L
        while (true) {
            try {
                block()
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                folder.deleteRecursively()
                throw error
            } catch (error: WaitingForWifi) {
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
        taskId: String,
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
        val sizes = release.files.map { it.size }
        val wholeSize = if (sizes.all { it != null }) sizes.sumOf { it ?: 0L } else null
        requireAllowedNetwork()
        val meter = SpeedMeter()
        var finished = 0L
        if (downloadSlots.availablePermits == 0) onProgress("Waiting for a free download slot")
        return downloadSlots.withPermit {
            release.files.mapIndexed { index, remote ->
                val target = File(folder, "$index-${Hashes.sha256(remote.name.toByteArray()).take(12)}.apk")
                val part = if (release.files.size > 1) " ${index + 1}/${release.files.size}" else ""
                http.download(remote.url, target, remote.sha256, ref.source == SourceType.PLAY) { done, total ->
                    val overall = if (wholeSize != null) finished + done else done
                    val size = wholeSize ?: total
                    meter.update(overall, size, System.nanoTime() / 1_000_000)?.let { sample ->
                        // The phone may have moved to mobile data since the download began.
                        if (done < total || total <= 0) requireAllowedNetwork()
                        sample.fraction?.let { value -> fractionState.update { it + (taskId to value) } }
                        onProgress("Downloading$part: ${sample.describe()}")
                    }
                }
                finished += target.length()
                target
            }
        }
    }

    private fun requireAllowedNetwork() {
        if (!settings.wifiOnly.value) return
        if (!isUnmetered()) throw WaitingForWifi()
    }

    private fun isUnmetered(): Boolean {
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    /** Installs an APK, or the best APK set inside a ZIP, that was opened with OmniStore. */
    suspend fun installLocal(uri: Uri, onProgress: (String) -> Unit) {
        val id = Hashes.sha256(uri.toString().toByteArray()).take(16)
        val app = TrackedApp(AppRef(SourceType.DIRECT, "file:$id"), "Opened file")
        val folder = folder(app.ref.key)
        val files = withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
            onProgress("Reading the file")
            val source = File(folder, "source")
            val input = requireNotNull(appContext.contentResolver.openInputStream(uri)) { "Could not read that file" }
            input.use { stream -> source.outputStream().use { stream.copyTo(it) } }
            unpack(source, folder)
        }
        val packages = files.mapNotNull { installed.archivePackageName(it.absolutePath) }.distinct()
        if (packages.size > 1) {
            deleteDownloads(app.ref.key)
            error("That archive holds several different apps")
        }
        installLock.withLock { handOver(app, Release(versionName = "file", marker = "file"), files, true, onProgress) }
    }

    private fun unpack(source: File, folder: File): List<File> {
        val names = try {
            ZipFile(source).use { zip -> zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList() }
        } catch (_: ZipException) {
            throw IOException("That file is not an APK or a ZIP archive")
        }
        if (ZipApks.isApk(names)) {
            val apk = File(folder, "0.apk")
            if (!source.renameTo(apk)) throw IOException("Could not prepare the file")
            return listOf(apk)
        }
        val chosen = ZipApks.choose(names, Build.SUPPORTED_ABIS.toList())
        if (chosen.isEmpty()) throw IOException("No APK found inside that archive")
        val files = ZipFile(source).use { zip ->
            chosen.mapIndexed { index, name ->
                val target = File(folder, "$index.apk")
                var total = 0L
                // Entry names are never used as paths, and the size is capped against zip bombs.
                zip.getInputStream(zip.getEntry(name)).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_UNPACKED_BYTES) throw IOException("That archive is too large")
                            output.write(buffer, 0, read)
                        }
                    }
                }
                target
            }
        }
        source.delete()
        return files
    }

    private suspend fun handOver(
        app: TrackedApp,
        release: Release,
        files: List<File>,
        pinned: Boolean,
        onProgress: (String) -> Unit,
    ) {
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
        val current = installed.info(found)
        val offered = files.firstNotNullOfOrNull { installed.archiveVersionCode(it.absolutePath) }
        if (current != null && offered != null && offered < current.versionCode) {
            error(
                "Android cannot install an older version over a newer one. Uninstall the app first " +
                    "(this deletes its data), then choose the version again. The download is kept.",
            )
        }
        if (current != null && Signatures.conflict(
                files.firstNotNullOfOrNull { installed.archiveSigners(it.absolutePath) },
                installed.installedSigners(found),
            )
        ) {
            error(
                "This APK is signed by a different developer or source than the installed $found, so Android " +
                    "would refuse the update. Install from the source it came from, or uninstall the app " +
                    "first (this deletes its data). The download is kept.",
            )
        }
        tracked.update(key) {
            if (pinned) {
                it.copy(packageName = found)
            } else {
                it.copy(
                    packageName = found,
                    latestMarker = release.marker,
                    latestVersionName = release.versionName,
                    latestVersionCode = release.versionCode,
                )
            }
        }
        fractionState.update { it - key }
        onProgress("Installing")
        val result = CompletableDeferred<Boolean>()
        installResults[key] = result
        try {
            installer.install(files, found, key, release.marker, pinned)
            onProgress("Waiting for Android, confirm the prompt or notification")
            // If nobody answers, the notification stays and the receiver still records a later answer.
            withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { result.await() }
        } finally {
            installResults.remove(key, result)
        }
    }

    /** Checks every tracked app. Anything that failed for a passing reason is retried in an hour. */
    suspend fun runCheck(manual: Boolean, onProgress: (String) -> Unit) {
        if (!manual && settings.nightlyWifiOnly.value && !isUnmetered()) {
            scheduler.checkFinished(false, "Waiting for Wi-Fi (nightly check is Wi-Fi only), retrying in an hour")
            return
        }
        scheduler.checkStarted()
        // Apps switched off for the nightly check are skipped by "Check now" too.
        fun wanted(app: TrackedApp) = !app.excluded
        val apps = tracked.apps.value.filter(::wanted)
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
        val updates = tracked.apps.value.filter(::wanted).filter {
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
        private const val PARALLEL_DOWNLOADS = 3
        private const val MAX_UNPACKED_BYTES = 3L * 1024 * 1024 * 1024
        const val CHECK_ALL = "check-all"
        private const val CONFIRM_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
