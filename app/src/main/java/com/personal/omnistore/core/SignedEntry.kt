package com.personal.omnistore.core

import java.io.File
import java.util.jar.JarFile

object SignedEntry {
    data class Verified(val json: String, val fingerprint: String)

    /** Reads entry.json out of a signed entry.jar and returns it with the signer's certificate hash. */
    fun read(jarFile: File): Verified = JarFile(jarFile, true).use { jar ->
        val entry = requireNotNull(jar.getJarEntry("entry.json")) { "entry.jar has no entry.json" }
        // Reading to the end is what triggers signature verification.
        val bytes = jar.getInputStream(entry).use { it.readBytes() }
        val certificate = entry.certificates?.firstOrNull()
            ?: throw SecurityException("Repository index is not signed")
        Verified(String(bytes, Charsets.UTF_8), Hashes.sha256(certificate.encoded))
    }
}
