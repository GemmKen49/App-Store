package com.personal.omnistore.core

import com.google.gson.JsonObject

/** Reads page details from a Play app record converted to JSON. Missing fields are simply left out. */
object PlayDetails {
    fun parse(app: JsonObject, title: String, packageName: String, versionName: String?) = AppDetails(
        title = title,
        packageName = packageName,
        developer = app.string("developerName")?.takeIf { it.isNotBlank() },
        description = (app.string("description")?.takeIf { it.isNotBlank() } ?: app.string("shortDescription"))
            ?.let(TextFormat::plain)?.takeIf { it.isNotBlank() },
        changelog = app.string("changes")?.let(TextFormat::plain)?.takeIf { it.isNotBlank() },
        iconUrl = app.obj("iconArtwork")?.string("url")?.takeIf { it.startsWith("https://") },
        screenshots = app.array("screenshots")
            ?.filter { it.isJsonObject }
            ?.mapNotNull { it.asJsonObject.string("url") }
            ?.filter { it.startsWith("https://") }
            .orEmpty(),
        versionName = versionName,
        size = app.long("size")?.takeIf { it > 0 },
        permissions = app.array("permissions")
            ?.filter { it.isJsonPrimitive }
            ?.map { it.asString }
            ?.takeIf { it.isNotEmpty() },
    )
}
