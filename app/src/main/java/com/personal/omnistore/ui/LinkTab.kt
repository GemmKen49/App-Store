package com.personal.omnistore.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
fun LinkTab(viewModel: MainViewModel) {
    var url by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(screenPadding),
        verticalArrangement = itemSpacing,
    ) {
        Text("Paste a GitHub repository, F-Droid, IzzyOnDroid or Google Play page, a direct APK link, or a web page that lists APKs.")
        OutlinedTextField(url, { url = it }, label = { Text("https://…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            filter,
            { filter = it },
            label = { Text("File name filter (optional regex)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                if (viewModel.addLink(url, filter)) {
                    url = ""
                    filter = ""
                }
            },
            enabled = url.isNotBlank(),
        ) { Text("Add to My apps") }
    }
}
