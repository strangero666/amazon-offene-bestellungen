package com.sellerorders.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.feedStatusLabel
import com.sellerorders.app.api.hasCancellationRequest
import com.sellerorders.app.plenty.DhlAddressFixer
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyAddressOption
import com.sellerorders.app.plenty.PlentyOrder
import com.sellerorders.app.plenty.formatStatus

val SuccessGreen = Color(0xFF2E7D32)

/** Plentymarkets-Bereich in der Bestelldetailansicht. */
@Composable
fun PlentySection(state: UiState, order: Order, vm: OrdersViewModel) {
    val plentyOrder = state.plentyFor(order.orderId)
    val settings = state.settings
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Plentymarkets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (!state.plentyEnabled) {
            Text("Nicht eingerichtet (Einstellungen → Plentymarkets).", style = MaterialTheme.typography.bodySmall)
        } else {
            when {
                state.plentyLoading && plentyOrder == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                plentyOrder == null -> Text("Noch kein Auftrag in Plentymarkets gefunden (Import kann etwas dauern).")
                else -> Text(
                    "Auftrag ${plentyOrder.id} · Status ${formatStatus(plentyOrder.statusId)}" +
                        (plentyOrder.statusName?.let { " ($it)" } ?: ""),
                )
            }
            state.plentyError?.let { Banner(it, isError = true) }
            OutlinedButton(onClick = { vm.lookupPlenty(order.orderId) }, enabled = !state.plentyLoading) {
                Text("Status in Plentymarkets abfragen")
            }
        }

        state.actionError?.let { Banner(it, isError = true) }
        state.actionDone?.let { Text(it, color = SuccessGreen, fontWeight = FontWeight.Bold) }

        if (order.hasCancellationRequest) CancellationCard(state, order, vm)

        if (plentyOrder != null && !order.hasCancellationRequest) SplitCard(state, order.orderId, plentyOrder, vm)

        if (plentyOrder != null && state.needsAddressCheck(order.orderId)) {
            AddressFixCard(state, order.orderId, plentyOrder, vm)
        } else if (plentyOrder != null && state.plenty.addressFixes.containsKey(order.orderId)) {
            val fix = state.plenty.addressFixes.getValue(order.orderId)
            Text(
                "✓ Adresse korrigiert am ${formatEpoch(fix.acceptedAtEpochMs)} (Versuch ${fix.attempt}), " +
                    "Status auf ${formatStatus(settings?.plenty?.releaseStatus)} gesetzt.",
                color = SuccessGreen,
            )
        }
    }
}

