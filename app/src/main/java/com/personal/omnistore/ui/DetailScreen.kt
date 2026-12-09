package com.personal.omnistore.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.personal.omnistore.core.VersionGroups
import com.personal.omnistore.core.Versions
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(state: DetailState, viewModel: MainViewModel) {
    val tracked by viewModel.tracked.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val fractions by viewModel.fractions.collectAsStateWithLifecycle()
    val queued by viewModel.queued.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val readPermissions by viewModel.permissions.collectAsStateWithLifecycle()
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
    var linking by remember { mutableStateOf(false) }
    var viewing by rememberSaveable(key) { mutableStateOf<Int?>(null) }

    BackHandler(onBack = viewModel::closeDetail)

    // Uninstall first, then install the chosen older version once the app is really gone.
    var replacing by remember { mutableStateOf<ReplaceRequest?>(null) }
    var returned by remember { mutableStateOf(false) }
    val uninstaller = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { returned = true }
    LaunchedEffect(replacing, returned) {
        val request = replacing
        if (request != null && returned) {
            // The result code differs between Android versions, so look at the phone instead.
            var tries = 0
            while (viewModel.isInstalled(packageName) && tries++ < 10) delay(500)
            if (!viewModel.isInstalled(packageName)) viewModel.installVersion(app, request.choice)
            replacing = null
            returned = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(app.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeDetail, modifier = Modifier.size(64.dp)) {
                        Text(
                            "←",
                            style = MaterialTheme.typography.displaySmall,
                            modifier = Modifier.semantics { contentDescription = "Back" },
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { share(context, app) }) { Text("Share") }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Text("⋮", style = MaterialTheme.typography.headlineSmall)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val close = { menu = false }
                            val idle = busy[key] == null
                            MenuEntry("Manual download", close) { viewModel.openOptions(app, install = false) }
                            MenuEntry("App info", close, enabled = installed) { openAppInfo(context, packageName.orEmpty()) }
                            MenuEntry("Version history", close, enabled = idle) { viewModel.openOptions(app, install = true) }
                            if (installed) MenuEntry("Reinstall", close, enabled = idle) { viewModel.installFromPage(app) }
                            if (saved != null) {
                                MenuEntry("Check for update", close, enabled = idle) { viewModel.check(saved) }
                                if (status == UpdateStatus.UPDATE_AVAILABLE) {
                                    MenuEntry("Ignore this version", close) { viewModel.setIgnored(saved, true) }
                                }
                                if (status == UpdateStatus.IGNORED) {
                                    MenuEntry("Stop ignoring this version", close) { viewModel.setIgnored(saved, false) }
                                }
                                if (saved.packageName == null) MenuEntry("Link an installed app", close) { linking = true }
                                MenuEntry("Remove from My apps", close) { viewModel.remove(saved) }
                            }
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
                val running = busy[key]
                val saving = busy[saveId]
                val paused = key in queued
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (running != null && running != MainViewModel.CHECKING) {
                        Progress(running, fractions[key])
                        ButtonRow {
                            OutlinedButton(onClick = { viewModel.cancelInstall(app) }, modifier = Modifier.weight(1f)) {
                                Text("Cancel")
                            }
                        }
                    } else {
                        if (running != null) Progress(running, null)
                        val idle = running == null
                        ButtonRow {
                            val half = Modifier.weight(1f)
                            when {
                                paused -> {
                                    OutlinedButton(onClick = { viewModel.cancelInstall(app) }, modifier = half) {
                                        Text("Cancel")
                                    }
                                    Button(onClick = { viewModel.install(app) }, enabled = idle, modifier = half) {
                                        Text("Resume")
                                    }
                                }
                                installed -> {
                                    OutlinedButton(
                                        onClick = { uninstall(context, packageName.orEmpty()) },
                                        enabled = idle,
                                        modifier = half,
                                    ) { Text("Uninstall") }
                                    if (status == UpdateStatus.UPDATE_AVAILABLE) {
                                        Button(onClick = { viewModel.installFromPage(app) }, enabled = idle, modifier = half) {
                                            Text("Update")
                                        }
                                    } else {
                                        val launchable = remember(packageName, refresh) {
                                            context.packageManager.getLaunchIntentForPackage(packageName.orEmpty()) != null
                                        }
                                        Button(
                                            onClick = { launchApp(context, packageName.orEmpty()) },
                                            enabled = launchable,
                                            modifier = half,
                                        ) { Text("Open") }
                                    }
                                }
                                else -> {
                                    OutlinedButton(
                                        onClick = { viewModel.addFromPage(app) },
                                        enabled = saved == null,
                                        modifier = half,
                                    ) { Text(if (saved == null) "Track" else "Tracked") }
                                    Button(onClick = { viewModel.installFromPage(app) }, enabled = idle, modifier = half) {
                                        Text("Install")
                                    }
                                }
                            }
                        }
                    }
                    if (status == UpdateStatus.IGNORED) Text("The newest version is ignored")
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
                item { Section("Changelog", details?.changelog ?: "No changelogs", previewLines = 1) }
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
                item { Section("Description", details?.description ?: "No description", previewLines = 3) }
                item {
                    PermissionSection(
                        listed = details?.permissions ?: readPermissions[key],
                        onDevice = remember(packageName, refresh) { viewModel.installedPermissions(packageName) },
                        busy = busy[key] != null,
                        onRead = { viewModel.readPermissions(app) },
                        label = viewModel::permissionLabel,
                    )
                }
            }
        }
    }

    state.options?.let { options ->
        OptionsDialog(
            app, options, state.optionsLoading, state.optionsInstall, installed, installedVersion,
            onReplace = { choice ->
                replacing = ReplaceRequest(choice)
                returned = false
                @Suppress("DEPRECATION")
                val uninstall = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName.orEmpty(), null))
                    .putExtra(Intent.EXTRA_RETURN_RESULT, true)
                uninstaller.launch(uninstall)
            },
            viewModel = viewModel,
        )
    }
    if (linking) LinkDialog(app, viewModel, onClose = { linking = false })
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
private fun Section(title: String, body: String, previewLines: Int) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    var overflows by remember(body) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (overflows || expanded) {
                Text(if (expanded) "Show less" else "Show more", color = MaterialTheme.colorScheme.primary)
            }
        }
        LinkedText(body, if (expanded) Int.MAX_VALUE else previewLines) { if (!expanded) overflows = it }
    }
}

