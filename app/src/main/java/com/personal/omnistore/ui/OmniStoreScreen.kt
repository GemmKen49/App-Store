package com.personal.omnistore.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Tab(val label: String, val symbol: String) {
    SEARCH("Search", "⌕"),
    APPS("My apps", "▤"),
    SETTINGS("Settings", "⚙"),
}

internal val screenPadding = PaddingValues(16.dp)
internal val itemSpacing = Arrangement.spacedBy(12.dp)

@Composable
fun OmniStoreScreen(viewModel: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.SEARCH) }
    val message by viewModel.message.collectAsStateWithLifecycle()
    val openApps by viewModel.openAppsRequest.collectAsStateWithLifecycle()
    LaunchedEffect(openApps) {
        if (openApps) {
            tab = Tab.APPS
            // Opening "My apps" from a notification also leaves any open app page.
            viewModel.closeDetail()
            viewModel.closeImport()
            viewModel.requestOpenApps(false)
        }
    }

    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()

    // A search box that was being typed in must not keep the keyboard when another page opens.
    val focus = LocalFocusManager.current
    LaunchedEffect(tab, detail != null, importing != null) { focus.clearFocus() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = { Text(item.symbol) },
                            label = { Text(item.label) },
                        )
                    }
                }
            },
            snackbarHost = { MessageBar(message, viewModel) },
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                when (tab) {
                    Tab.SEARCH -> SearchTab(viewModel)
                    Tab.APPS -> AppsTab(viewModel)
                    Tab.SETTINGS -> SettingsTab(viewModel)
                }
            }
        }
        importing?.let { ImportScreen(it, viewModel) }
        detail?.let { DetailScreen(it, viewModel) }
    }
}

@Composable
internal fun MessageBar(message: String?, viewModel: MainViewModel) {
    message?.let { text ->
        Snackbar(
            modifier = Modifier.padding(12.dp),
            action = { TextButton(onClick = viewModel::dismissMessage) { Text("OK") } },
        ) { Text(text) }
    }
}
