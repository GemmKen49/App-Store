package com.personal.omnistore.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.omnistore.core.Links
import com.personal.omnistore.core.SearchResult
import com.personal.omnistore.core.SourceType

@Composable
fun SearchTab(viewModel: MainViewModel) {
    val state by viewModel.search.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val tracked by viewModel.tracked.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    val link = remember(query) {
        if (query.trim().startsWith("https://", ignoreCase = true)) Links.classify(query) else null
    }
    val submit: () -> Unit = {
        if (link != null) viewModel.openLink(query, filter) else viewModel.runSearch(query)
    }

    LazyColumn(contentPadding = screenPadding, verticalArrangement = itemSpacing) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (link == null) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(SourceType.GITHUB, SourceType.FDROID, SourceType.PLAY).forEach { source ->
                            FilterChip(
                                selected = state.source == source,
                                onClick = { viewModel.selectSource(source) },
                                label = { Text(source.label) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search ${state.source.label} or paste a link") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            TextButton(onClick = {
                                query = ""
                                filter = ""
                            }) { Text("✕") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (link != null) {
                    Text("${link.source.label} link detected")
                    // Only sources that offer several files can use a filter.
                    if (link.source == SourceType.GITHUB || link.source == SourceType.DIRECT) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            label = { Text("File name filter (optional regex)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { submit() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Button(onClick = submit, enabled = query.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (link != null) "Open page" else "Search")
                }
                if (link == null) {
                    if (state.source == SourceType.FDROID) {
                        Text("The first search downloads each repository index and can take a minute.")
                    }
                    if (state.loading) CircularProgressIndicator()
                    if (state.searched && state.results.isEmpty()) Text("No results")
                }
            }
        }
        if (link == null) {
            items(state.results, key = { it.ref.key }) { result ->
                val isTracked = tracked.any { it.ref.key == result.ref.key }
                ResultCard(result, busy[result.ref.key], isTracked, viewModel)
            }
        }
    }
}

@Composable
private fun ResultCard(result: SearchResult, progress: String?, tracked: Boolean, viewModel: MainViewModel) {
    Card(Modifier.fillMaxWidth().clickable { viewModel.open(result) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(result.title, style = MaterialTheme.typography.titleMedium)
            Text(result.subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (tracked) Text("In My apps", color = MaterialTheme.colorScheme.primary)
            progress?.let { Text(it) }
        }
    }
}
