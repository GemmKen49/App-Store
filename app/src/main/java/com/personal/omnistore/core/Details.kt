package com.personal.omnistore.core

/** Everything shown on an app's page. Null or empty means the source does not provide it. */
data class AppDetails(
    val title: String,
    val packageName: String? = null,
    val developer: String? = null,
    val description: String? = null,
    val changelog: String? = null,
    val iconUrl: String? = null,
    val screenshots: List<String> = emptyList(),
    val versionName: String? = null,
    val size: Long? = null,
    /** Null when the source does not say before downloading. */
    val permissions: List<String>? = null,
)

/** One thing that can be downloaded by hand. [choice] tells the source which one. */
/** [version] groups files in the version list; blank when the source gives no version. */
data class ManualOption(val label: String, val size: Long?, val choice: String?, val version: String = "")
