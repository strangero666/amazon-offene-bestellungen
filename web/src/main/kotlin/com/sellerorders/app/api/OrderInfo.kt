package com.sellerorders.app.api

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

/** Hilfsfunktionen zur Anzeige einer Bestellung. */

private val german = Locale.GERMANY
private val dateTimeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", german)
private val dateFormat = DateTimeFormatter.ofPattern("EE, dd.MM.yyyy", german)

fun parseInstant(value: String?): Instant? = value?.let { runCatching { Instant.parse(it) }.getOrNull() }

fun formatDateTime(value: String?, zone: ZoneId = ZoneId.systemDefault()): String =
    parseInstant(value)?.atZone(zone)?.format(dateTimeFormat) ?: "–"

fun formatDate(value: String?, zone: ZoneId = ZoneId.systemDefault()): String =
    parseInstant(value)?.atZone(zone)?.format(dateFormat) ?: "–"

fun formatMoney(money: Money?): String {
    val amount = money?.amount?.toBigDecimalOrNull() ?: return "–"
    val format = NumberFormat.getCurrencyInstance(german)
    money.currencyCode?.let { code -> runCatching { format.currency = Currency.getInstance(code) } }
    return format.format(amount)
}

fun statusLabel(status: String?): String = when (status) {
    "UNSHIPPED" -> "Nicht versandt"
    "PARTIALLY_SHIPPED" -> "Teilweise versandt"
    "PENDING" -> "Ausstehend (noch nicht bezahlt)"
    "PENDING_AVAILABILITY" -> "Vorbestellung"
    "SHIPPED" -> "Versandt"
    "CANCELLED" -> "Storniert"
    "UNFULFILLABLE" -> "Nicht erfüllbar"
    null -> "Unbekannt"
    else -> status
}

fun serviceLevelLabel(level: String?): String = when (level) {
    "STANDARD" -> "Standard"
    "EXPEDITED" -> "Express"
    "PRIORITY" -> "Priorität"
    "SCHEDULED" -> "Termin"
    "SAME_DAY" -> "Selber Tag"
    "SECOND_DAY" -> "Zweiter Tag"
    "NEXT_DAY" -> "Nächster Tag"
    null -> "–"
    else -> level
}

val Order.status: String? get() = fulfillment?.fulfillmentStatus
val Order.shipBy: Instant? get() = parseInstant(fulfillment?.shipByWindow?.latestDateTime)
val Order.totalQuantity: Int get() = orderItems.sumOf { it.quantityOrdered }
val Order.address: Address? get() = recipient?.deliveryAddress

fun Order.isOverdue(now: Instant = Instant.now()): Boolean = shipBy?.isBefore(now) == true

fun Order.isDueToday(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
    val due = shipBy ?: return false
    return !due.isBefore(now) && due.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
}

/**
 * Sortiert: Stornierungsanfragen zuerst, dann nach spätestem Versanddatum (dringendste zuerst),
 * danach nach Bestelldatum.
 */
fun List<Order>.sortedByUrgency(): List<Order> = sortedWith(
    compareByDescending<Order> { it.hasCancellationRequest }
        .thenBy(nullsLast()) { it.shipBy }
        .thenBy(nullsLast()) { parseInstant(it.createdTime) },
)

fun OrderItem.lineTotal(): Money? {
    proceeds?.proceedsTotal?.let { if (it.amount != null) return it }
    val unit = product?.price?.unitPrice ?: return null
    val amount = unit.amount?.toBigDecimalOrNull() ?: return null
    return Money((amount * BigDecimal(quantityOrdered)).toPlainString(), unit.currencyCode)
}

fun Address.formatted(): String = listOfNotNull(
    name, companyName, addressLine1, addressLine2, addressLine3,
    listOfNotNull(postalCode, city).joinToString(" ").ifBlank { null },
    listOfNotNull(districtOrCounty, stateOrRegion).joinToString(", ").ifBlank { null },
    countryCode,
).filter { it.isNotBlank() }.joinToString("\n")

fun sellerCentralOrderUrl(order: Order): String =
    "https://${Marketplace.sellerCentralFor(order.salesChannel?.marketplaceId)}/orders-v3/order/${order.orderId}"

/** Stornierungsanfrage (vom Käufer oder anderen) zu dieser Position, falls vorhanden. */
val OrderItem.cancellationRequest: CancellationRequest? get() = cancellation?.cancellationRequest

/** true, wenn für mindestens eine Position eine Stornierung angefragt wurde. */
val Order.hasCancellationRequest: Boolean get() = orderItems.any { it.cancellationRequest != null }

/** Gründe der Stornierungsanfragen, für die Anzeige. */
fun Order.cancellationReasons(): List<String> = orderItems.mapNotNull { item ->
    item.cancellationRequest?.let { req ->
        listOfNotNull(requesterLabel(req.requester), req.cancelReason?.let { cancelReasonLabel(it) })
            .joinToString(": ").ifBlank { "Stornierung angefragt" }
    }
}.distinct()

fun requesterLabel(requester: String?): String? = when (requester) {
    "BUYER" -> "Käufer"
    "SELLER" -> "Verkäufer"
    "SYSTEM", "AMAZON" -> "Amazon"
    null -> null
    else -> requester
}

fun cancelReasonLabel(reason: String): String = when (reason.uppercase()) {
    "NO_LONGER_NEEDED", "NOLONGERNEEDED" -> "Wird nicht mehr benötigt"
    "FOUND_CHEAPER_PRICE", "FOUNDCHEAPERPRICE" -> "Günstiger gefunden"
    "SHIPPING_ADDRESS_UPDATE", "ADDRESSUPDATE" -> "Lieferadresse ändern"
    "PAYMENT_METHOD_UPDATE" -> "Zahlungsart ändern"
    "DELIVERY_TOO_LONG", "DELIVERYTOOLONG" -> "Lieferzeit zu lang"
    "ORDERED_BY_MISTAKE", "ORDEREDBYMISTAKE", "BUYER_CANCELED_ORDERED_BY_MISTAKE" -> "Versehentlich bestellt"
    else -> reason.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}
