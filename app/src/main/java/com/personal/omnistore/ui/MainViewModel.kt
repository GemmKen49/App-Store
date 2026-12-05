package com.personal.omnistore.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.omnistore.AppContainer
import com.personal.omnistore.OmniApp
import com.personal.omnistore.background.TaskService
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus
import com.personal.omnistore.core.Versions
import com.personal.omnistore.data.FdroidRepo
import com.personal.omnistore.data.GitHubAuth
import com.personal.omnistore.data.GitHubSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchState(
    val source: SourceType = SourceType.GITHUB,
    val loading: Boolean = false,
    val searched: Boolean = false,
    val results: List<SearchResult> = emptyList(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as OmniApp).container

    val tracked = container.tracked.apps
    val repos = container.repos.repos
    val message = container.message

    private val searchState = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = searchState.asStateFlow()

    val busy = container.busy
    val queued = container.queue.keys
    val schedule = container.scheduler.state

    private val openAppsState = MutableStateFlow(false)
    val openAppsRequest: StateFlow<Boolean> = openAppsState.asStateFlow()

    fun requestOpenApps(open: Boolean = true) {
        openAppsState.value = open
    }

    /** Continues installs that were interrupted before the app was last closed. */
    fun resumeInstalls() {
        if (container.queue.keys.value.any { it !in container.busy.value }) {
            TaskService.start(getApplication(), TaskService.ACTION_RESUME)
        }
    }

    fun setNightlyCheck(enabled: Boolean) = container.scheduler.setEnabled(enabled)

    val canUseExactAlarms: Boolean get() = container.scheduler.canUseExactAlarms

    fun refreshSchedule() = container.scheduler.ensure()

    private val playState = MutableStateFlow(container.play.email.takeIf { container.play.isSignedIn })
    val playAccount: StateFlow<String?> = playState.asStateFlow()

    private var searchJob: Job? = null

    private val githubSignedInState = MutableStateFlow(container.secrets.get(GitHubSource.TOKEN) != null)
    val githubSignedIn: StateFlow<Boolean> = githubSignedInState.asStateFlow()

    /** Non-null while waiting for the user to approve the code on github.com. */
    private val githubCodeState = MutableStateFlow<GitHubAuth.DeviceCode?>(null)
    val githubCode: StateFlow<GitHubAuth.DeviceCode?> = githubCodeState.asStateFlow()

    val githubClientId: String get() = container.secrets.get(GITHUB_CLIENT_ID).orEmpty()

    private var githubJob: Job? = null

    fun dismissMessage() = container.report(null)

    fun status(app: TrackedApp): UpdateStatus =
        Versions.status(app, app.packageName?.let(container.installed::info))

    fun installedVersion(app: TrackedApp): String? =
        app.packageName?.let(container.installed::info)?.versionName

    private fun task(id: String, label: String, block: suspend () -> Unit) {
        if (id in container.busy.value) return
        container.setBusy(id, label)
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                container.report(describe(error))
            } finally {
                container.setBusy(id, null)
            }
        }
    }

    private fun describe(error: Throwable) = error.message ?: Errors.detail(error)

    fun selectSource(source: SourceType) {
        searchJob?.cancel()
        searchState.value = SearchState(source = source)
    }

    fun runSearch(query: String) {
        if (query.isBlank()) return
        val source = searchState.value.source
        searchJob?.cancel()
        searchState.value = SearchState(source = source, loading = true)
        searchJob = viewModelScope.launch {
            val results = try {
                container.source(source).search(query.trim())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                container.report(describe(error))
                emptyList()
            }
            searchState.value = SearchState(source = source, searched = true, results = results)
        }
    }

    private fun track(result: SearchResult): TrackedApp {
        container.tracked.add(TrackedApp(result.ref, result.title, result.packageName))
        return requireNotNull(container.tracked.find(result.ref.key))
    }

    fun add(result: SearchResult) {
        val app = track(result)
        check(app.ref)
        container.report("Added ${result.title}")
    }

    fun installResult(result: SearchResult) = install(track(result))

    /** Returns false when the text is not a usable HTTPS link or the filter is invalid. */
    fun addLink(url: String, filter: String): Boolean {
        if (filter.isNotBlank() && runCatching { Regex(filter) }.isFailure) {
            container.report("The file filter is not a valid regular expression")
            return false
        }
        val ref = Links.classify(url, filter)
        if (ref == null) {
            container.report("Paste a full https:// link")
            return false
        }
        val title = when (ref.source) {
            SourceType.DIRECT -> Links.fileName(ref.id)
            else -> ref.id.substringAfterLast('/')
        }
        add(SearchResult(ref, title, ref.id, ref.id.takeIf { ref.source == SourceType.PLAY || ref.source == SourceType.FDROID }))
        return true
    }

    fun check(ref: AppRef) = task(ref.key, "Checking") { container.check(ref) }

    fun checkAll() = TaskService.start(getApplication(), TaskService.ACTION_CHECK)

    fun install(app: TrackedApp) = TaskService.start(getApplication(), TaskService.ACTION_INSTALL, app.ref.key)

    fun cancelInstall(app: TrackedApp) = TaskService.start(getApplication(), TaskService.ACTION_CANCEL, app.ref.key)

    fun remove(app: TrackedApp) {
        if (app.ref.key in container.queue.keys.value) cancelInstall(app) else container.deleteDownloads(app.ref.key)
        container.tracked.remove(app.ref.key)
    }

    fun linkPackage(app: TrackedApp, packageName: String) {
        val name = packageName.trim()
        if (!Links.isPackageName(name)) {
            container.report("That is not a package name")
            return
        }
        container.tracked.update(app.ref.key) { it.copy(packageName = name, installedMarker = null) }
    }

    fun signInPlay(email: String, token: String) = task(PLAY, "Signing in") {
        container.play.signIn(email, token)
        playState.value = container.play.email
        container.report("Signed in to Google Play")
    }

    fun signOutPlay() = task(PLAY, "Signing out") {
        container.play.signOut()
        playState.value = null
    }

    fun signInWithGoogle(email: String, oauthToken: String) = task(PLAY, "Signing in") {
        val aasToken = container.googleAuth.exchange(email, oauthToken)
        container.play.signIn(email, aasToken)
        playState.value = container.play.email
        container.report("Signed in to Google Play")
    }

    fun startGitHubSignIn(clientId: String) {
        val id = clientId.trim()
        if (id.isEmpty()) return
        container.secrets.put(GITHUB_CLIENT_ID, id)
        githubJob?.cancel()
        githubJob = viewModelScope.launch {
            try {
                val code = container.githubAuth.start(id)
                githubCodeState.value = code
                saveGitHubToken(container.githubAuth.awaitToken(code))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                container.report(describe(error))
            }
            githubCodeState.value = null
        }
    }

    fun cancelGitHubSignIn() {
        githubJob?.cancel()
        githubCodeState.value = null
    }

    fun saveGitHubToken(token: String) {
        val clean = token.trim()
        container.secrets.put(GitHubSource.TOKEN, clean)
        container.github.resetLimits()
        githubSignedInState.value = clean.isNotEmpty()
        container.report(if (clean.isEmpty()) "Signed out of GitHub" else "Signed in to GitHub")
    }

    fun addRepo(url: String, fingerprint: String) {
        val clean = url.trim().substringBefore('?').trimEnd('/')
        val fromUrl = url.substringAfter("fingerprint=", "").substringBefore('&')
        val print = Hashes.normalizeFingerprint(fingerprint.ifBlank { fromUrl })
        if (!clean.startsWith("https://")) {
            container.report("Repository URL must start with https://")
            return
        }
        if (print.isNotEmpty() && !Regex("[0-9a-f]{64}").matches(print)) {
            container.report("A fingerprint is 64 hexadecimal characters")
            return
        }
        val name = clean.removePrefix("https://").substringBefore('/')
        container.repos.put(FdroidRepo(clean, name, print))
        syncRepo(clean)
    }

    fun syncRepo(url: String) = task(url, "Syncing") {
        val count = container.fdroid.sync(url)
        container.report("Repository synced: $count apps")
    }

    fun removeRepo(url: String) {
        container.repos.remove(url)
        container.fdroid.forget(url)
    }

    companion object {
        const val CHECK_ALL = AppContainer.CHECK_ALL
        const val PLAY = "play-account"
        private const val GITHUB_CLIENT_ID = "github.client"
    }
}
