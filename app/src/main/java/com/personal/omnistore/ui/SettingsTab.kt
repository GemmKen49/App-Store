package com.personal.omnistore.ui

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.omnistore.core.SpeedMeter
import com.personal.omnistore.core.UpdateStatus
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsTab(viewModel: MainViewModel) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(screenPadding),
        verticalArrangement = itemSpacing,
    ) {
        InstallPermission()
        HorizontalDivider()
        NightlyCheck(viewModel)
        HorizontalDivider()
        Downloads(viewModel)
        HorizontalDivider()
        Storage(viewModel)
        HorizontalDivider()
        AppList(viewModel)
        HorizontalDivider()
        PlayAccount(viewModel)
        HorizontalDivider()
        GitHubAccount(viewModel)
        HorizontalDivider()
        Repositories(viewModel)
    }
}

@Composable
private fun Downloads(viewModel: MainViewModel) {
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    Heading("Downloads")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(checked = wifiOnly, onCheckedChange = viewModel::setWifiOnly)
        Text("Download apps on Wi-Fi only")
    }
    Text("Applies to unmetered connections. Searching works on any connection; update checks have their own switch above.")
}

@Composable
private fun Storage(viewModel: MainViewModel) {
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val changed by viewModel.storageChanged.collectAsStateWithLifecycle()
    var used by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(busy.size, changed) { used = viewModel.storageUsed() }
    Heading("Storage")
    Text(used?.let { "Downloads and cached pictures: ${SpeedMeter.size(it)}" } ?: "Measuring")
    Text("Installs that are running or paused keep their files.")
    Button(onClick = viewModel::clearStorage, enabled = used != 0L, modifier = Modifier.fillMaxWidth()) {
        Text("Clear downloads")
    }
}

@Composable
private fun AppList(viewModel: MainViewModel) {
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::exportBackup)
    }
    // Any type, because file managers often label JSON files differently.
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importBackup)
    }
    val idle = busy[MainViewModel.BACKUP] == null
    Heading("App list")
    Button(onClick = { viewModel.openImport() }, modifier = Modifier.fillMaxWidth()) { Text("Import installed apps") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { export.launch("omnistore-backup.json") }, enabled = idle, modifier = Modifier.weight(1f)) {
            Text("Back up")
        }
        Button(onClick = { restore.launch(arrayOf("*/*")) }, enabled = idle, modifier = Modifier.weight(1f)) {
            Text("Restore")
        }
    }
    Text("A backup holds your app list, repositories and the Wi-Fi setting. It never holds sign-ins.")
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, secret: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun InstallPermission() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = context.packageManager.canRequestPackageInstalls()
    }
    Heading("Install permission")
    Text(if (allowed) "OmniStore may install apps." else "Android needs your permission before OmniStore can install apps.")
    if (!allowed) {
        Button(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            )
        }) { Text("Allow installs") }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun NightlyCheck(viewModel: MainViewModel) {
    val schedule by viewModel.schedule.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val apps by viewModel.tracked.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val power = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    val notifications = remember { context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    var unrestricted by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    var notify by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    var exact by remember { mutableStateOf(viewModel.canUseExactAlarms) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        unrestricted = power.isIgnoringBatteryOptimizations(context.packageName)
        notify = notifications.areNotificationsEnabled()
        exact = viewModel.canUseExactAlarms
        refresh++
        viewModel.refreshSchedule()
    }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }
    }
    val packageUri = Uri.parse("package:${context.packageName}")
    fun format(time: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

    Heading("Nightly update check")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(checked = schedule.enabled, onCheckedChange = viewModel::setNightlyCheck)
        Text("Check every night at 1:00 and notify me")
    }
    Text("Updates are never installed without you.")
    val nightlyWifi by viewModel.nightlyWifiOnly.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(checked = nightlyWifi, onCheckedChange = viewModel::setNightlyWifiOnly)
        Text("Nightly check on Wi-Fi only")
    }
    Text("Apps switched off on their own page are skipped, also by Check now.")
    if (schedule.enabled && schedule.nextRun > 0) Text("Next check: ${format(schedule.nextRun)}")
    if (schedule.lastSuccess > 0) Text("Last complete check: ${format(schedule.lastSuccess)}")
    // Counted now rather than read from the last check, so installed updates disappear from it.
    val updates = remember(apps, refresh, busy) {
        apps.count { !it.excluded && viewModel.status(it) == UpdateStatus.UPDATE_AVAILABLE }
    }
    Text(if (updates == 1) "1 update available" else "$updates updates available")
    val problems = schedule.lastResult.replace(Regex("^\\d+ update\\(s\\) available\\.?\\s*"), "")
    if (problems.isNotEmpty()) Text(problems)
    Button(onClick = viewModel::checkAll, enabled = MainViewModel.CHECK_ALL !in busy) {
        Text(busy[MainViewModel.CHECK_ALL] ?: "Check now")
    }
    if (!notify) {
        Button(onClick = {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("Turn on notifications") }
    }
    if (!unrestricted) {
        Text("For a reliable 1:00 check and long downloads, let OmniStore ignore battery optimisation.")
        Button(onClick = { open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)) }) {
            Text("Allow background activity")
        }
    }
    if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Button(onClick = { open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)) }) {
            Text("Allow exact alarms")
        }
    }
}

