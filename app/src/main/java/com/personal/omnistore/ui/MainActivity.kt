package com.personal.omnistore.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handle(intent, fresh = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setContent {
            MaterialTheme(colorScheme = appColors()) {
                OmniStoreScreen(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent, fresh = false)
    }

    override fun onResume() {
        super.onResume()
        viewModel.resumeInstalls()
    }

    private fun handle(intent: Intent, fresh: Boolean) {
        if (intent.getBooleanExtra(EXTRA_OPEN_APPS, false)) viewModel.requestOpenApps()
        val shared = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> stream(intent)
            else -> null
        }
        when {
            // Only content links are read, which the sending app has granted access to.
            shared?.scheme == "content" -> viewModel.installFile(shared)
            shared?.scheme == "https" && !viewModel.openSharedLink(shared.toString(), directOk = false) -> {
                // Not an app page (a GitHub profile, say), so the browser gets it back.
                openInBrowser(shared)
                if (fresh) finish() else moveTaskToBack(true)
            }
            intent.action == Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.let { viewModel.openSharedLink(it, directOk = true) }
        }
    }

    private fun openInBrowser(uri: Uri) {
        // An address OmniStore does not claim resolves to the default browser.
        val browser = packageManager
            .resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != packageName }
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(browser)) }
    }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    companion object {
        const val EXTRA_OPEN_APPS = "open_apps"
    }
}

/** The phone's own colours on Android 12 and newer, otherwise the standard palette. */
@Composable
private fun appColors(): ColorScheme {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
}
