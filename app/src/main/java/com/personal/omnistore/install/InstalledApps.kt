package com.personal.omnistore.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.personal.omnistore.core.InstalledInfo

class InstalledApps(context: Context) {
    private val packages = context.packageManager

    fun info(packageName: String): InstalledInfo? = try {
        packages.getPackageInfo(packageName, 0).toInstalled()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun archivePackageName(path: String): String? = packages.getPackageArchiveInfo(path, 0)?.packageName

    @Suppress("DEPRECATION")
    private fun PackageInfo.toInstalled() = InstalledInfo(
        versionName = versionName.orEmpty(),
        versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong(),
    )
}
