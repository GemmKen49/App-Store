package com.personal.omnistore.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Copies finished files to places the user can see. */
class Exporter(private val context: Context) {
    /** Returns a description of where the file went. */
    fun toDownloads(file: File, name: String): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, file, name, APK_TYPE, "Download/AppManager")
        } else {
            copyToAppFolder(file, name, Environment.DIRECTORY_DOWNLOADS)
        }

    fun toPictures(file: File, name: String, mimeType: String): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, file, name, mimeType, "Pictures/AppManager")
        } else {
            copyToAppFolder(file, name, Environment.DIRECTORY_PICTURES)
        }

    private fun insert(collection: Uri, file: File, name: String, mimeType: String, folder: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Android refused to create $name")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Could not write $name")
            output.use { target -> file.inputStream().use { it.copyTo(target) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
        return "$folder/$name"
    }

    private fun copyToAppFolder(file: File, name: String, type: String): String {
        val folder = context.getExternalFilesDir(type) ?: throw IOException("Storage is not available")
        val target = File(folder, name)
        file.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    private companion object {
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
