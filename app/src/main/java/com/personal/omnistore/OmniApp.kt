package com.personal.omnistore

import android.app.Application
import android.content.Context
import android.os.Build
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.data.AppSource
import com.personal.omnistore.data.DeviceProperties
import com.personal.omnistore.data.DirectSource
import com.personal.omnistore.data.FdroidSource
import com.personal.omnistore.data.GitHubAuth
import com.personal.omnistore.data.GitHubSource
import com.personal.omnistore.data.GoogleAuth
import com.personal.omnistore.data.Http
import com.personal.omnistore.data.PlaySource
import com.personal.omnistore.data.RepoStore
import com.personal.omnistore.data.SecureStore
import com.personal.omnistore.data.TrackedStore
import com.personal.omnistore.install.ApkInstaller
import com.personal.omnistore.install.InstalledApps
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class OmniApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency wiring; the app is small enough not to need a DI library. */
class AppContainer(context: Context) {
    private val abis = Build.SUPPORTED_ABIS.toList()
    private val http = Http()
    private val downloads = File(context.cacheDir, "downloads")
    private val messageState = MutableStateFlow<String?>(null)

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

    /** Downloads the newest release, checks it is the expected app and hands it to Android. */
    suspend fun install(app: TrackedApp, onProgress: (String) -> Unit) {
        val ref = app.ref
        onProgress("Looking up the latest version")
        val release = source(ref.source).resolve(ref)
        val folder = File(downloads, com.personal.omnistore.core.Hashes.sha256(ref.key.toByteArray()))
        folder.deleteRecursively()
        try {
            val files = release.files.mapIndexed { index, remote ->
                val target = File(folder, "$index.apk")
                http.download(remote.url, target, remote.sha256) { percent ->
                    onProgress("Downloading ${index + 1}/${release.files.size}: $percent%")
                }
                target
            }
            val found = files.firstNotNullOfOrNull { installed.archivePackageName(it.absolutePath) }
                ?: error("The download is not a valid APK")
            val expected = release.packageName ?: app.packageName
            if (expected != null && expected != found) {
                throw SecurityException("Expected $expected but the download is $found")
            }
            tracked.update(ref.key) {
                it.copy(
                    packageName = found,
                    latestMarker = release.marker,
                    latestVersionName = release.versionName,
                    latestVersionCode = release.versionCode,
                )
            }
            onProgress("Installing")
            installer.install(files, found, ref.key, release.marker)
        } finally {
            folder.deleteRecursively()
        }
    }
}
