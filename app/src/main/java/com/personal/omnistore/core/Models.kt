package com.personal.omnistore.core

enum class SourceType(val label: String) {
    GITHUB("GitHub"),
    FDROID("F-Droid"),
    DIRECT("Link"),
    PLAY("Google Play"),
}

/**
 * Identifies an app within a source.
 * id: "owner/repo" for GitHub, package name for F-Droid and Play, URL for links.
 */
data class AppRef(
    val source: SourceType,
    val id: String,
    val repoUrl: String? = null,
    val filter: String? = null,
) {
    val key: String get() = "${source.name}|${repoUrl.orEmpty()}|$id"
}

data class RemoteFile(
    val name: String,
    val url: String,
    val sha256: String? = null,
    val size: Long? = null,
)

/** marker changes whenever the source publishes something new. */
data class Release(
    val versionName: String,
    val marker: String,
    val versionCode: Long? = null,
    val packageName: String? = null,
    val offerType: Int = 1,
    val files: List<RemoteFile> = emptyList(),
)

data class SearchResult(
    val ref: AppRef,
    val title: String,
    val subtitle: String,
    val packageName: String? = null,
)

data class TrackedApp(
    val ref: AppRef,
    val title: String,
    val packageName: String? = null,
    val installedMarker: String? = null,
    val latestMarker: String? = null,
    val latestVersionName: String? = null,
    val latestVersionCode: Long? = null,
    /** Skipped by the nightly check. */
    val excluded: Boolean = false,
    /** An update the user chose to skip; a newer one is offered again. */
    val ignoredMarker: String? = null,
)

data class InstalledInfo(val versionName: String, val versionCode: Long)

enum class UpdateStatus(val label: String) {
    NOT_INSTALLED("Not installed"),
    UPDATE_AVAILABLE("Update available"),
    UP_TO_DATE("Up to date"),
    UNKNOWN("Not checked"),
    IGNORED("Update ignored"),
}
