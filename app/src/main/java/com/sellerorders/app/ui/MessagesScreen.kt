package com.sellerorders.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sellerorders.app.mail.BuyerMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val msgDate = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)

fun formatEpoch(ms: Long): String = if (ms <= 0) "–" else msgDate.format(Date(ms))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(state: UiState, vm: OrdersViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Käufernachrichten") },
                navigationIcon = {
                    IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
                actions = {
                    IconButton(onClick = vm::refreshMessages, enabled = !state.messagesLoading) {
                        Icon(Icons.Default.Refresh, "Aktualisieren")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.messagesLoading,
            onRefresh = vm::refreshMessages,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!state.messagesEnabled) {
                    item {
                        Banner(
                            "Noch kein E-Mail-Postfach eingerichtet. Unter Einstellungen → Käufernachrichten " +
                                "dein Postfach eintragen, an das Amazon die Käufernachrichten schickt.",
                            isError = false,
                        )
                    }
                }
                state.messagesError?.let { item { Banner(it, isError = true) } }
                if (state.messagesEnabled && state.messages.isEmpty() && !state.messagesLoading && state.messagesError == null) {
                    item { Text("Keine Käufernachrichten gefunden.", Modifier.padding(24.dp)) }
                }
                items(state.messages, key = { it.messageId }) { m ->
                    MessageCard(m, answered = state.isAnswered(m)) { vm.openMessage(m.messageId, Screen.Messages) }
                }
            }
        }
    }
}

@Composable
fun MessageCard(m: BuyerMessage, answered: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = if (!answered) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(m.buyerName ?: "Käufer", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(formatEpoch(m.receivedEpochMs), style = MaterialTheme.typography.labelMedium)
            }
            Text(m.subject, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                m.orderId?.let { StatusChip(it, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary) }
                if (answered) StatusChip("Beantwortet", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary)
                else StatusChip("Offen", OverdueOrange)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(state: UiState, messageId: String, vm: OrdersViewModel) {
    val m = state.messages.firstOrNull { it.messageId == messageId }
    var reply by remember(messageId) { mutableStateOf("") }
    var showFull by remember(messageId) { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(state.sentCounter) { if (state.sentCounter > 0) reply = "" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(m?.buyerName ?: "Nachricht") },
                navigationIcon = {
                    IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        if (m == null) {
            Text("Nachricht nicht gefunden.", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(m.subject, fontWeight = FontWeight.Bold)
            Text("Eingegangen: ${formatEpoch(m.receivedEpochMs)}", style = MaterialTheme.typography.bodySmall)
            m.orderId?.let { id ->
                val known = state.orders.any { it.orderId == id }
                if (known) {
                    OutlinedButton(onClick = { vm.openOrder(id) }) { Text("Bestellung $id anzeigen") }
                } else {
                    Text("Bestellung: $id", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                SelectionContainer {
                    Text(if (showFull) m.fullText else m.text, Modifier.padding(12.dp))
                }
            }
            if (m.fullText != m.text) {
                TextButton(onClick = { showFull = !showFull }) {
                    Text(if (showFull) "Nur Käufertext anzeigen" else "Ganze E-Mail anzeigen")
                }
            }

            val replies = state.repliesFor(m.messageId)
            if (replies.isNotEmpty()) {
                Text("Deine Antworten", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                replies.forEach { r ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(formatEpoch(r.sentEpochMs), style = MaterialTheme.typography.labelSmall)
                            Text(r.text)
                        }
                    }
                }
            }

            Text("Antworten", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = reply,
                onValueChange = { reply = it },
                placeholder = { Text("Deine Antwort an den Käufer …") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            state.sendError?.let { Banner(it, isError = true) }
            Button(
                onClick = { confirm = true },
                enabled = reply.isNotBlank() && !state.sending,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (state.sending) "Wird gesendet …" else "Antwort senden") }
            Text(
                "Die Antwort geht über Amazon an den Käufer. Sie wird nur zugestellt, wenn deine Absenderadresse " +
                    "im Seller Central als genehmigter Absender eingetragen ist. Keine Links, Werbung oder " +
                    "Kontaktdaten senden (Amazon-Richtlinien).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Antwort senden?") },
                text = { Text("An ${m.buyerName ?: "den Käufer"} über Amazon senden.") },
                confirmButton = {
                    TextButton(onClick = { confirm = false; vm.sendReply(m, reply) }) { Text("Senden") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
            )
        }
    }
}
