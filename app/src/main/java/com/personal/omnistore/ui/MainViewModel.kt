package com.personal.omnistore.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.omnistore.AppContainer
import com.personal.omnistore.OmniApp
import com.personal.omnistore.background.TaskService
import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.ManualOption
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus
import com.personal.omnistore.core.Versions
import com.personal.omnistore.data.FdroidRepo
import com.personal.omnistore.data.GitHubAuth
import com.personal.omnistore.data.GitHubSource
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DetailState(
    /** The app as shown; for apps not in "My apps" this is a temporary record. */
    val app: TrackedApp,
    val loading: Boolean = true,
    val details: AppDetails? = null,
    val error: String? = null,
    /** Non-null while a list of versions or files is open; empty while it loads. */
    val options: List<ManualOption>? = null,
    val optionsLoading: Boolean = false,
    /** True for version history (choosing installs), false for manual download (choosing saves). */
    val optionsInstall: Boolean = false,
)

/** An installed app that at least one source offers. The first of [refs] is suggested. */
data class ImportItem(val packageName: String, val label: String, val refs: List<Pair<String, AppRef>>)

data class ImportState(
    val loading: Boolean = true,
    val items: List<ImportItem> = emptyList(),
    /** Chosen source for each ticked package. */
    val selected: Map<String, AppRef> = emptyMap(),
    val notes: List<String> = emptyList(),
)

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

    /** Installs an APK or ZIP that another app opened or shared with OmniStore. */
    fun installFile(uri: Uri) {
        val id = "file:${uri.hashCode()}"
        task(id, "Installing file") {
            container.report("Preparing the install")
            container.installLocal(uri) { container.setBusy(id, it) }
        }
    }

    /** A link that another app opened or shared. Pages that are not an app are refused when [directOk] is false. */
    fun openSharedLink(text: String, directOk: Boolean): Boolean {
        val url = Regex("https://\\S+").find(text)?.value
        val ref = url?.let { Links.classify(it) }
        if (url == null || ref == null || (ref.source == SourceType.DIRECT && !directOk)) {
            // A link opened from a browser is handed back to it, so only shared text needs a message.
            if (directOk) container.report("OmniStore can't open that link")
            return false
        }
        return openLink(url, "")
    }

    private val storageTick = MutableStateFlow(0)
    val storageChanged: StateFlow<Int> = storageTick.asStateFlow()

    suspend fun storageUsed(): Long = withContext(Dispatchers.IO) { container.storageUsed() }

    fun clearStorage() {
        viewModelScope.launch {
            val cleared = withContext(Dispatchers.IO) { container.clearStorage() }
            container.report(if (cleared) "Cleared downloads and cached pictures" else "Wait for saves to finish first")
            storageTick.update { it + 1 }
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

    val fractions = container.fractions

    private val detailState = MutableStateFlow<DetailState?>(null)
    val detail: StateFlow<DetailState?> = detailState.asStateFlow()
    private var detailJob: Job? = null

    fun open(result: SearchResult) {
        open(container.tracked.find(result.ref.key) ?: TrackedApp(result.ref, result.title, result.packageName))
    }

    fun open(app: TrackedApp) {
        val key = app.ref.key
        if (container.tracked.find(key) == null) container.viewed[key] = app
        detailJob?.cancel()
        detailState.value = DetailState(app)
        detailJob = viewModelScope.launch {
            var failure: String? = null
            suspend fun <T> attempt(block: suspend () -> T): T? = try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure = describe(error)
                null
            }
            val source = container.source(app.ref.source)
            // Off the main thread, because tidying a long description takes a moment.
            val details = attempt { withContext(Dispatchers.Default) { source.details(app.ref) } }
            val release = attempt { source.latest(app.ref) }
            var current = container.appFor(key) ?: app
            current = current.copy(
                title = details?.title?.takeIf { app.ref.source != SourceType.DIRECT } ?: current.title,
                packageName = details?.packageName ?: release?.packageName ?: current.packageName,
                latestMarker = release?.marker ?: current.latestMarker,
                latestVersionName = release?.versionName ?: current.latestVersionName,
                latestVersionCode = release?.versionCode ?: current.latestVersionCode,
            )
            if (container.tracked.find(key) != null) {
                container.tracked.update(key) {
                    it.copy(
                        packageName = current.packageName,
                        latestMarker = current.latestMarker,
                        latestVersionName = current.latestVersionName,
                        latestVersionCode = current.latestVersionCode,
                    )
                }
            } else {
                container.viewed[key] = current
            }
            detailState.update { it?.copy(app = current, loading = false, details = details, error = failure) }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        detailState.value = null
    }

    /** Opens the list of versions or files: to install one, or only to save it. */
    fun openOptions(app: TrackedApp, install: Boolean) {
        detailState.update { it?.copy(options = emptyList(), optionsLoading = true, optionsInstall = install) }
        viewModelScope.launch {
            val options = try {
                container.source(app.ref.source).manualOptions(app.ref)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                container.report(describe(error))
                emptyList()
            }
            detailState.update {
                if (it?.app?.ref == app.ref && it.options != null) {
                    it.copy(options = options, optionsLoading = false)
                } else {
                    it
                }
            }
        }
    }

    fun closeOptions() = detailState.update { it?.copy(options = null, optionsLoading = false) }

    fun download(app: TrackedApp, choice: String?) {
        if (container.tracked.find(app.ref.key) == null) container.viewed[app.ref.key] = app
        TaskService.start(getApplication(), TaskService.ACTION_SAVE, app.ref.key, choice)
        closeOptions()
    }

    fun installVersion(app: TrackedApp, choice: String?) {
        container.tracked.add(app)
        TaskService.start(getApplication(), TaskService.ACTION_INSTALL, app.ref.key, choice)
        closeOptions()
    }

    fun cancelDownload(app: TrackedApp) =
        TaskService.start(getApplication(), TaskService.ACTION_CANCEL_SAVE, app.ref.key)

    val permissions = container.permissions

    fun readPermissions(app: TrackedApp) {
        if (container.tracked.find(app.ref.key) == null) container.viewed[app.ref.key] = app
        TaskService.start(getApplication(), TaskService.ACTION_INSPECT, app.ref.key)
    }

    fun installedPermissions(packageName: String?) = packageName?.let(container.installed::permissions)

    fun permissionLabel(name: String) = container.installed.permissionLabel(name)

    fun setIgnored(app: TrackedApp, ignored: Boolean) =
        container.tracked.update(app.ref.key) { it.copy(ignoredMarker = it.latestMarker.takeIf { _ -> ignored }) }

    val wifiOnly = container.settings.wifiOnly

    fun setWifiOnly(value: Boolean) = container.settings.setWifiOnly(value)

    val nightlyWifiOnly = container.settings.nightlyWifiOnly

    fun setNightlyWifiOnly(value: Boolean) = container.settings.setNightlyWifiOnly(value)

    fun exportBackup(uri: Uri) = task(BACKUP, "Saving backup") {
        val text = container.backup()
        withContext(Dispatchers.IO) {
            val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            requireNotNull(output) { "Could not write that file" }.use { it.write(text.toByteArray()) }
        }
        container.report("Backup saved")
    }

    fun importBackup(uri: Uri) = task(BACKUP, "Restoring backup") {
        val text = withContext(Dispatchers.IO) {
            val input = getApplication<Application>().contentResolver.openInputStream(uri)
            requireNotNull(input) { "Could not read that file" }.use { stream ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val read = stream.read(chunk)
                    if (read < 0) break
                    buffer.write(chunk, 0, read)
                    require(buffer.size() <= MAX_BACKUP_BYTES) { "That file is too large to be a backup" }
                }
                buffer.toString("UTF-8")
            }
        }
        container.report(container.restore(text))
    }

    private val importState = MutableStateFlow<ImportState?>(null)
    val importing: StateFlow<ImportState?> = importState.asStateFlow()
    private var importJob: Job? = null

    fun openImport() {
        importJob?.cancel()
        importState.value = ImportState()
        importJob = viewModelScope.launch {
            try {
                importState.value = findImportable()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                importState.value = ImportState(loading = false, notes = listOf(describe(error)))
            }
        }
    }

    private suspend fun findImportable(): ImportState = withContext(Dispatchers.IO) {
        val tracked = container.tracked.apps.value.mapNotNull { it.packageName }.toSet()
        val apps = container.installed.userApps().filterNot { it.packageName in tracked }
        val names = apps.map { it.packageName }
        val notes = mutableListOf<String>()
        suspend fun <T> attempt(name: String, fallback: T, block: suspend () -> T): T = try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            notes += "$name could not be searched: ${describe(error)}"
            fallback
        }
        val fdroid = attempt("F-Droid", emptyMap()) { container.fdroid.offering(names.toSet()) }
        val play = attempt("Google Play", emptySet()) { container.play.known(names) }
        if (!container.play.isSignedIn) notes += "Sign in to Google Play in Settings to find Play apps too."
        val items = apps.mapNotNull { app ->
            val fromRepos = fdroid[app.packageName].orEmpty().map {
                it.name to AppRef(SourceType.FDROID, app.packageName, it.url)
            }
            val fromPlay = if (app.packageName in play) {
                listOf(SourceType.PLAY.label to AppRef(SourceType.PLAY, app.packageName))
            } else {
                emptyList()
            }
            val refs = if (app.installer in PLAY_INSTALLERS) fromPlay + fromRepos else fromRepos + fromPlay
            if (refs.isEmpty()) null else ImportItem(app.packageName, app.label, refs)
        }
        ImportState(loading = false, items = items, notes = notes)
    }

    fun closeImport() {
        importJob?.cancel()
        importState.value = null
    }

    /** Ticks or unticks a package; a null [ref] unticks. */
    fun selectImport(packageName: String, ref: AppRef?) = importState.update { state ->
        state?.copy(selected = if (ref == null) state.selected - packageName else state.selected + (packageName to ref))
    }

    fun selectAllImports(all: Boolean) = importState.update { state ->
        state?.copy(
            selected = if (all) {
                state.items.associate { it.packageName to (state.selected[it.packageName] ?: it.refs.first().second) }
            } else {
                emptyMap()
            },
        )
    }

    fun confirmImport() {
        val state = importState.value ?: return
        state.items.forEach { item ->
            val ref = state.selected[item.packageName] ?: return@forEach
            container.tracked.add(TrackedApp(ref, item.label, item.packageName))
        }
        closeImport()
        requestOpenApps()
        checkAll()
    }

    fun setExcluded(app: TrackedApp, excluded: Boolean) =
        container.tracked.update(app.ref.key) { it.copy(excluded = excluded) }

    fun saveImage(url: String) = task("image:$url", "Saving picture") { container.saveImage(url) }

    fun installedIcon(packageName: String) =
        runCatching { getApplication<Application>().packageManager.getApplicationIcon(packageName) }.getOrNull()

    fun isInstalled(packageName: String?) = packageName?.let(container.installed::info) != null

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

    /** Installs from an app page, adding the app to "My apps" first. */
    fun installFromPage(app: TrackedApp) {
        container.tracked.add(app)
        install(app)
    }

    fun addFromPage(app: TrackedApp) {
        container.tracked.add(app)
        container.report("Added ${app.title}")
    }

    /** Opens the page for a pasted link. Returns false when the link or filter cannot be used. */
    fun openLink(url: String, filter: String): Boolean {
        if (filter.isNotBlank() && runCatching { Regex(filter) }.isFailure) {
            container.report("The file filter is not a valid regular expression")
            return false
        }
        val ref = Links.classify(url, filter)
        if (ref == null) {
            container.report("Paste a full https:// link")
            return false
        }
        // A newly typed filter replaces the saved one.
        if (ref.filter != null && container.tracked.find(ref.key) != null) {
            container.tracked.update(ref.key) { it.copy(ref = ref) }
        }
        val title = when (ref.source) {
            SourceType.DIRECT -> Links.fileName(ref.id)
            else -> ref.id.substringAfterLast('/')
        }
        val packageName = ref.id.takeIf { ref.source == SourceType.PLAY || ref.source == SourceType.FDROID }
        open(SearchResult(ref, title, ref.id, packageName))
        return true
    }

    fun check(app: TrackedApp) = task(app.ref.key, CHECKING) {
        container.check(app.ref)
        val updated = container.tracked.find(app.ref.key) ?: return@task
        container.report("${updated.title}: ${status(updated).label}")
    }

    fun checkAll() = TaskService.start(getApplication(), TaskService.ACTION_CHECK, manual = true)

    /** Queues every available update; Android still asks to confirm each one. */
    fun updateAll() = container.tracked.apps.value
        .filter { status(it) == UpdateStatus.UPDATE_AVAILABLE }
        .forEach(::install)

    fun install(app: TrackedApp) = TaskService.start(getApplication(), TaskService.ACTION_INSTALL, app.ref.key)

    fun cancelInstall(app: TrackedApp) = TaskService.start(getApplication(), TaskService.ACTION_CANCEL, app.ref.key)

    fun remove(app: TrackedApp) {
        if (app.ref.key in container.queue.keys.value) cancelInstall(app) else container.deleteDownloads(app.ref.key)
        container.tracked.remove(app.ref.key)
        // An open page keeps showing the app.
        container.viewed[app.ref.key] = app
        detailState.update { if (it?.app?.ref?.key == app.ref.key) it.copy(app = app) else it }
        container.report("Removed ${app.title}")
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
        const val BACKUP = "backup"
        const val CHECKING = "Checking"
        private const val MAX_BACKUP_BYTES = 4 * 1024 * 1024
        private val PLAY_INSTALLERS = setOf("com.android.vending", "com.aurora.store")
        private const val GITHUB_CLIENT_ID = "github.client"
    }
}
