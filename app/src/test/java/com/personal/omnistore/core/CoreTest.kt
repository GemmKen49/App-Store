package com.personal.omnistore.core

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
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

    @Test
    fun resumesAnInterruptedDownload() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val folder = createTempDirectory()
        val target = File(folder, "a.apk")
        val requests = mutableListOf<Map<String, String>>()
        val cutOff = { headers: Map<String, String> ->
            requests += headers
            ResumableDownload.Reply(200, null, data.size.toLong(), "\"v1\"", data.copyOf(70_000).inputStream())
        }
        assertTrue(runCatching { ResumableDownload.run(target, Hashes.sha256(data), false, cutOff) }.isFailure)
        assertEquals(70_000L, ResumableDownload.partFile(target).length())
        ResumableDownload.run(target, Hashes.sha256(data), false, { headers ->
            requests += headers
            val rest = data.copyOfRange(70_000, data.size)
            ResumableDownload.Reply(206, "bytes 70000-199999/200000", rest.size.toLong(), "\"v1\"", rest.inputStream())
        })
        assertEquals("bytes=70000-", requests.last()["Range"])
        assertEquals("\"v1\"", requests.last()["If-Range"])
        assertTrue(target.readBytes().contentEquals(data))
        folder.deleteRecursively()
    }

    @Test
    fun restartsWhenTheServerSendsTheWholeFile() {
        val folder = createTempDirectory()
        val target = File(folder, "a.apk")
        ResumableDownload.partFile(target).writeText("old")
        File(target.path + ".meta").writeText("9\ntag")
        ResumableDownload.run(target, null, false, { ResumableDownload.Reply(200, null, 5, null, "fresh".byteInputStream()) })
        assertEquals("fresh", target.readText())
        folder.deleteRecursively()
    }

    @Test
    fun rejectsABadChecksum() {
        val folder = createTempDirectory()
        val target = File(folder, "a.apk")
        val result = runCatching {
            ResumableDownload.run(target, "00", false, { ResumableDownload.Reply(200, null, 1, null, "x".byteInputStream()) })
        }
        assertTrue(result.exceptionOrNull() is SecurityException)
        assertTrue(folder.listFiles().orEmpty().isEmpty())
        folder.deleteRecursively()
    }

    @Test
    fun decidesWhatToRetry() {
        assertTrue(Retry.isTransient(java.io.IOException("offline")))
        assertTrue(Retry.isTransient(HttpException(503, "x")))
        assertTrue(Retry.isTransient(RuntimeException(java.net.UnknownHostException())))
        assertTrue(!Retry.isTransient(HttpException(404, "x")))
        assertTrue(!Retry.isTransient(SecurityException()))
        assertTrue(!Retry.isTransient(IllegalStateException()))
    }

    @Test
    fun schedulesTheNightlyCheck() {
        val zone = ZoneId.of("Asia/Kuala_Lumpur")
        fun at(day: Int, hour: Int, minute: Int = 0) =
            ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(at(6, 1), Schedule.nextRun(at(5, 16), zone, at(5, 1, 2), 0))
        assertEquals(at(6, 1), Schedule.nextRun(at(6, 0, 30), zone, at(5, 1, 2), 0))
        // Phone was off at 1 am: run a minute after it comes back.
        assertEquals(at(6, 9, 1), Schedule.nextRun(at(6, 9), zone, at(5, 1, 2), 0))
        assertEquals(at(6, 2), Schedule.nextRun(at(6, 1, 10), zone, at(5, 1, 2), at(6, 2)))
    }

    @Test
    fun turnsMarkupIntoPlainText() {
        val text = TextFormat.plain(
            "## New\n- **Fast** [docs](https://a.com/d)\n![x](https://a.com/x.png)<p>Hi <a href=\"https://b.com\">site</a></p>",
        )
        assertEquals("New\n• Fast docs (https://a.com/d)\nHi site (https://b.com)", text)
        val links = TextFormat.links(text).map { it.url }
        assertEquals(listOf("https://a.com/d", "https://b.com"), links)
        assertEquals("https://e.com/a_(b)", TextFormat.links("see https://e.com/a_(b).").single().url)
    }

    @Test
    fun findsReadmePictures() {
        val readme = """![build](https://img.shields.io/x) ![a](docs/a.png)
            <img width="200" src="https://github.com/o/r/blob/main/b.jpg">"""
        assertEquals(
            listOf("https://raw.githubusercontent.com/o/r/HEAD/docs/a.png", "https://raw.githubusercontent.com/o/r/main/b.jpg"),
            TextFormat.readmeImages(readme, "https://raw.githubusercontent.com/o/r/HEAD/"),
        )
    }

    @Test
    fun measuresSpeedAndTimeLeft() {
        val meter = SpeedMeter()
        meter.update(0, 10_000_000, 0)
        assertNull(meter.update(100, 10_000_000, 100))
        val sample = requireNotNull(meter.update(2_000_000, 10_000_000, 1000))
        assertEquals(2_000_000L, sample.bytesPerSecond)
        assertEquals(4L, sample.secondsLeft)
        assertEquals("20% · 1.9 MB of 9.5 MB · 1.9 MB/s · 4s left", sample.describe())
    }

    @Test
    fun readsDetailsFromEachFormat() {
        val releases = """[{"tag_name":"v2","body":"Fixed","assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk","size":3}]}]"""
        assertEquals("Fixed", GitHubParser.releaseNotes(releases, "v2"))
        val option = GitHubParser.apkOptions(releases).single()
        assertEquals("a.apk", option.label)
        assertEquals("v2", option.version)
        assertEquals("hi", GitHubParser.readme("""{"content":"aGk=\n"}"""))
        val index = """{"packages":{"a.b":{"metadata":{"icon":{"en-US":{"name":"/i.png"}},
            "screenshots":{"phone":{"en-US":[{"name":"/s.png"}]}},"description":{"en-US":"D"}},
            "versions":{"1":{"whatsNew":{"en-US":"W"},"file":{"name":"/a.apk","sha256":"h"},
            "manifest":{"versionName":"1","versionCode":1}}}}}}"""
        val app = FdroidIndexParser.parse(index.reader(), arm64, 30).single()
        assertEquals(listOf("/s.png"), app.screenshotPaths)
        assertEquals("/i.png", app.iconPath)
        assertEquals("W", app.whatsNew)
        val play = com.google.gson.JsonParser.parseString("""{"changes":"c","screenshots":[{"url":"https://p/1"}]}""")
        val details = PlayDetails.parse(play.asJsonObject, "T", "a.b", "1")
        assertEquals("c", details.changelog)
        assertNull(details.description)
        assertEquals(1, details.screenshots.size)
    }

    @Test
    fun ignoresOnlyTheChosenUpdate() {
        val app = TrackedApp(AppRef(SourceType.FDROID, "a.b", "https://r"), "A", "a.b", latestMarker = "3", latestVersionCode = 3)
        val installed = InstalledInfo("1", 1)
        assertEquals(UpdateStatus.IGNORED, Versions.status(app.copy(ignoredMarker = "3"), installed))
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, Versions.status(app.copy(ignoredMarker = "2"), installed))
        assertEquals(UpdateStatus.NOT_INSTALLED, Versions.status(app.copy(ignoredMarker = "3"), null))
    }

    @Test
    fun keepsOlderRepositoryVersionsAndPermissions() {
        fun version(code: Int) = """{"file":{"name":"/$code.apk","sha256":"h"},
            "manifest":{"versionName":"v$code","versionCode":$code,"usesPermission":[{"name":"p$code"}]}}"""
        val index = """{"packages":{"a.b":{"versions":{"x":${version(1)},"y":${version(2)}}}}}"""
        val app = FdroidIndexParser.parse(index.reader(), arm64, 30).single()
        assertEquals(listOf(2L, 1L), app.versions.map { it.versionCode })
        assertEquals(listOf("p2"), app.permissions)
    }

    @Test
    fun restoresBackupsAndRejectsBadEntries() {
        val good = TrackedApp(AppRef(SourceType.GITHUB, "o/r", filter = "arm"), "R", excluded = true, ignoredMarker = "v2")
        val bad = TrackedApp(AppRef(SourceType.DIRECT, "http://insecure/a.apk"), "B")
        val repo = BackupRepo("https://r.example/repo", "R", "")
        val data = Backup.read(Backup.write(BackupData(listOf(good, bad), listOf(repo), wifiOnly = true)))
        assertEquals(listOf(good), data.apps)
        assertEquals(listOf(repo), data.repos)
        assertEquals(1, data.skipped)
        assertEquals(true, data.wifiOnly)
        assertEquals(true, runCatching { Backup.read("{}") }.isFailure)
        assertEquals("v1+2", GitHubParser.tagOfDownload("https://github.com/o/r/releases/download/v1+2/a.apk"))
    }

    @Test
    fun groupsFilesByVersionSeries() {
        fun file(version: String, name: String = "x.apk") = ManualOption(name, null, "$version/$name", version)
        val groups = VersionGroups.group(
            listOf(file("1.2.1"), file("1.10.0"), file("1.2.3", "a.apk"), file("1.2.3", "b.apk"), file("1.2.2"), file("", "misc.apk")),
        )
        assertEquals(listOf("1.10", "1.2", "Other"), groups.map { it.name })
        assertEquals(listOf("1.2.3", "1.2.2", "1.2.1"), groups[1].versions.map { it.version })
        assertEquals(2, groups[1].versions.first().files.size)
        assertEquals(listOf(true, false), groups.flatMap { it.versions }.take(2).map { it.latest })
        assertEquals("Other files", groups.last().versions.single().version)
    }

    @Test
    fun picksApksFromArchives() {
        val abis = listOf("arm64-v8a", "armeabi-v7a")
        assertEquals(true, ZipApks.isApk(listOf("AndroidManifest.xml", "classes.dex")))
        assertEquals(listOf("app.apk"), ZipApks.choose(listOf("readme.txt", "app.apk", "__MACOSX/._app.apk"), abis))
        assertEquals(
            listOf("com.a.apk", "config.en.apk", "config.arm64_v8a.apk"),
            ZipApks.choose(listOf("config.en.apk", "config.x86.apk", "com.a.apk", "config.arm64_v8a.apk"), abis),
        )
        assertEquals(
            listOf("splits/base-master.apk", "splits/base-arm64_v8a.apk"),
            ZipApks.choose(listOf("splits/base-master.apk", "splits/base-arm64_v8a.apk", "splits/base-x86.apk", "standalones/s.apk"), abis),
        )
        assertEquals(listOf("app-arm64-v8a.apk"), ZipApks.choose(listOf("app-x86.apk", "app-arm64-v8a.apk"), abis))
        assertEquals(emptyList<String>(), ZipApks.choose(listOf("notes.txt"), abis))
    }

    @Test
    fun flagsOnlyKnownSignerMismatches() {
        assertEquals(true, Signatures.conflict(setOf("a"), setOf("b")))
        assertEquals(false, Signatures.conflict(setOf("a", "b"), setOf("b")))
        assertEquals(false, Signatures.conflict(null, setOf("b")))
        assertEquals(false, Signatures.conflict(setOf("a"), emptySet()))
    }

    @Test
    fun onlyRepositoryLinksAreApps() {
        assertEquals(SourceType.GITHUB, Links.classify("https://github.com/o/r")?.source)
        assertEquals(SourceType.GITHUB, Links.classify("https://github.com/o/r/releases")?.source)
        assertEquals(SourceType.DIRECT, Links.classify("https://github.com/o")?.source)
        assertEquals(SourceType.DIRECT, Links.classify("https://github.com/orgs/o/people")?.source)
        assertEquals(SourceType.DIRECT, Links.classify("https://f-droid.org/en/")?.source)
    }

    @Test
    fun readsTheAccountEmailFromThePage() {
        assertEquals("a.b@gmail.com", AuthParsing.email("\"a.b@gmail.com\""))
        assertNull(AuthParsing.email("null"))
        assertNull(AuthParsing.email(null))
        assertNull(AuthParsing.email("\"not an email\""))
    }

    private fun createTempDirectory(): File = java.nio.file.Files.createTempDirectory("omni").toFile()
}
