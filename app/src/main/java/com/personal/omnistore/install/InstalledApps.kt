package com.personal.omnistore.install

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.personal.omnistore.core.Hashes
import com.personal.omnistore.core.InstalledInfo

class InstalledApps(context: Context) {
    private val packages = context.packageManager
    private val ownPackage = context.packageName

    fun info(packageName: String): InstalledInfo? = try {
        packages.getPackageInfo(packageName, 0).toInstalled()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun archivePackageName(path: String): String? = packages.getPackageArchiveInfo(path, 0)?.packageName

    /** Fingerprints of the certificates that signed an APK, including older ones after a key change. */
    fun archiveSigners(path: String): Set<String>? = signers(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packages.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            packages.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
        },
    )

    fun installedSigners(packageName: String): Set<String>? = try {
        signers(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packages.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                packages.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            },
        )
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo?): Set<String>? {
        if (info == null) return null
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return null
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures
        }
        return list?.map { Hashes.sha256(it.toByteArray()) }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    fun archiveVersionCode(path: String): Long? = packages.getPackageArchiveInfo(path, 0)?.toInstalled()?.versionCode

    fun archivePermissions(path: String): List<String> =
        packages.getPackageArchiveInfo(path, PackageManager.GET_PERMISSIONS)?.requestedPermissions?.toList().orEmpty()

    fun permissions(packageName: String): List<String>? = try {
        packages.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toList().orEmpty()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Android's own wording for a permission, or a readable form of its name. */
    fun permissionLabel(name: String): String = runCatching {
        packages.getPermissionInfo(name, 0).loadLabel(packages).toString()
    }.getOrNull()?.takeIf { it != name }
        ?: name.substringAfterLast('.').replace('_', ' ').lowercase()

    data class UserApp(val packageName: String, val label: String, val installer: String?)

    /** Apps the user added, not the ones that came with the phone. */
    fun userApps(): List<UserApp> = packages.getInstalledPackages(0).mapNotNull { info ->
        val app = info.applicationInfo ?: return@mapNotNull null
        if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0 || info.packageName == ownPackage) return@mapNotNull null
        UserApp(info.packageName, app.loadLabel(packages).toString(), installer(info.packageName))
    }.sortedBy { it.label.lowercase() }

    @Suppress("DEPRECATION")
    private fun installer(packageName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            packages.getInstallSourceInfo(packageName).installingPackageName
        } else {
            packages.getInstallerPackageName(packageName)
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun PackageInfo.toInstalled() = InstalledInfo(
        versionName = versionName.orEmpty(),
        versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong(),
    )
}
