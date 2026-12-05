package com.personal.omnistore.core

object Versions {
    private val token = Regex("\\d+|[A-Za-z]+")
    private val preRelease = setOf("alpha", "beta", "rc", "pre", "preview", "dev", "snapshot")

    fun normalize(version: String): String =
        version.trim().replaceFirst(Regex("^[A-Za-z_ -]*(?=\\d)"), "").substringBefore('+').lowercase()

    /** Natural comparison: numbers compare numerically and pre-releases sort before the final release. */
    fun compare(a: String, b: String): Int {
        val left = token.findAll(normalize(a)).map { it.value }.toList()
        val right = token.findAll(normalize(b)).map { it.value }.toList()
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrNull(i)
            val y = right.getOrNull(i)
            if (x == y) continue
            if (x == null) return -tailWeight(y!!)
            if (y == null) return tailWeight(x)
            val xNumber = x.toBigIntegerOrNull()
            val yNumber = y.toBigIntegerOrNull()
            val result = when {
                xNumber != null && yNumber != null -> xNumber.compareTo(yNumber)
                xNumber != null -> 1
                yNumber != null -> -1
                else -> x.compareTo(y)
            }
            if (result != 0) return result.coerceIn(-1, 1)
        }
        return 0
    }

    /** Sign of "this version with an extra trailing token" relative to the version without it. */
    private fun tailWeight(extra: String): Int = when {
        extra in preRelease -> -1
        extra.toBigIntegerOrNull()?.signum() == 0 -> 0
        else -> 1
    }

    fun status(app: TrackedApp, installed: InstalledInfo?): UpdateStatus {
        val status = published(app, installed)
        val ignored = status == UpdateStatus.UPDATE_AVAILABLE && app.ignoredMarker != null &&
            app.ignoredMarker == app.latestMarker
        return if (ignored) UpdateStatus.IGNORED else status
    }

    private fun published(app: TrackedApp, installed: InstalledInfo?): UpdateStatus {
        if (installed == null) return UpdateStatus.NOT_INSTALLED
        val latestCode = app.latestVersionCode
        if (latestCode != null) {
            return if (latestCode > installed.versionCode) UpdateStatus.UPDATE_AVAILABLE else UpdateStatus.UP_TO_DATE
        }
        val marker = app.latestMarker ?: return UpdateStatus.UNKNOWN
        if (marker == app.installedMarker) return UpdateStatus.UP_TO_DATE
        // Link sources have no trustworthy version name, only the marker.
        if (app.ref.source == SourceType.DIRECT) {
            return if (app.installedMarker == null) UpdateStatus.UNKNOWN else UpdateStatus.UPDATE_AVAILABLE
        }
        val latestName = app.latestVersionName ?: return UpdateStatus.UNKNOWN
        val order = compare(latestName, installed.versionName)
        return when {
            order == 0 -> UpdateStatus.UP_TO_DATE
            app.installedMarker != null -> UpdateStatus.UPDATE_AVAILABLE
            order > 0 -> UpdateStatus.UPDATE_AVAILABLE
            else -> UpdateStatus.UP_TO_DATE
        }
    }
}
