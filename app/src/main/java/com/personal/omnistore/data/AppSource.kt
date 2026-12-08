package com.personal.omnistore.data

import com.personal.omnistore.core.AppDetails
import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.ManualOption
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.SearchResult

interface AppSource {
    suspend fun search(query: String): List<SearchResult>

    /** Cheap check for the newest version. */
    suspend fun latest(ref: AppRef): Release

    /** Release with download links filled in. */
    suspend fun resolve(ref: AppRef): Release = latest(ref)

    suspend fun details(ref: AppRef): AppDetails

    suspend fun manualOptions(ref: AppRef): List<ManualOption> {
        val release = latest(ref)
        return listOf(ManualOption(
            "Download",
            release.files.mapNotNull { it.size }.sum().takeIf { it > 0 },
            null,
            release.versionName,
        ))
    }

    /** Resolves a choice from [manualOptions]; null means the newest release. */
    suspend fun resolveChoice(ref: AppRef, choice: String?): Release = resolve(ref)
}
