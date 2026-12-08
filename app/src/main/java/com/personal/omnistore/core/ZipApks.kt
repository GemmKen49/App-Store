package com.personal.omnistore.core

/** Decides which APKs to install from a file or archive that was opened with OmniStore. */
object ZipApks {
    private val splitName = Regex("(^|[._-])(split|config)[._-]|^base-(?!master)", RegexOption.IGNORE_CASE)

    /** An APK is itself a ZIP archive, recognised by its manifest at the top level. */
    fun isApk(entries: Collection<String>) = "AndroidManifest.xml" in entries

    private fun base(path: String) = path.substringAfterLast('/')

    /**
     * Entry names to install, base APK first. One APK is used as is, a base APK with its splits is
     * installed together, and otherwise the best match for this phone is picked.
     */
    fun choose(entries: List<String>, deviceAbis: List<String>): List<String> {
        val apks = entries.filter {
            it.endsWith(".apk", ignoreCase = true) && !it.startsWith("__MACOSX/") && !base(it).startsWith("._")
        }
        if (apks.size <= 1) return apks
        // Bundles keep ready-made full APKs apart from the splits.
        val pool = apks.filter { it.startsWith("splits/") }
            .ifEmpty { apks.filterNot { it.startsWith("standalones/") }.ifEmpty { apks } }
        val splits = pool.filter { splitName.containsMatchIn(base(it)) }
        val bases = pool - splits.toSet()
        if (splits.isNotEmpty() && bases.size == 1) {
            val usable = splits.filter { path ->
                val abis = ApkSelector.abisIn(base(path))
                abis.isEmpty() || abis.any { it in deviceAbis }
            }
            return bases + usable
        }
        return listOfNotNull(ApkSelector.select(pool, deviceAbis, null, ::base))
    }
}
