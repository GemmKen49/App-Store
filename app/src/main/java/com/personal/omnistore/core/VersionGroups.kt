package com.personal.omnistore.core

data class VersionEntry(val version: String, val files: List<ManualOption>, val latest: Boolean)

data class VersionSeries(val name: String, val versions: List<VersionEntry>)

/** Groups downloadable files by version, and versions by series: 1.2 holds 1.2.3, 1.2.2, 1.2.1. */
object VersionGroups {
    private const val OTHER = "Other"
    private val series = Regex("^\\d+(\\.\\d+)?")

    fun group(options: List<ManualOption>): List<VersionSeries> {
        val sorted = options.groupBy { it.version }.toList().sortedWith { a, b -> Versions.compare(b.first, a.first) }
        val grouped = sorted.groupBy { (version, _) -> series.find(Versions.normalize(version))?.value ?: OTHER }
        val ordered = grouped.keys.filter { it != OTHER }.sortedWith { a, b -> Versions.compare(b, a) } +
            listOfNotNull(OTHER.takeIf { it in grouped })
        var first = true
        return ordered.map { name ->
            VersionSeries(
                name,
                grouped.getValue(name).map { (version, files) ->
                    val latest = first && name != OTHER
                    first = false
                    VersionEntry(version.ifBlank { "Other files" }, files, latest)
                },
            )
        }
    }
}