@Composable
private fun CancellationCard(state: UiState, order: Order, vm: OrdersViewModel) {
    val record = state.plenty.cancellations[order.orderId]
    var confirm by remember { mutableStateOf(false) }
    val cancelStatus = formatStatus(state.settings?.plenty?.cancelStatus ?: 8.0)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Stornierungsanfrage bearbeiten", fontWeight = FontWeight.Bold)
            if (record == null) {
                Text(
                    "Setzt den Auftrag in Plentymarkets auf Status $cancelStatus und bestätigt die Stornierung bei " +
                        "Amazon (Grund „Käufer hat storniert“, zählt nicht gegen deine Stornoquote).",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { confirm = true }, enabled = !state.actionRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = CancelRed)) {
                    Text(if (state.actionRunning) "Wird ausgeführt …" else "Stornierung annehmen")
                }
            } else {
                Text("Ausgeführt am ${formatEpoch(record.submittedAtEpochMs)}", style = MaterialTheme.typography.bodySmall)
                Text(
                    if (record.plentyStatusSet) "✓ Plentymarkets: Auftrag ${record.plentyOrderId} auf Status $cancelStatus gesetzt"
                    else "✗ Plentymarkets: ${record.plentyError ?: "nicht ausgeführt"}",
                    color = if (record.plentyStatusSet) SuccessGreen else CancelRed,
                )
                Text(
                    if (record.amazonFeedId != null) {
                        "Amazon: ${feedStatusLabel(record.amazonFeedStatus)}" +
                            (record.amazonError?.let { " – $it" } ?: "")
                    } else "✗ Amazon: ${record.amazonError ?: "nicht ausgeführt"}",
                    color = when {
                        record.amazonError != null -> CancelRed
                        record.amazonFeedStatus == "DONE" -> SuccessGreen
                        else -> Color.Unspecified
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (record.amazonFeedId != null) {
                        OutlinedButton(onClick = { vm.refreshCancelFeed(order.orderId) }, enabled = !state.actionRunning) {
                            Text("Stand bei Amazon prüfen")
                        }
                    }
                    if (!record.plentyStatusSet || record.amazonFeedId == null) {
                        OutlinedButton(onClick = { confirm = true }, enabled = !state.actionRunning) { Text("Erneut versuchen") }
                    }
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Stornierung annehmen?") },
            text = {
                Text(
                    "Bestellung ${order.orderId}:\n\n" +
                        "1. Plentymarkets: Auftrag auf Status $cancelStatus setzen\n" +
                        "2. Amazon: Stornierung bestätigen (Grund „Käufer hat storniert“)\n\n" +
                        "Das kann nicht rückgängig gemacht werden.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.acceptCancellation(order) }) { Text("Stornieren", color = CancelRed) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun AddressFixCard(state: UiState, amazonOrderId: String, plentyOrder: PlentyOrder, vm: OrdersViewModel) {
    val original = plentyOrder.deliveryAddress
    val failed = state.addressFixFailed(amazonOrderId)
    val releaseStatus = formatStatus(state.settings?.plenty?.releaseStatus ?: 5.0)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (failed) "Adresskorrektur war nicht erfolgreich – Auftrag ist wieder im Status ${formatStatus(plentyOrder.statusId)}"
                else "Lieferadresse für DHL prüfen (Status ${formatStatus(plentyOrder.statusId)})",
                fontWeight = FontWeight.Bold,
                color = if (failed) CancelRed else Color.Unspecified,
            )
            if (original == null) {
                Text("Keine Lieferadresse im Plenty-Auftrag gefunden.")
                return@Column
            }
            val suggestion = remember(original) { DhlAddressFixer.suggest(original) }
            var edited by remember(original) { mutableStateOf(suggestion.address) }
            var confirm by remember { mutableStateOf(false) }

            Text("Bisher:", style = MaterialTheme.typography.labelMedium)
            Text(formatPlentyAddress(original), style = MaterialTheme.typography.bodySmall)
            if (suggestion.changes.isNotEmpty()) {
                Text("Vorschlag:", style = MaterialTheme.typography.labelMedium)
                suggestion.changes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            } else {
                Text("Kein automatischer Fehler gefunden – bitte Felder prüfen und ggf. anpassen.",
                    style = MaterialTheme.typography.bodySmall)
            }
            suggestion.warnings.forEach { Text("⚠ $it", color = OverdueOrange, style = MaterialTheme.typography.bodySmall) }

            AddressEditor(edited) { edited = it }

            Button(onClick = { confirm = true }, enabled = !state.actionRunning, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.actionRunning) "Wird übernommen …" else "Korrektur übernehmen (Status → $releaseStatus)")
            }
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Adresse übernehmen?") },
                    text = {
                        Text("Neue Lieferadresse in Plentymarkets (Auftrag ${plentyOrder.id}):\n\n" +
                            formatPlentyAddress(edited) + "\n\nDanach wird der Status auf $releaseStatus gesetzt.")
                    },
                    confirmButton = {
                        TextButton(onClick = { confirm = false; vm.acceptAddressFix(amazonOrderId, plentyOrder, edited) }) {
                            Text("Übernehmen")
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
                )
            }
        }
    }
}

