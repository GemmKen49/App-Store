package com.personal.omnistore.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus

@Composable
fun AppsTab(viewModel: MainViewModel) {
    val apps by viewModel.tracked.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val queued by viewModel.queued.collectAsStateWithLifecycle()
    // Re-reads installed versions after returning from the system installer or uninstaller.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    LazyColumn(contentPadding = screenPadding, verticalArrangement = itemSpacing) {
        item {
            val progress = busy[MainViewModel.CHECK_ALL]
            Button(onClick = viewModel::checkAll, enabled = progress == null && apps.isNotEmpty()) {
                Text(progress ?: "Check for updates")
            }
        }
        if (apps.isEmpty()) {
            item { Text("Nothing tracked yet. Add apps from Search or Add link.") }
        }
        items(apps, key = { it.ref.key }) { app ->
            val status = remember(app, refresh) { viewModel.status(app) }
            val version = remember(app, refresh) { viewModel.installedVersion(app) }
            TrackedCard(app, status, version, busy[app.ref.key], app.ref.key in queued, viewModel)
        }
    }
}

@Composable
private fun TrackedCard(
    app: TrackedApp,
    status: UpdateStatus,
    installedVersion: String?,
    progress: String?,
    queued: Boolean,
    viewModel: MainViewModel,
) {
    var linking by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { viewModel.open(app) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(app.title, style = MaterialTheme.typography.titleMedium)
            Text("${app.ref.source.label} · ${app.packageName ?: app.ref.id}")
            Text(status.label, color = MaterialTheme.colorScheme.primary)
            if (app.excluded) Text("Skipped by the nightly check")
            installedVersion?.let { Text("Installed: $it") }
            app.latestVersionName?.let { Text("Latest: $it") }
            if (progress != null) {
                Text(progress)
                if (queued) TextButton(onClick = { viewModel.cancelInstall(app) }) { Text("Cancel") }
            } else {
                if (queued) {
                    Text("Download paused. It continues by itself, or tap below.")
                    Row {
                        TextButton(onClick = { viewModel.install(app) }) { Text("Resume now") }
                        TextButton(onClick = { viewModel.cancelInstall(app) }) { Text("Cancel download") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.install(app) }) {
                        Text(
                            when (status) {
                                UpdateStatus.UPDATE_AVAILABLE -> "Update"
                                UpdateStatus.NOT_INSTALLED -> "Install"
                                else -> "Reinstall"
                            },
                        )
                    }
                    TextButton(onClick = { viewModel.check(app.ref) }) { Text("Check") }
                    TextButton(onClick = { viewModel.remove(app) }) { Text("Remove") }
                }
                if (app.packageName == null) {
                    TextButton(onClick = { linking = true }) { Text("Link an installed app") }
                }
            }
        }
    }
    if (linking) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { linking = false },
            title = { Text("Package name") },
            text = {
                OutlinedTextField(name, { name = it }, label = { Text("com.example.app") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.linkPackage(app, name)
                    linking = false
                }) { Text("Link") }
            },
            dismissButton = { TextButton(onClick = { linking = false }) { Text("Cancel") } },
        )
    }
}
