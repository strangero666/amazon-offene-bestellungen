package com.sellerorders.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sellerorders.app.api.*
import com.sellerorders.app.plenty.formatStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderDetailScreen(state: UiState, orderId: String, vm: OrdersViewModel, onBack: () -> Unit, onOpenMessage: (String) -> Unit = {}) {
    val order = state.details[orderId] ?: state.orders.firstOrNull { it.orderId == orderId }
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bestellung") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
            )
        },
    ) { padding ->
        if (order == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Bestellung nicht gefunden.")
            }
            return@Scaffold
        }
        SelectionContainer {
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (order.hasCancellationRequest) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = CancelRed)
                            Column {
                                Text("Stornierung angefragt", fontWeight = FontWeight.Bold, color = CancelRed)
                                order.cancellationReasons().forEach { Text(it) }
                                Text(
                                    "Bitte nicht versenden, sondern die Anfrage im Seller Central bearbeiten.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                PlentySection(state, order, vm)

                val messages = state.messagesFor(order.orderId)
                if (messages.isNotEmpty()) {
                    Section("Käufernachrichten (${messages.size})") {
                        messages.forEach { m ->
                            MessageCard(m, answered = state.isAnswered(m)) { onOpenMessage(m.messageId) }
                        }
                    }
                }

                if (state.hasGiftCard(order.orderId)) {
                    Banner("🎁 Mit Geschenkkarte (Plenty-Status ${formatStatus(state.plentyFor(order.orderId)?.statusId)})", isError = false)
                }
                if (state.goodsIssueBooked(order.orderId)) {
                    Banner("Warenausgang in Plentymarkets gebucht – bei Amazon noch nicht als versandt bestätigt.", isError = false)
                }

                Section("Übersicht") {
                    Field("Bestellnummer", order.orderId)
                    Field("Status", statusLabel(order.status))
                    Field("Bestellt am", formatDateTime(order.createdTime))
                    Field("Versand spätestens", formatDateTime(order.fulfillment?.shipByWindow?.latestDateTime))
                    Field("Versand frühestens", formatDateTime(order.fulfillment?.shipByWindow?.earliestDateTime))
                    Field(
                        "Zustellung bis",
                        order.fulfillment?.deliverByWindow?.let {
                            "${formatDate(it.earliestDateTime)} – ${formatDate(it.latestDateTime)}"
                        } ?: "–",
                    )
                    Field("Versandart", serviceLevelLabel(order.fulfillment?.fulfillmentServiceLevel))
                    Field("Versand durch", when (order.fulfillment?.fulfilledBy) {
                        "MERCHANT" -> "Selbst (FBM)"; "AMAZON" -> "Amazon (FBA)"; else -> "–"
                    })
                    Field("Marktplatz", order.salesChannel?.marketplaceName ?: order.salesChannel?.marketplaceId ?: "–")
                    Field("Gesamtbetrag", formatMoney(order.proceeds?.grandTotal))
                }

                Section("Artikel (${order.totalQuantity} Stück)") {
                    if (state.detailLoading && order.orderItems.isEmpty()) {
                        CircularProgressIndicator()
                    }
                    state.detailError?.let { Banner(it, isError = true) }
                    order.orderItems.forEach { item -> ItemRow(item) }
                }

                Section("Käufer & Lieferadresse") {
                    val address = order.address
                    if (address == null && order.buyer == null) {
                        Text(
                            if (state.piiIncluded) "Keine Adressdaten von Amazon erhalten."
                            else "Adressdaten nicht freigegeben (Rolle „Direct-to-Consumer Shipping“ fehlt).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    order.buyer?.buyerName?.let { Field("Käufer", it) }
                    order.buyer?.buyerCompanyName?.let { Field("Firma", it) }
                    order.buyer?.buyerEmail?.let { Field("E-Mail", it) }
                    order.buyer?.buyerPurchaseOrderNumber?.let { Field("Bestellnr. Käufer", it) }
                    if (address != null) {
                        Text("Lieferadresse", style = MaterialTheme.typography.labelMedium)
                        Text(address.formatted())
                        address.phone?.let { Field("Telefon", it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { copy(context, "Adresse", address.formatted()) }) {
                                Text("Adresse kopieren")
                            }
                        }
                    }
                }

                if (order.packages.isNotEmpty()) {
                    Section("Pakete") {
                        order.packages.forEach {
                            Text(listOfNotNull(it.carrier, it.trackingNumber, formatDateTime(it.shipTime)).joinToString(" · "))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copy(context, "Bestellnummer", order.orderId) }) {
                        Text("Nr. kopieren")
                    }
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sellerCentralOrderUrl(order))))
                    }) {
                        Text("Im Seller Central öffnen")
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: OrderItem) {
    val product = item.product
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(product?.title ?: "Artikel", fontWeight = FontWeight.SemiBold)
            Text("Menge: ${item.quantityOrdered}" + (item.fulfillment?.quantityUnfulfilled?.let { "  (offen: $it)" } ?: ""))
            Text("Einzelpreis: ${formatMoney(product?.price?.unitPrice)}   Summe: ${formatMoney(item.lineTotal())}")
            product?.sellerSku?.let { Text("SKU: $it", style = MaterialTheme.typography.bodySmall) }
            product?.asin?.let { Text("ASIN: $it", style = MaterialTheme.typography.bodySmall) }
            product?.condition?.conditionType?.let {
                Text("Zustand: ${if (it == "NEW") "Neu" else it.lowercase()}", style = MaterialTheme.typography.bodySmall)
            }
            item.fulfillment?.packing?.giftOption?.giftMessage?.let {
                Text("🎁 Geschenknachricht: $it", style = MaterialTheme.typography.bodySmall)
            }
            item.cancellationRequest?.let { req ->
                Text(
                    "Stornierung angefragt" +
                        listOfNotNull(requesterLabel(req.requester), req.cancelReason?.let { cancelReasonLabel(it) })
                            .joinToString(", ").let { if (it.isBlank()) "" else " ($it)" },
                    color = CancelRed,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun Field(label: String, value: String) {
    Row {
        Text(label, modifier = Modifier.width(150.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun copy(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label kopiert", Toast.LENGTH_SHORT).show()
}
