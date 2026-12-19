package com.personal.omnistore.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import com.personal.omnistore.OmniApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Receives an APK or ZIP from "Open with" or "Share" and installs it. Only a small pop-up is shown over
 * the app that sent the file; Android's own confirmation appears on top of it.
 */
class InstallFileActivity : ComponentActivity() {
    private var text by mutableStateOf("Preparing the install")
    private var failure by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = fileOf(intent)
        // A restored activity would start the install a second time, so it just closes.
        if (savedInstanceState != null || uri == null || uri.scheme != "content") {
            finish()
            return
        }
        val container = (application as OmniApp).container
        lifecycleScope.launch {
            try {
                container.installLocal(uri) { text = it }
                finish()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure = error.message ?: error.javaClass.simpleName
            }
        }
        setContent {
            MaterialTheme(colorScheme = appColors()) {
                val problem = failure
                AlertDialog(
                    onDismissRequest = { if (problem != null) finish() },
                    properties = DialogProperties(dismissOnClickOutside = false),
                    title = { Text(if (problem != null) "Could not install" else "Installing") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (problem == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(problem ?: text)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { finish() }) { Text(if (problem != null) "OK" else "Close") }
                    },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun fileOf(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        else -> null
    }
}