@Composable
private fun AddressEditor(address: PlentyAddress, onChange: (PlentyAddress) -> Unit) {
    @Composable
    fun field(label: String, value: String?, modifier: Modifier = Modifier.fillMaxWidth(), set: (String) -> PlentyAddress) {
        OutlinedTextField(value = value.orEmpty(), onValueChange = { onChange(set(it)) }, label = { Text(label) },
            singleLine = true, modifier = modifier)
    }
    field("Firma", address.name1) { address.copy(name1 = it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        field("Vorname", address.name2, Modifier.weight(1f)) { address.copy(name2 = it) }
        field("Nachname", address.name3, Modifier.weight(1f)) { address.copy(name3 = it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        field("Straße / PACKSTATION", address.address1, Modifier.weight(2f)) { address.copy(address1 = it) }
        field("Nr.", address.address2, Modifier.weight(1f)) { address.copy(address2 = it) }
    }
    field("Adresszusatz", address.address3) { address.copy(address3 = it) }
    if (address.address1.equals("PACKSTATION", true) || address.address1.equals("POSTFILIALE", true)) {
        field("Postnummer", address.postNumber) { v ->
            val others = address.options.filter { it.typeId != PlentyAddress.OPTION_POST_NUMBER }
            val id = address.options.firstOrNull { it.typeId == PlentyAddress.OPTION_POST_NUMBER }?.id
            address.copy(options = others + PlentyAddressOption(id, PlentyAddress.OPTION_POST_NUMBER, v.filter(Char::isDigit)))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        field("PLZ", address.postalCode, Modifier.weight(1f)) { address.copy(postalCode = it) }
        field("Ort", address.town, Modifier.weight(2f)) { address.copy(town = it) }
    }
}

fun formatPlentyAddress(a: PlentyAddress): String = listOfNotNull(
    a.name1, listOfNotNull(a.name2, a.name3).filter { it.isNotBlank() }.joinToString(" "), a.name4,
    listOfNotNull(a.address1, a.address2).filter { it.isNotBlank() }.joinToString(" "),
    a.address3, a.postNumber?.let { "Postnummer $it" },
    listOfNotNull(a.postalCode, a.town).filter { it.isNotBlank() }.joinToString(" "),
).filter { it.isNotBlank() }.joinToString("\n")

@Composable
private fun SplitCard(state: UiState, amazonOrderId: String, plentyOrder: PlentyOrder, vm: OrdersViewModel) {
    val record = state.plenty.splits[amazonOrderId]
    if (record != null) {
        Text(
            if (record.error == null) "✓ In ${record.deliveryOrderIds.size} Lieferaufträge aufgeteilt" +
                record.deliveryOrderIds.filterNotNull().takeIf { it.isNotEmpty() }?.joinToString(", ", " (", ")").orEmpty()
            else "✗ Aufteilung unvollständig (${record.deliveryOrderIds.size} von ${record.plannedPackages} angelegt): ${record.error}",
            color = if (record.error == null) SuccessGreen else CancelRed,
        )
        return
    }
    if (plentyOrder.hasDeliveryOrders == true) {
        Text("Für diesen Auftrag gibt es in Plentymarkets bereits Lieferaufträge.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val articles = plentyOrder.orderItems.filter { it.isArticle }
    if (articles.isEmpty()) return
    val limits = state.articles.maxPerPackage
    val missing = articles.filter { limits[it.itemVariationId] == null }
    val plan = remember(plentyOrder, limits) { vm.planPackages(plentyOrder) }
    var confirm by remember { mutableStateOf(false) }

    if (!plan.needsSplit) {
        if (missing.isNotEmpty()) {
            Text(
                "Paketaufteilung: Für ${missing.size} Artikel ist keine Paketgröße hinterlegt (Artikelliste ☰).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Passt nicht in ein Paket: Aufteilung in ${plan.packageCount} Lieferaufträge", fontWeight = FontWeight.Bold)
            plan.packages.forEachIndexed { i, pkg ->
                Text("Paket ${i + 1}: " + pkg.joinToString(", ") { "${it.quantity} × ${it.line.name}" },
                    style = MaterialTheme.typography.bodySmall)
            }
            if (missing.isNotEmpty()) {
                Text("⚠ Ohne Paketgröße (kommt komplett in Paket 1): " + missing.joinToString { it.orderItemName ?: "Artikel" },
                    color = OverdueOrange, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { confirm = true }, enabled = !state.actionRunning, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.actionRunning) "Wird aufgeteilt …" else "Aufteilung bestätigen")
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("In ${plan.packageCount} Lieferaufträge aufteilen?") },
            text = {
                Text("Plentymarkets-Auftrag ${plentyOrder.id} wird in ${plan.packageCount} Lieferaufträge aufgeteilt " +
                    "(ein Lieferauftrag je Paket). Versandkosten kommen in den ersten Lieferauftrag.")
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.splitIntoDeliveryOrders(amazonOrderId, plentyOrder) }) { Text("Aufteilen") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
        )
    }
}
