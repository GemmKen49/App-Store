package com.personal.omnistore.data

import com.personal.omnistore.core.AppRef
import com.personal.omnistore.core.Release
import com.personal.omnistore.core.SearchResult

interface AppSource {
    suspend fun search(query: String): List<SearchResult>

    /** Cheap check for the newest version. */
    suspend fun latest(ref: AppRef): Release

    /** Release with download links filled in. */
    suspend fun resolve(ref: AppRef): Release = latest(ref)
}
