package com.personal.omnistore.core

object ApkSelector {
    // Order matters: longer architecture names are matched and removed first.
    private val abiPatterns = listOf(
        "arm64-v8a" to Regex("arm64[-_]?v8a|arm64|aarch64|armv8a?"),
        "armeabi-v7a" to Regex("armeabi[-_]?v7a|armv7a?|arm32|armeabi"),
        "x86_64" to Regex("x86[-_]64|x64|amd64"),
        "x86" to Regex("x86|i[36]86"),
    )

    fun abisIn(fileName: String): Set<String> {
        var rest = fileName.lowercase()
        val found = mutableSetOf<String>()
        for ((abi, pattern) in abiPatterns) {
            if (pattern.containsMatchIn(rest)) {
                found += abi
                rest = pattern.replace(rest, " ")
            }
        }
        return found
    }

    /**
     * Picks the best APK for this device, or null if none is suitable.
     * deviceAbis is in order of preference, as in Build.SUPPORTED_ABIS.
     */
    fun <T> select(items: List<T>, deviceAbis: List<String>, filter: String?, name: (T) -> String): T? {
        val regex = filter?.takeIf { it.isNotBlank() }?.let { Regex(it, RegexOption.IGNORE_CASE) }
        return items
            .filter { name(it).substringBefore('?').endsWith(".apk", ignoreCase = true) }
            .filter { regex == null || regex.containsMatchIn(name(it)) }
            .mapNotNull { item ->
                val abis = abisIn(name(item))
                val rank = if (abis.isEmpty()) {
                    deviceAbis.size
                } else {
                    abis.map { deviceAbis.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return@mapNotNull null
                }
                val debugPenalty = if (name(item).contains("debug", ignoreCase = true)) 1 else 0
                Triple(item, debugPenalty, rank)
            }
            .minWithOrNull(compareBy<Triple<T, Int, Int>>({ it.second }, { it.third }, { name(it.first).length }))
            ?.first
    }
}
