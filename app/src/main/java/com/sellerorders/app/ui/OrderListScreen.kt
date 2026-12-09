package com.sellerorders.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sellerorders.app.api.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Filter(val label: String) { ALL("Alle"), CANCEL("Stornoanfragen"), MESSAGES("Mit Nachricht"), ADDRESS("Adresse prüfen"), OVERDUE("Überfällig"), TODAY("Heute fällig") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderListScreen(state: UiState, vm: OrdersViewModel) {
    var filter by remember { mutableStateOf(Filter.ALL) }
    // „AMZ nicht bestätigt“: blendet Aufträge mit gebuchtem Warenausgang (Plenty-Status 7) aus. Standardmäßig an.
    var onlyNotConfirmed by rememberSaveable { mutableStateOf(true) }
    val bookedCount = state.orders.count { state.goodsIssueBooked(it.orderId) }
    val base = if (onlyNotConfirmed) state.orders.filterNot { state.goodsIssueBooked(it.orderId) } else state.orders
    val query = state.search.trim().lowercase()
    val visible = base.filter { o ->
        when (filter) {
            Filter.ALL -> true
            Filter.CANCEL -> o.hasCancellationRequest
            Filter.MESSAGES -> state.messagesFor(o.orderId).isNotEmpty()
            Filter.ADDRESS -> state.needsAddressCheck(o.orderId)
            Filter.OVERDUE -> o.isOverdue()
            Filter.TODAY -> o.isDueToday()
        }
    }.filter { o ->
        query.isEmpty() || listOfNotNull(
            o.orderId, o.buyer?.buyerName, o.address?.name, o.address?.city,
            *o.orderItems.flatMap { listOfNotNull(it.product?.title, it.product?.sellerSku, it.product?.asin) }.toTypedArray(),
        ).any { it.lowercase().contains(query) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offene Bestellungen (${base.size})") },
                actions = {
                    IconButton(onClick = vm::openMessages) {
                        BadgedBox(badge = {
                            if (state.unansweredCount > 0) Badge { Text("${state.unansweredCount}") }
                        }) {
                            Icon(Icons.Default.Email, contentDescription = "Käufernachrichten")
                        }
                    }
                    if (state.plentyEnabled) {
                        IconButton(onClick = vm::openArticles) {
                            Icon(Icons.Default.List, contentDescription = "Artikel & Paketgrößen")
                        }
                    }
                    IconButton(onClick = vm::refresh, enabled = !state.loading) {
                        Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
                    }
                    IconButton(onClick = vm::openSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Einstellungen")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = vm::refresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    OutlinedTextField(
                        value = state.search,
                        onValueChange = vm::setSearch,
                        placeholder = { Text("Suche: Bestellnr., Name, Artikel, SKU") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        FilterChip(
                            selected = onlyNotConfirmed,
                            onClick = { onlyNotConfirmed = !onlyNotConfirmed },
                            label = {
                                Text("AMZ nicht bestätigt" + if (onlyNotConfirmed && bookedCount > 0) " (+$bookedCount ausgeblendet)" else "")
                            },
                            leadingIcon = if (onlyNotConfirmed) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            } else null,
                        )
                        Filter.entries.forEach { f ->
                            val count = when (f) {
                                Filter.ALL -> base.size
                                Filter.CANCEL -> base.count { it.hasCancellationRequest }
                                Filter.MESSAGES -> base.count { state.messagesFor(it.orderId).isNotEmpty() }
                                Filter.ADDRESS -> base.count { state.needsAddressCheck(it.orderId) }
                                Filter.OVERDUE -> base.count { it.isOverdue() }
                                Filter.TODAY -> base.count { it.isDueToday() }
                            }
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = { Text("${f.label} $count") },
                            )
                        }
                    }
                }
                state.fetchedAtEpochMs?.let { ts ->
                    item {
                        Text(
                            "Stand: " + SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(ts)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.error?.let { item { Banner(it, isError = true) } }
                state.plentyError?.let { item { Banner("Plentymarkets: $it", isError = true) } }
                items(state.warnings) { Banner(it, isError = false) }
                if (visible.isEmpty() && !state.loading) {
                    item {
                        Text(
                            if (state.orders.isEmpty() && state.fetchedAtEpochMs != null) "Keine offenen Bestellungen. 🎉"
                            else if (state.orders.isEmpty()) "Zum Laden nach unten ziehen."
                            else "Keine Bestellungen für diesen Filter.",
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(visible, key = { it.orderId }) { order ->
                    val msgs = state.messagesFor(order.orderId)
                    OrderCard(
                        order,
                        messageCount = msgs.size,
                        unanswered = msgs.count { !state.isAnswered(it) },
                        giftCard = state.hasGiftCard(order.orderId),
                        goodsIssueBooked = state.goodsIssueBooked(order.orderId),
                        plentyHint = when {
                            state.addressFixFailed(order.orderId) -> "Adresskorrektur fehlgeschlagen"
                            state.needsAddressCheck(order.orderId) -> "Plenty: Adresse prüfen"
                            state.plenty.cancellations.containsKey(order.orderId) -> "Storno ausgeführt"
                            else -> null
                        },
                        onClick = { vm.openOrder(order.orderId) },
                    )
                }
            }
        }
    }
}

@Composable
fun Banner(text: String, isError: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun StatusChip(text: String, color: Color, textColor: Color = Color.White) {
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Text(
            text,
            color = textColor,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

val CancelRed = Color(0xFFC62828)
val OverdueOrange = Color(0xFFEF6C00)
val TodayAmber = Color(0xFFF9A825)
val GiftPurple = Color(0xFF7B1FA2)

@Composable
fun OrderCard(
    order: Order,
    messageCount: Int = 0,
    unanswered: Int = 0,
    plentyHint: String? = null,
    giftCard: Boolean = false,
    goodsIssueBooked: Boolean = false,
    onClick: () -> Unit,
) {
    val cancel = order.hasCancellationRequest
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = if (cancel) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (cancel) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = CancelRed)
                    Text(
                        "STORNIERUNG ANGEFRAGT" + (order.cancellationReasons().firstOrNull()?.let { " – $it" } ?: ""),
                        color = CancelRed,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(order.orderId, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(formatMoney(order.proceeds?.grandTotal), fontWeight = FontWeight.Bold)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                StatusChip(statusLabel(order.status), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                when {
                    order.isOverdue() -> StatusChip("Versand überfällig", OverdueOrange)
                    order.isDueToday() -> StatusChip("Heute versenden", TodayAmber, Color.Black)
                }
                if (giftCard) StatusChip("🎁 Mit Geschenkkarte", GiftPurple)
                if (goodsIssueBooked) StatusChip("Warenausgang gebucht", SuccessGreen)
                if (messageCount > 0) {
                    StatusChip(
                        "✉ $messageCount" + if (unanswered > 0) " offen" else "",
                        if (unanswered > 0) OverdueOrange else MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (order.fulfillment?.fulfillmentServiceLevel != null && order.fulfillment.fulfillmentServiceLevel != "STANDARD") {
                    StatusChip(serviceLevelLabel(order.fulfillment.fulfillmentServiceLevel), MaterialTheme.colorScheme.tertiary)
                }
            }
            plentyHint?.let {
                StatusChip(it, if (it.contains("fehlgeschlagen")) CancelRed else MaterialTheme.colorScheme.tertiary,
                    if (it.contains("fehlgeschlagen")) Color.White else MaterialTheme.colorScheme.onTertiary)
            }
            Text("Bestellt: ${formatDateTime(order.createdTime)}", style = MaterialTheme.typography.bodySmall)
            Text(
                "Versand bis: ${formatDateTime(order.fulfillment?.shipByWindow?.latestDateTime)}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (order.isOverdue() || order.isDueToday()) FontWeight.Bold else FontWeight.Normal,
            )
            val who = listOfNotNull(
                order.address?.name ?: order.buyer?.buyerName,
                listOfNotNull(order.address?.postalCode, order.address?.city).joinToString(" ").ifBlank { null },
            ).joinToString(", ")
            if (who.isNotBlank()) Text(who, style = MaterialTheme.typography.bodyMedium)
            order.orderItems.take(3).forEach { item ->
                Text(
                    "${item.quantityOrdered} × ${item.product?.title ?: item.product?.sellerSku ?: "Artikel"}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (order.orderItems.size > 3) {
                Text("+ ${order.orderItems.size - 3} weitere Positionen", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
