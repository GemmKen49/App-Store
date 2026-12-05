package com.personal.omnistore.data

import com.aurora.gplayapi.data.models.AuthData
import com.aurora.gplayapi.data.models.File as PlayFile
import com.aurora.gplayapi.helpers.AppDetailsHelper
import com.aurora.gplayapi.helpers.AuthHelper
import com.aurora.gplayapi.helpers.PurchaseHelper
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.RemoteFile
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.SourceType
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Google Play through gplayapi (the library behind Aurora Store), signed in with a spare account.
 * Search reads the public Play web page; details and downloads use the account.
 */
class PlaySource(
    private val http: Http,
    private val secrets: SecureStore,
    private val device: DeviceProperties,
) : AppSource {
    private val mutex = Mutex()
    private var cached: AuthData? = null

    val email: String? get() = secrets.get(EMAIL)
    val isSignedIn: Boolean get() = secrets.get(EMAIL) != null && secrets.get(TOKEN) != null

    suspend fun signIn(email: String, aasToken: String) {
        require(email.contains('@')) { "Enter the account's email address" }
        require(aasToken.startsWith("aas_et/")) { "An AAS token starts with aas_et/" }
        mutex.withLock {
            val auth = try {
                withContext(Dispatchers.IO) { build(email.trim(), aasToken.trim()) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                throw IOException("Google Play refused the session. ${Errors.detail(error)}", error)
            }
            secrets.put(EMAIL, email.trim())
            secrets.put(TOKEN, aasToken.trim())
            cached = auth
        }
    }

    suspend fun signOut() = mutex.withLock {
        secrets.put(EMAIL, "")
        secrets.put(TOKEN, "")
        cached = null
    }

    private suspend fun build(email: String, token: String): AuthData = AuthHelper.build(
        email = email,
        token = token,
        tokenType = AuthHelper.Token.AAS,
        isAnonymous = false,
        properties = device.read(),
    )

    private suspend fun auth(): AuthData = mutex.withLock {
        cached ?: build(
            secrets.get(EMAIL) ?: error("Sign in to Google Play in Settings first"),
            secrets.get(TOKEN) ?: error("Sign in to Google Play in Settings first"),
        ).also { cached = it }
    }

    /** Runs a Play call, signing in again once if the session has expired. */
    private suspend fun <T> withAuth(block: suspend (AuthData) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(auth())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            mutex.withLock { cached = null }
            block(auth())
        }
    }

    override suspend fun search(query: String): List<SearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = http.text("https://play.google.com/store/search?q=$encoded&c=apps&hl=en")
        val direct = query.trim().takeIf(Links::isPackageName)
        val ids = (listOfNotNull(direct) + Links.playSearchIds(html)).distinct()
        if (ids.isEmpty()) return emptyList()
        val names: Map<String, String> = if (isSignedIn) {
            withAuth { auth ->
                AppDetailsHelper(auth).getAppByPackageName(ids).associate { it.packageName to it.displayName }
            }
        } else {
            emptyMap()
        }
        return ids.map { id ->
            SearchResult(
                ref = AppRef(SourceType.PLAY, id),
                title = names[id]?.takeIf { it.isNotBlank() } ?: id,
                subtitle = id,
                packageName = id,
            )
        }
    }

    override suspend fun latest(ref: AppRef): Release = withAuth { auth ->
        val app = AppDetailsHelper(auth).getAppByPackageName(ref.id)
        check(app.versionCode > 0) { "Google Play returned no version for ${ref.id}" }
        Release(
            versionName = app.versionName,
            marker = app.versionCode.toString(),
            versionCode = app.versionCode.toLong(),
            packageName = ref.id,
            offerType = app.offerType,
        )
    }

    override suspend fun resolve(ref: AppRef): Release {
        val release = latest(ref)
        val files = withAuth { auth ->
            PurchaseHelper(auth)
                .purchase(ref.id, requireNotNull(release.versionCode).toInt(), release.offerType)
                .filter { it.type == PlayFile.FileType.BASE || it.type == PlayFile.FileType.SPLIT }
                .map { RemoteFile(it.name, it.url) }
        }
        check(files.isNotEmpty()) { "Google Play offered no download (paid or unavailable for this account)" }
        return release.copy(files = files)
    }

    private companion object {
        const val EMAIL = "play.email"
        const val TOKEN = "play.aas"
    }
}
