package com.personal.omnistore.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.Reader

data class FdroidApp(
    val packageName: String,
    val name: String,
    val summary: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val sha256: String,
    val size: Long,
    val description: String = "",
    val whatsNew: String = "",
    val author: String = "",
    val iconPath: String = "",
    val screenshotPaths: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    /** Compatible stable versions, newest first. */
    val versions: List<FdroidVersion> = emptyList(),
)

data class FdroidVersion(
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val sha256: String,
    val size: Long,
)

data class FdroidEntry(val timestamp: Long, val indexPath: String, val sha256: String)

object FdroidIndexParser {
    private const val KEPT_VERSIONS = 10

    fun entry(json: String): FdroidEntry {
        val root = JsonParser.parseString(json).asJsonObject
        val index = requireNotNull(root.obj("index")) { "entry.json has no index" }
        return FdroidEntry(
            timestamp = requireNotNull(root.long("timestamp")) { "entry.json has no timestamp" },
            indexPath = requireNotNull(index.string("name")) { "entry.json has no index name" },
            sha256 = requireNotNull(index.string("sha256")) { "entry.json has no index hash" },
        )
    }

    /** Streams index-v2.json, keeping the newest compatible stable versions of each app. */
    fun parse(input: Reader, deviceAbis: List<String>, sdk: Int): List<FdroidApp> {
        val apps = mutableListOf<FdroidApp>()
        JsonReader(input).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() != "packages") {
                    reader.skipValue()
                    continue
                }
                reader.beginObject()
                while (reader.hasNext()) {
                    val packageName = reader.nextName()
                    val body = JsonParser.parseReader(reader).asJsonObject
                    toApp(packageName, body, deviceAbis, sdk)?.let(apps::add)
                }
                reader.endObject()
            }
            reader.endObject()
        }
        return apps
    }

    private fun toApp(packageName: String, body: JsonObject, deviceAbis: List<String>, sdk: Int): FdroidApp? {
        val versions = body.obj("versions") ?: return null
        val compatible = versions.entrySet()
            .map { it.value.asJsonObject }
            .filter { isCompatible(it, deviceAbis, sdk) }
            .sortedByDescending { it.obj("manifest")?.long("versionCode") ?: -1L }
        val best = compatible.firstOrNull() ?: return null
        val manifest = best.obj("manifest") ?: return null
        val newest = toVersion(best) ?: return null
        val metadata = body.obj("metadata")
        return FdroidApp(
            packageName = packageName,
            name = localized(metadata?.obj("name")) ?: packageName,
            summary = localized(metadata?.obj("summary")).orEmpty(),
            versionName = newest.versionName,
            versionCode = newest.versionCode,
            apkPath = newest.apkPath,
            sha256 = newest.sha256,
            size = newest.size,
            description = localized(metadata?.obj("description")).orEmpty(),
            whatsNew = localized(best.obj("whatsNew")).orEmpty(),
            author = metadata?.string("authorName").orEmpty(),
            iconPath = localizedValue(metadata?.obj("icon"))?.takeIf { it.isJsonObject }
                ?.asJsonObject?.string("name").orEmpty(),
            screenshotPaths = localizedValue(metadata?.obj("screenshots")?.obj("phone"))
                ?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.asJsonObject.string("name") }
                .orEmpty(),
            permissions = listOf("usesPermission", "usesPermissionSdk23")
                .flatMap { key -> manifest.array(key)?.mapNotNull { it.asJsonObject.string("name") }.orEmpty() }
                .distinct(),
            versions = compatible.asSequence().mapNotNull(::toVersion).take(KEPT_VERSIONS).toList(),
        )
    }

    private fun toVersion(version: JsonObject): FdroidVersion? {
        val manifest = version.obj("manifest") ?: return null
        val file = version.obj("file") ?: return null
        return FdroidVersion(
            versionName = manifest.string("versionName") ?: return null,
            versionCode = manifest.long("versionCode") ?: return null,
            apkPath = file.string("name") ?: return null,
            sha256 = file.string("sha256") ?: return null,
            size = file.long("size") ?: 0L,
        )
    }

    private fun isCompatible(version: JsonObject, deviceAbis: List<String>, sdk: Int): Boolean {
        if ((version.array("releaseChannels")?.size() ?: 0) > 0) return false
        val manifest = version.obj("manifest") ?: return false
        val minSdk = manifest.obj("usesSdk")?.long("minSdkVersion") ?: 1L
        if (minSdk > sdk) return false
        val native = manifest.array("nativecode")?.map { it.asString }.orEmpty()
        return native.isEmpty() || native.any { it in deviceAbis }
    }

    private fun localizedValue(map: JsonObject?): JsonElement? =
        map?.let { it.get("en-US") ?: it.entrySet().firstOrNull()?.value }

    private fun localized(map: JsonObject?): String? =
        localizedValue(map)?.takeIf { it.isJsonPrimitive }?.asString
}
