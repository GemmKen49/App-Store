package com.personal.omnistore.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.personal.omnistore.background.TaskService
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.ManualOption
import com.personal.omnistore.core.SourceType
import com.personal.omnistore.core.SpeedMeter
import com.personal.omnistore.core.TextFormat
import com.personal.omnistore.core.TrackedApp
import com.personal.omnistore.core.UpdateStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(state: DetailState, viewModel: MainViewModel) {
    val tracked by viewModel.tracked.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val fractions by viewModel.fractions.collectAsStateWithLifecycle()
    val queued by viewModel.queued.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val key = state.app.ref.key
    val saved = tracked.firstOrNull { it.ref.key == key }
    val app = saved ?: state.app
    val details = state.details
    val packageName = app.packageName ?: details?.packageName

    // Re-read after returning from the installer, uninstaller or app info.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val installedVersion = remember(app, refresh, busy[key]) { viewModel.installedVersion(app) }
    val installed = remember(app, refresh, busy[key]) { viewModel.isInstalled(packageName) }
    val status = remember(app, refresh, busy[key]) { viewModel.status(app) }

    var menu by remember { mutableStateOf(false) }
    var viewing by rememberSaveable(key) { mutableStateOf<Int?>(null) }

    BackHandler(onBack = viewModel::closeDetail)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(app.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = viewModel::closeDetail) { Text("←") } },
                actions = {
                    TextButton(onClick = { share(context, app) }) { Text("Share") }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("⋮") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Manual download") },
                                onClick = {
                                    menu = false
                                    viewModel.openManualDownload()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("App info") },
                                enabled = installed,
                                onClick = {
                                    menu = false
                                    openAppInfo(context, packageName.orEmpty())
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { MessageBar(message, viewModel) },
    ) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets),
            contentPadding = screenPadding,
            verticalArrangement = itemSpacing,
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon: Any? = remember(details?.iconUrl, packageName, refresh) {
                        details?.iconUrl ?: packageName?.let(viewModel::installedIcon)
                    }
                    AsyncImage(model = icon, contentDescription = null, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)))
                    SelectionContainer {
                        Column {
                            Text(app.title, style = MaterialTheme.typography.titleLarge)
                            Text(packageName ?: "Package name known after first download")
                            Text(listOfNotNull(details?.developer, app.ref.source.label).joinToString(" · "))
                        }
                    }
                }
            }
            item {
                Column {
                    (details?.versionName ?: app.latestVersionName)?.let { Text("Latest: $it") }
                    installedVersion?.let { Text("Installed: $it") }
                    Text("Download size: ${details?.size?.let(SpeedMeter::size) ?: "Unknown"}")
                }
            }
            item {
                val saveId = TaskService.saveId(key)
                val installing = busy[key]
                val saving = busy[saveId]
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (installing != null) {
                        Progress(installing, fractions[key])
                        if (key in queued) OutlinedButton(onClick = { viewModel.cancelInstall(app) }) { Text("Cancel") }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (installed) {
                                OutlinedButton(onClick = { uninstall(context, packageName.orEmpty()) }) { Text("Uninstall") }
                                if (status == UpdateStatus.UPDATE_AVAILABLE) {
                                    Button(onClick = { viewModel.installFromPage(app) }) { Text("Update") }
                                } else {
                                    Button(onClick = { launchApp(context, packageName.orEmpty()) }) { Text("Open") }
                                }
                            } else {
                                Button(onClick = { viewModel.installFromPage(app) }) {
                                    Text(if (key in queued) "Resume install" else "Install")
                                }
                            }
                            if (key in queued) {
                                OutlinedButton(onClick = { viewModel.cancelInstall(app) }) { Text("Cancel") }
                            }
                        }
                    }
                    if (saving != null) {
                        Progress(saving, fractions[saveId])
                        TextButton(onClick = { viewModel.cancelDownload(app) }) { Text("Cancel manual download") }
                    }
                }
            }
            if (saved != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = !saved.excluded, onCheckedChange = { viewModel.setExcluded(saved, !it) })
                        Text("Include in the nightly check")
                    }
                }
            }
            if (state.loading) item { CircularProgressIndicator() }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (!state.loading) {
                item { Section("Changelog", details?.changelog ?: "No changelogs") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider()
                        Text("Previews", style = MaterialTheme.typography.titleMedium)
                        val shots = details?.screenshots.orEmpty()
                        if (shots.isEmpty()) {
                            Text("No previews")
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(shots) { index, url ->
                                    AsyncImage(
                                        model = url,
                                        contentDescription = "Preview ${index + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(width = 130.dp, height = 220.dp)
                                            .clickable { viewing = index },
                                    )
                                }
                            }
                        }
                    }
                }
                item { Section("Description", details?.description ?: "No description") }
            }
        }
    }

    state.manual?.let { options ->
        ManualDownloadDialog(app, options, state.manualLoading, viewModel)
    }
    val shots = details?.screenshots.orEmpty()
    viewing?.let { index ->
        if (index in shots.indices) {
            ImageViewer(shots, index, message, viewModel, onClose = { viewing = null })
        }
    }
}

@Composable
private fun Progress(text: String, fraction: Float?) {
    if (fraction != null) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Text(text)
}

@Composable
private fun Section(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text(title, style = MaterialTheme.typography.titleMedium)
        LinkedText(body)
    }
}

/** Selectable text in which web addresses open the browser. */
@Composable
private fun LinkedText(text: String) {
    val color = MaterialTheme.colorScheme.primary
    val annotated = remember(text, color) {
        buildAnnotatedString {
            val styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
            var position = 0
            TextFormat.links(text).forEach { link ->
                append(text.substring(position, link.start))
                withLink(LinkAnnotation.Url(link.url, styles)) { append(link.url) }
                position = link.end
            }
            append(text.substring(position))
        }
    }
    SelectionContainer { Text(annotated) }
}

@Composable
private fun ManualDownloadDialog(app: TrackedApp, options: List<ManualOption>, loading: Boolean, viewModel: MainViewModel) {
    var code by rememberSaveable { mutableStateOf("") }
    val isPlay = app.ref.source == SourceType.PLAY
    AlertDialog(
        onDismissRequest = { viewModel.closeManualDownload() },
        title = { Text("Manual download") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text("Saves the APK to Download/OmniStore without installing it.")
                if (loading) CircularProgressIndicator()
                if (!loading && options.isEmpty()) Text("Nothing available to download")
                options.forEach { option ->
                    TextButton(onClick = { viewModel.download(app, option.choice) }) {
                        Text(listOfNotNull(option.label, option.size?.let(SpeedMeter::size)).joinToString(" · "))
                    }
                }
                if (isPlay) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { value -> code = value.filter { it.isDigit() } },
                        label = { Text("Or an older version code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    TextButton(onClick = { viewModel.download(app, code) }, enabled = code.isNotEmpty()) {
                        Text("Download this version")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.closeManualDownload() }) { Text("Close") } },
    )
}

private fun start(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

private fun share(context: Context, app: TrackedApp) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Links.shareLink(app.ref))
    start(context, Intent.createChooser(send, app.title))
}

private fun uninstall(context: Context, packageName: String) =
    start(context, Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)))

private fun openAppInfo(context: Context, packageName: String) = start(
    context,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

private fun launchApp(context: Context, packageName: String) {
    context.packageManager.getLaunchIntentForPackage(packageName)?.let { start(context, it) }
}
