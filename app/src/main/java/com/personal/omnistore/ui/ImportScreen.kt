package com.personal.omnistore.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Pick installed apps to add to "My apps". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(state: ImportState, viewModel: MainViewModel) {
    BackHandler(onBack = viewModel::closeImport)
    val all = state.items.isNotEmpty() && state.selected.size == state.items.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Import installed apps") },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeImport, modifier = Modifier.size(64.dp)) {
                        Text(
                            "←",
                            style = MaterialTheme.typography.displaySmall,
                            modifier = Modifier.semantics { contentDescription = "Back" },
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { viewModel.selectAllImports(!all) }, enabled = state.items.isNotEmpty()) {
                        Text(if (all) "None" else "All")
                    }
                },
            )
        },
        bottomBar = {
            Button(
                onClick = viewModel::confirmImport,
                enabled = state.selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            ) { Text("Import ${state.selected.size} app(s)") }
        },
    ) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets),
            contentPadding = screenPadding,
            verticalArrangement = itemSpacing,
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Pick the source each app came from. An update from a different source is usually " +
                            "signed differently, and Android will refuse it. GitHub apps cannot be matched " +
                            "automatically; add those from Search.",
                    )
                    state.notes.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (state.loading) {
                        CircularProgressIndicator()
                        Text("Looking up your apps")
                    } else if (state.items.isEmpty()) {
                        Text("No more installed apps were found in your sources")
                    }
                }
            }
            items(state.items, key = { it.packageName }) { item ->
                val chosen = state.selected[item.packageName]
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(
                        checked = chosen != null,
                        onCheckedChange = { checked ->
                            viewModel.selectImport(item.packageName, item.refs.first().second.takeIf { checked })
                        },
                    )
                    Column {
                        Text(item.label, style = MaterialTheme.typography.titleMedium)
                        Text(item.packageName, style = MaterialTheme.typography.bodySmall)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item.refs.forEach { (name, ref) ->
                                FilterChip(
                                    selected = (chosen ?: item.refs.first().second) == ref,
                                    onClick = { viewModel.selectImport(item.packageName, ref) },
                                    label = { Text(name) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
