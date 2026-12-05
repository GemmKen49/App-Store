package com.personal.omnistore.data

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import java.util.Properties

/**
 * Describes this phone to Google Play, using the same keys as Aurora Store's device profiles.
 * The Play Store and services versions are fixed values, so nothing from Google needs to be installed.
 */
class DeviceProperties(private val context: Context) {
    fun read(): Properties {
        val configuration = context.resources.configuration
        val metrics = context.resources.displayMetrics
        val packages = context.packageManager
        val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        val values = mapOf(
            "UserReadableName" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Build.HARDWARE" to Build.HARDWARE,
            "Build.RADIO" to (Build.getRadioVersion() ?: "unknown"),
            "Build.BOOTLOADER" to Build.BOOTLOADER,
            "Build.FINGERPRINT" to Build.FINGERPRINT,
            "Build.BRAND" to Build.BRAND,
            "Build.DEVICE" to Build.DEVICE,
            "Build.VERSION.SDK_INT" to Build.VERSION.SDK_INT.toString(),
            "Build.VERSION.RELEASE" to Build.VERSION.RELEASE,
            "Build.MODEL" to Build.MODEL,
            "Build.MANUFACTURER" to Build.MANUFACTURER,
            "Build.PRODUCT" to Build.PRODUCT,
            "Build.ID" to Build.ID,
            "TouchScreen" to configuration.touchscreen.toString(),
            "Keyboard" to configuration.keyboard.toString(),
            "Navigation" to configuration.navigation.toString(),
            "ScreenLayout" to (configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK).toString(),
            "HasHardKeyboard" to (configuration.keyboard == Configuration.KEYBOARD_QWERTY).toString(),
            "HasFiveWayNavigation" to (configuration.navigation == Configuration.NAVIGATION_DPAD).toString(),
            "Screen.Density" to metrics.densityDpi.toString(),
            "Screen.Width" to metrics.widthPixels.toString(),
            "Screen.Height" to metrics.heightPixels.toString(),
            "Platforms" to Build.SUPPORTED_ABIS.joinToString(","),
            "Features" to packages.systemAvailableFeatures.mapNotNull { it.name }.joinToString(","),
            "Locales" to context.assets.locales.filter { it.isNotBlank() }
                .joinToString(",") { it.replace('-', '_') },
            "SharedLibraries" to packages.systemSharedLibraryNames.orEmpty().joinToString(","),
            "GL.Version" to activity.deviceConfigurationInfo.reqGlEsVersion.toString(),
            "GL.Extensions" to glExtensions().joinToString(","),
            "Client" to "android-google",
            "GSF.version" to "203615037",
            "Vending.version" to "82201710",
            "Vending.versionString" to "22.0.17-21 [0] [PR] 332555730",
            "Roaming" to "mobile-notroaming",
            "TimeZone" to "UTC-10",
            "CellOperator" to "310",
            "SimOperator" to "38",
        )
        return Properties().apply { values.forEach { (name, value) -> setProperty(name, value) } }
    }

    /** Asks the graphics driver through a tiny off-screen context. */
    private fun glExtensions(): List<String> = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0)
        val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val glContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, contextAttributes, 0)
        val surfaceAttributes = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], surfaceAttributes, 0)
        try {
            check(EGL14.eglMakeCurrent(display, surface, surface, glContext))
            GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty().split(' ').filter { it.isNotBlank() }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, glContext)
        }
    }.getOrDefault(emptyList())
}