/** Selectable text in which web addresses open the browser. */
@Composable
private fun LinkedText(text: String, maxLines: Int, onOverflow: (Boolean) -> Unit) {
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
    SelectionContainer {
        Text(
            annotated,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { onOverflow(it.hasVisualOverflow) },
        )
    }
}

@Composable
private fun MenuEntry(text: String, close: () -> Unit, enabled: Boolean = true, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        enabled = enabled,
        onClick = {
            close()
            action()
        },
    )
}

private class ReplaceRequest(val choice: String?)

@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun PermissionSection(
    listed: List<String>?,
    onDevice: List<String>?,
    busy: Boolean,
    onRead: () -> Unit,
    label: (String) -> String,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text("Permissions", style = MaterialTheme.typography.titleMedium)
        val shown = listed ?: onDevice
        if (listed == null) {
            Text(
                if (onDevice == null) {
                    "This source does not list permissions before downloading."
                } else {
                    "These belong to the installed version."
                },
            )
            OutlinedButton(onClick = onRead, enabled = !busy) { Text("Download and read the latest version's") }
        }
        if (shown != null) {
            if (shown.isEmpty()) {
                Text("No permissions requested")
            } else {
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "Hide ${shown.size} permissions" else "Show ${shown.size} permissions")
                }
                if (open) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            shown.sorted().forEach { name ->
                                Column {
                                    Text(remember(name) { label(name) })
                                    Text(name, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Series (1.2) hold versions (1.2.3 latest, 1.2.2, ...); a version opens to show its files. */
@Composable
private fun VersionList(options: List<ManualOption>, choose: (ManualOption) -> Unit) {
    val groups = remember(options) { VersionGroups.group(options) }
    var openSeries by rememberSaveable { mutableStateOf<String?>(null) }
    var openVersion by rememberSaveable { mutableStateOf<String?>(null) }
    // The newest series starts open; an empty name means everything was closed by hand.
    val current = openSeries ?: groups.firstOrNull()?.name
    groups.forEach { group ->
        val seriesOpen = group.name == current
        Row(
            Modifier.fillMaxWidth().clickable { openSeries = if (seriesOpen) "" else group.name }.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(group.name, style = MaterialTheme.typography.titleSmall)
            Text(if (seriesOpen) "▾" else "▸")
        }
        if (seriesOpen) {
            group.versions.forEach { entry ->
                val expanded = openVersion == entry.version
                Column(Modifier.padding(start = 16.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { openVersion = if (expanded) null else entry.version }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(if (entry.latest) "${entry.version} · latest" else entry.version)
                        Text(if (expanded) "▾" else "▸")
                    }
                    if (expanded) {
                        entry.files.forEach { file ->
                            TextButton(onClick = { choose(file) }) {
                                Text(listOfNotNull(file.label, file.size?.let(SpeedMeter::size)).joinToString(" · "))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Version history (choosing installs) or manual download (choosing saves). */
@Composable
private fun OptionsDialog(
    app: TrackedApp,
    options: List<ManualOption>,
    loading: Boolean,
    install: Boolean,
    installed: Boolean,
    installedVersion: String?,
    onReplace: (String?) -> Unit,
    viewModel: MainViewModel,
) {
    var code by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<ManualOption?>(null) }
    val isPlay = app.ref.source == SourceType.PLAY
    fun choose(option: ManualOption) {
        // Android refuses an older version over a newer one, so that case needs an uninstall first.
        val older = install && installed &&
            (option.version.isBlank() || installedVersion == null || Versions.compare(option.version, installedVersion) < 0)
        when {
            older -> confirm = option
            install -> viewModel.installVersion(app, option.choice)
            else -> viewModel.download(app, option.choice)
        }
    }
    confirm?.let { option ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Uninstall and install this version?") },
            text = {
                Text(
                    "Android will not install ${option.version.ifBlank { option.label }} over the newer version " +
                        "that is installed. OmniStore can uninstall ${app.title} now (Android asks you to confirm) " +
                        "and then install it. This permanently deletes the app's data and settings, so back up " +
                        "anything you need first. The download starts after the uninstall. If this version is " +
                        "actually newer, cancel and use Update instead.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    viewModel.closeOptions()
                    onReplace(option.choice)
                }) { Text("Uninstall and install") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    AlertDialog(
        onDismissRequest = { viewModel.closeOptions() },
        title = { Text(if (install) "Version history" else "Manual download") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        !install -> "Saves the APK to Download/OmniStore without installing."
                        installed -> "Choosing an older version uninstalls the app first, which deletes its data. You confirm each step."
                        else -> "Choose a version to install."
                    },
                )
                if (isPlay) Text("Google Play lists only the newest version; older ones need their version code.")
                if (loading) CircularProgressIndicator()
                if (!loading && options.isEmpty()) Text("Nothing available")
                VersionList(options) { choose(it) }
                if (isPlay) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { value -> code = value.filter { it.isDigit() } },
                        label = { Text("Older version code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    TextButton(onClick = { choose(ManualOption("Version code $code", null, code)) }, enabled = code.isNotEmpty()) { Text("Use this version") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.closeOptions() }) { Text("Close") } },
    )
}

@Composable
private fun LinkDialog(app: TrackedApp, viewModel: MainViewModel, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Package name") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("com.example.app") }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = {
                viewModel.linkPackage(app, name)
                onClose()
            }) { Text("Link") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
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
