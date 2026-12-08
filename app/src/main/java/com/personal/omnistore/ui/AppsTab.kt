package com.personal.omnistore.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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

    val updates = remember(apps, refresh, busy) {
        apps.count { viewModel.status(it) == UpdateStatus.UPDATE_AVAILABLE }
    }

    val sorted = remember(apps, refresh, busy) {
        apps.sortedBy { it.title.lowercase() }.map { it to viewModel.status(it) }
    }
    val (outdated, current) = sorted.partition { it.second == UpdateStatus.UPDATE_AVAILABLE }

    LazyColumn(contentPadding = screenPadding, verticalArrangement = itemSpacing) {
        item {
            val progress = busy[MainViewModel.CHECK_ALL]
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (apps.size == 1) "1 App" else "${apps.size} Apps", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { viewModel.updateAll() }, enabled = updates > 0) {
                        Text(if (updates > 0) "Update all ($updates)" else "Update all")
                    }
                }
                progress?.let { Text(it) }
            }
        }
        if (apps.isEmpty()) {
            item { Text("Nothing tracked yet. Add apps from Search, or import installed apps in Settings.") }
        }
        // Apps with an update come first, then a divider, then the rest; each group is A to Z.
        items(outdated, key = { it.first.ref.key }) { (app, status) ->
            val version = remember(app, refresh, busy[app.ref.key]) { viewModel.installedVersion(app) }
            TrackedCard(app, status, version, busy[app.ref.key], app.ref.key in queued, viewModel)
        }
        if (outdated.isNotEmpty() && current.isNotEmpty()) item(key = "divider") { HorizontalDivider() }
        items(current, key = { it.first.ref.key }) { (app, status) ->
            val version = remember(app, refresh, busy[app.ref.key]) { viewModel.installedVersion(app) }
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
            } else if (queued) {
                Text("Download paused. It continues by itself; open to resume or cancel.")
            }
        }
    }
}
