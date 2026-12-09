package com.sellerorders.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sellerorders.app.plenty.PlentyArticle

/** Aktive Artikel mit Bestand; je Artikel „max. Stück pro Paket“ einstellbar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticlesScreen(state: UiState, vm: OrdersViewModel) {
    var query by remember { mutableStateOf("") }
    var onlyMissing by remember { mutableStateOf(false) }
    val limits = state.articles.maxPerPackage
    val list = state.articles.articles.filter { a ->
        (query.isBlank() || listOfNotNull(a.name, a.number, a.variationId.toString())
            .any { it.contains(query.trim(), ignoreCase = true) }) &&
            (!onlyMissing || limits[a.variationId] == null)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Artikel & Paketgrößen") },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = {
                    IconButton(onClick = vm::refreshArticles, enabled = !state.articlesLoading) {
                        Icon(Icons.Default.Refresh, "Aktualisieren")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.articlesLoading,
            onRefresh = vm::refreshArticles,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Text(
                        "Alle aktiven Artikel mit Lagerbestand. Trage ein, wie viele Stück maximal in ein Paket passen. " +
                            "Danach schlägt die App bei großen Aufträgen die Aufteilung in Lieferaufträge vor. " +
                            "Die Werte werden auf diesem Handy gespeichert.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                item {
                    OutlinedTextField(query, { query = it }, placeholder = { Text("Suche: Name, Artikelnummer") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    FilterChip(selected = onlyMissing, onClick = { onlyMissing = !onlyMissing },
                        label = { Text("Nur ohne Paketgröße (${state.articles.articles.count { limits[it.variationId] == null }})") })
                }
                state.articlesError?.let { item { Banner(it, isError = true) } }
                if (!state.plentyEnabled) item { Banner("Plentymarkets ist nicht eingerichtet.", isError = false) }
                if (list.isEmpty() && !state.articlesLoading) item { Text("Keine Artikel gefunden.", Modifier.padding(16.dp)) }
                items(list, key = { it.variationId }) { a -> ArticleRow(a, limits[a.variationId], vm) }
            }
        }
    }
}

@Composable
private fun ArticleRow(a: PlentyArticle, max: Int?, vm: OrdersViewModel) {
    var text by remember(a.variationId, max) { mutableStateOf(max?.toString() ?: "") }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.name, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(a.number?.let { "Nr. $it" }, "Bestand ${a.stockNet.toInt()}").joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { v ->
                    text = v.filter(Char::isDigit).take(4)
                    vm.setMaxPerPackage(a.variationId, text.toIntOrNull())
                },
                label = { Text("Max./Paket") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(110.dp),
            )
        }
    }
}
