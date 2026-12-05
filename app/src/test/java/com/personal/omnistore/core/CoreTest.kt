package com.personal.omnistore.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")

    @Test
    fun comparesVersions() {
        assertTrue(Versions.compare("v1.10.0", "1.9.9") > 0)
        assertEquals(0, Versions.compare("v2.0", "2.0.0"))
        assertTrue(Versions.compare("2.0.0-rc1", "2.0.0") < 0)
        assertTrue(Versions.compare("2.0.1", "2.0") > 0)
    }

    @Test
    fun reportsUpdateStatus() {
        val app = TrackedApp(AppRef(SourceType.PLAY, "a.b"), "A", "a.b", latestVersionCode = 5, latestMarker = "5")
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, Versions.status(app, InstalledInfo("1", 4)))
        assertEquals(UpdateStatus.UP_TO_DATE, Versions.status(app, InstalledInfo("1", 5)))
        assertEquals(UpdateStatus.NOT_INSTALLED, Versions.status(app, null))
        val link = TrackedApp(AppRef(SourceType.DIRECT, "https://x/a.apk"), "A", "a.b", "old", "new", "a.apk")
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, Versions.status(link, InstalledInfo("1", 1)))
    }

    @Test
    fun selectsApkForDevice() {
        val names = listOf("app-x86_64.apk", "app-armeabi-v7a.apk", "app-arm64-v8a.apk", "app-universal.apk", "notes.txt")
        assertEquals("app-arm64-v8a.apk", ApkSelector.select(names, arm64, null) { it })
        assertEquals("app-universal.apk", ApkSelector.select(names, arm64, "universal") { it })
        assertNull(ApkSelector.select(listOf("app-x86.apk"), arm64, null) { it })
        assertEquals(setOf("x86_64"), ApkSelector.abisIn("app-x86_64.apk"))
    }

    @Test
    fun parsesGitHubReleases() {
        val json = """[
          {"tag_name":"v3-beta","prerelease":true,"assets":[]},
          {"tag_name":"v2","assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk","digest":"sha256:ab","size":3}]}
        ]"""
        val release = requireNotNull(GitHubParser.latestRelease(json, arm64, null))
        assertEquals("v2", release.versionName)
        assertEquals("ab", release.files.single().sha256)
    }

    @Test
    fun parsesFdroidIndex() {
        fun version(code: Int, extra: String = "", native: String = "arm64-v8a") =
            """{"file":{"name":"/a_$code.apk","sha256":"h","size":1},$extra
               "manifest":{"versionName":"$code","versionCode":$code,"usesSdk":{"minSdkVersion":24},"nativecode":["$native"]}}"""
        val json = """{"repo":{},"packages":{"a.b":{"metadata":{"name":{"en-US":"App"}},"versions":{
            "1":${version(1)},"2":${version(2)},
            "3":${version(3, """"releaseChannels":["Beta"],""")},
            "4":${version(4, native = "x86")}}}}}"""
        val app = FdroidIndexParser.parse(json.reader(), arm64, 30).single()
        assertEquals(2L, app.versionCode)
        assertEquals("App", app.name)
        assertTrue(FdroidIndexParser.parse(json.reader(), arm64, 23).isEmpty())
    }

    @Test
    fun classifiesLinks() {
        assertEquals("o/r", Links.classify("https://github.com/o/r/releases")?.id)
        assertEquals(SourceType.PLAY, Links.classify("https://play.google.com/store/apps/details?id=a.b.c")?.source)
        assertEquals(Links.FDROID_REPO, Links.classify("https://f-droid.org/en/packages/a.b.c/")?.repoUrl)
        assertEquals(Links.IZZY_REPO, Links.classify("https://apt.izzysoft.de/fdroid/index/apk/a.b.c")?.repoUrl)
        assertEquals(SourceType.DIRECT, Links.classify("https://github.com/o/r/releases/download/v1/a.apk")?.source)
        assertNull(Links.classify("http://example.com/a.apk"))
    }

    @Test
    fun findsNewestApkOnPage() {
        val html = """<a href="app-1.9.0.apk">x</a><a href='/dl/app-1.10.0.apk'>y</a><a href="http://bad/z.apk">z</a>"""
        val links = Links.apkLinks(html, "https://example.com/files/")
        assertEquals(2, links.size)
        assertEquals("https://example.com/dl/app-1.10.0.apk", Links.newestApk(links, arm64, null))
    }

    @Test
    fun findsPlaySearchIds() {
        val html = """<a href="/store/apps/details?id=a.b"></a><a href="/store/apps/details?id=a.b"></a>"""
        assertEquals(listOf("a.b"), Links.playSearchIds(html))
    }

    @Test
    fun detectsGitHubRateLimits() {
        assertEquals(31_000L, GitHubLimits.retryAt(429, "30", null, null, "", 1_000L))
        assertEquals(50_000L, GitHubLimits.retryAt(403, null, "0", "50", "", 1_000L))
        assertEquals(61_000L, GitHubLimits.retryAt(403, null, "9", null, "secondary rate limit", 1_000L))
        assertNull(GitHubLimits.retryAt(403, null, "9", null, "forbidden", 1_000L))
        assertNull(GitHubLimits.retryAt(404, null, "0", "50", "", 1_000L))
    }

    @Test
    fun readsGitHubReleasePage() {
        assertEquals("v1.2", GitHubParser.tagFromUrl("https://github.com/o/r/releases/tag/v1.2"))
        assertNull(GitHubParser.tagFromUrl("https://github.com/o/r/releases"))
        val html = """<a href="/o/r/releases/download/v1.2/app-arm64-v8a.apk">a</a>
            <a href="/o/r/releases/download/v1.2/app-x86.apk">b</a><a href="/o/r/archive/v1.2.zip">c</a>"""
        val release = requireNotNull(GitHubParser.webRelease("o/r", "v1.2", html, arm64, null))
        assertEquals("https://github.com/o/r/releases/download/v1.2/app-arm64-v8a.apk", release.files.single().url)
        assertEquals("v1.2", release.marker)
    }

    @Test
    fun parsesGoogleSignInValues() {
        assertEquals("oauth2_4/abc", AuthParsing.oauthToken("a=1; oauth_token=oauth2_4/abc; b=2"))
        assertNull(AuthParsing.oauthToken("a=1"))
        assertNull(AuthParsing.oauthToken(null))
        assertEquals("aas_et/x=y", AuthParsing.keyValues("SID=1\nToken=aas_et/x=y\n")["Token"])
    }

    @Test
    fun describesErrorsWithoutAMessage() {
        val text = Errors.detail(NullPointerException())
        assertTrue(text.startsWith("NullPointerException\nat CoreTest."))
    }
}