@Composable
private fun PlayAccount(viewModel: MainViewModel) {
    val account by viewModel.playAccount.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val progress = busy[MainViewModel.PLAY]
    val context = LocalContext.current
    var email by rememberSaveable { mutableStateOf("") }
    // Only needed when Google's page does not reveal the account. Not saveable, like the token.
    var pendingToken by remember { mutableStateOf<String?>(null) }
    var typedEmail by remember { mutableStateOf("") }
    // Deliberately not saveable: the token should not end up in saved instance state.
    var token by remember { mutableStateOf("") }
    var manual by rememberSaveable { mutableStateOf(false) }
    val googleLogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val address = result.data?.getStringExtra(GoogleLoginActivity.EXTRA_EMAIL).orEmpty()
        val oauth = result.data?.getStringExtra(GoogleLoginActivity.EXTRA_TOKEN)
        if (oauth != null) {
            if (address.contains('@')) viewModel.signInWithGoogle(address, oauth) else pendingToken = oauth
        }
    }
    pendingToken?.let { oauth ->
        AlertDialog(
            onDismissRequest = { pendingToken = null },
            title = { Text("Account email") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Google's page did not show which account signed in. Type its email to finish.")
                    Field(typedEmail, { typedEmail = it }, "Account email")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.signInWithGoogle(typedEmail.trim(), oauth)
                        pendingToken = null
                    },
                    enabled = typedEmail.contains('@'),
                ) { Text("Sign in") }
            },
            dismissButton = { TextButton(onClick = { pendingToken = null }) { Text("Cancel") } },
        )
    }

    Heading("Google Play account")
    Text("Use a spare account only. Unofficial access can get an account suspended.")
    val signedIn = account
    if (signedIn != null) {
        Text("Signed in as $signedIn")
        Button(onClick = viewModel::signOutPlay, enabled = progress == null) { Text("Sign out") }
    } else {
        Button(
            onClick = { googleLogin.launch(GoogleLoginActivity.intent(context)) },
            enabled = progress == null,
        ) { Text(progress ?: "Sign in with Google") }
        TextButton(onClick = { manual = !manual }) {
            Text(if (manual) "Hide manual sign-in" else "Use an AAS token instead")
        }
        if (manual) {
            Field(email, { email = it }, "Account email")
            Field(token, { token = it }, "AAS token (aas_et/…)", secret = true)
            Button(
                onClick = { viewModel.signInPlay(email, token) },
                enabled = progress == null && email.isNotBlank() && token.isNotBlank(),
            ) { Text("Sign in with token") }
        }
    }
}

@Composable
private fun GitHubAccount(viewModel: MainViewModel) {
    val signedIn by viewModel.githubSignedIn.collectAsStateWithLifecycle()
    val code by viewModel.githubCode.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var clientId by rememberSaveable { mutableStateOf(viewModel.githubClientId) }
    var token by remember { mutableStateOf("") }

    fun open(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    Heading("GitHub account")
    val waiting = code
    if (signedIn) {
        Text("Signed in. The hourly request limit is much higher.")
        Button(onClick = { viewModel.saveGitHubToken("") }) { Text("Sign out") }
    } else if (waiting != null) {
        Text("Enter this code on GitHub, approve, then come back here:")
        Text(waiting.userCode, style = MaterialTheme.typography.headlineMedium)
        Button(onClick = {
            clipboard.setText(AnnotatedString(waiting.userCode))
            open(waiting.verificationUrl)
        }) { Text("Copy code and open GitHub") }
        TextButton(onClick = viewModel::cancelGitHubSignIn) { Text("Cancel") }
    } else {
        Text("Signing in avoids most rate limits.")
        Text("Option 1: sign in with a code. Create a GitHub OAuth app once with Device Flow enabled, then paste its client ID.")
        TextButton(onClick = { open("https://github.com/settings/applications/new") }) { Text("Create OAuth app") }
        Field(clientId, { clientId = it }, "Client ID")
        Button(onClick = { viewModel.startGitHubSignIn(clientId) }, enabled = clientId.isNotBlank()) {
            Text("Sign in with GitHub")
        }
        Text("Option 2: create a token with no boxes ticked and paste it.")
        TextButton(onClick = { open("https://github.com/settings/tokens/new?description=OmniStore") }) {
            Text("Create token")
        }
        Field(token, { token = it }, "Token", secret = true)
        Button(
            onClick = {
                viewModel.saveGitHubToken(token)
                token = ""
            },
            enabled = token.isNotBlank(),
        ) { Text("Save token") }
    }
}

@Composable
private fun Repositories(viewModel: MainViewModel) {
    val repos by viewModel.repos.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    var fingerprint by rememberSaveable { mutableStateOf("") }

    Heading("F-Droid repositories")
    repos.forEach { repo ->
        Column {
            Text(repo.name, style = MaterialTheme.typography.titleMedium)
            Text(repo.url)
            Text(if (repo.fingerprint.isBlank()) "Key not pinned yet" else "Key ${repo.fingerprint.take(16)}…")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { viewModel.syncRepo(repo.url) }, enabled = repo.url !in busy) {
                    Text(busy[repo.url] ?: "Sync")
                }
                TextButton(onClick = { viewModel.removeRepo(repo.url) }) { Text("Remove") }
            }
        }
    }
    Field(url, { url = it }, "Repository URL")
    Field(fingerprint, { fingerprint = it }, "Fingerprint (recommended)")
    Button(
        onClick = {
            viewModel.addRepo(url, fingerprint)
            url = ""
            fingerprint = ""
        },
        enabled = url.isNotBlank(),
    ) { Text("Add repository") }
}
