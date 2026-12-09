package com.sellerorders.web

import com.sellerorders.app.api.*
import com.sellerorders.app.data.OrdersRepository
import com.sellerorders.app.plenty.DhlAddressFixer
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyOrder
import com.sellerorders.app.plenty.formatStatus
import kotlinx.html.*

private enum class Filter(val key: String, val label: String) {
    ALL("alle", "Alle"), CANCEL("storno", "Stornoanfragen"), MESSAGES("nachricht", "Mit Nachricht"),
    ADDRESS("adresse", "Adresse prüfen"), OVERDUE("ueberfaellig", "Überfällig"), TODAY("heute", "Heute fällig"),
}

private fun View.matches(o: Order, f: Filter) = when (f) {
    Filter.ALL -> true
    Filter.CANCEL -> o.hasCancellationRequest
    Filter.MESSAGES -> messagesFor(o.orderId).isNotEmpty()
    Filter.ADDRESS -> needsAddressCheck(o.orderId)
    Filter.OVERDUE -> o.isOverdue()
    Filter.TODAY -> o.isDueToday()
}

fun HTML.ordersPage(ctx: Ctx, v: View, filterKey: String?, query: String, showAll: Boolean) =
    page(ctx, "Bestellungen", "orders", v) {
        val filter = Filter.entries.firstOrNull { it.key == filterKey } ?: Filter.ALL
        // „AMZ nicht bestätigt“: blendet Aufträge mit gebuchtem Warenausgang (Plenty-Status 7) aus. Standardmäßig an.
        val bookedCount = v.orders.count { v.goodsIssueBooked(it.orderId) }
        val base = if (showAll) v.orders else v.orders.filterNot { v.goodsIssueBooked(it.orderId) }
        val q = query.trim().lowercase()
        val visible = base.filter { v.matches(it, filter) }.filter { o ->
            q.isEmpty() || (listOfNotNull(o.orderId, o.buyer?.buyerName, o.address?.name, o.address?.city) +
                o.orderItems.flatMap { listOfNotNull(it.product?.title, it.product?.sellerSku, it.product?.asin) })
                .any { it.lowercase().contains(q) }
        }
        fun link(f: Filter = filter, all: Boolean = showAll) = buildString {
            append("/?f=").append(f.key)
            if (all) append("&alle=1")
            if (query.isNotBlank()) append("&q=").append(enc(query))
        }

        div("toolbar") {
            h1 { +"Offene Bestellungen (${base.size})" }
            postForm(ctx, "/aktualisieren", classes = "inline") {
                button(classes = "primary") {
                    if (v.refreshing) disabled = true
                    +(if (v.refreshing) "Wird aktualisiert … (${v.refreshStep ?: ""})" else "Aktualisieren")
                }
            }
        }
        form(action = "/", method = FormMethod.get, classes = "search") {
            hiddenInput(name = "f") { value = filter.key }
            if (showAll) hiddenInput(name = "alle") { value = "1" }
            searchInput(name = "q") { value = query; placeholder = "Suche: Bestellnr., Name, Artikel, SKU" }
            button { +"Suchen" }
        }
        div("chips") {
            a(href = link(all = !showAll), classes = "chip" + if (!showAll) " on" else "") {
                +("AMZ nicht bestätigt" + if (!showAll && bookedCount > 0) " (+$bookedCount ausgeblendet)" else "")
            }
            Filter.entries.forEach { f ->
                a(href = link(f), classes = "chip" + if (f == filter) " on" else "") { +"${f.label} ${base.count { v.matches(it, f) }}" }
            }
        }
        p("muted") {
            +("Stand: " + formatTime(v.fetchedAtEpochMs))
            if (v.refreshing) +" · Aktualisierung läuft, die Seite lädt danach automatisch neu."
        }
        v.ordersError?.let { banner(it, "error") }
        v.plentyError?.let { banner("Plentymarkets: $it", "error") }
        v.warnings.forEach { banner(it, "info") }
        if (!v.isConfigured) banner("Amazon ist noch nicht eingerichtet. Ein Administrator muss die Zugangsdaten unter Einstellungen eintragen.", "info")

        if (visible.isEmpty()) {
            p("empty") {
                +when {
                    v.orders.isEmpty() && v.fetchedAtEpochMs != null -> "Keine offenen Bestellungen. 🎉"
                    v.orders.isEmpty() -> "Noch keine Daten – auf „Aktualisieren“ klicken."
                    else -> "Keine Bestellungen für diesen Filter."
                }
            }
        }
        div("cards") {
            visible.forEach { orderCard(v, it) }
        }
    }

private fun FlowContent.orderCard(v: View, order: Order) {
    val cancel = order.hasCancellationRequest
    a(href = orderUrl(order.orderId), classes = "card order" + if (cancel) " cancel" else "") {
        if (cancel) {
            div("cancel-title") { +("⚠ STORNIERUNG ANGEFRAGT" + (order.cancellationReasons().firstOrNull()?.let { " – $it" } ?: "")) }
        }
        div("row") {
            strong { +order.orderId }
            strong { +formatMoney(order.proceeds?.grandTotal) }
        }
        div("badges") {
            badge(statusLabel(order.status), "blue")
            when {
                order.isOverdue() -> badge("Versand überfällig", "orange")
                order.isDueToday() -> badge("Heute versenden", "amber")
            }
            if (v.hasGiftCard(order.orderId)) badge("🎁 Mit Geschenkkarte", "purple")
            if (v.goodsIssueBooked(order.orderId)) badge("Warenausgang gebucht", "green")
            val msgs = v.messagesFor(order.orderId)
            if (msgs.isNotEmpty()) {
                val open = msgs.count { !v.isAnswered(it) }
                badge("✉ ${msgs.size}" + if (open > 0) " offen" else "", if (open > 0) "orange" else "gray")
            }
            order.fulfillment?.fulfillmentServiceLevel?.takeIf { it != "STANDARD" }?.let { badge(serviceLevelLabel(it), "gray") }
            when {
                v.addressFixFailed(order.orderId) -> badge("Adresskorrektur fehlgeschlagen", "red")
                v.needsAddressCheck(order.orderId) -> badge("Plenty: Adresse prüfen", "gray")
                v.plenty.cancellations.containsKey(order.orderId) -> badge("Storno ausgeführt", "gray")
            }
        }
        div("small") { +"Bestellt: ${formatDateTime(order.createdTime)}" }
        div("small" + if (order.isOverdue() || order.isDueToday()) " bold" else "") {
            +"Versand bis: ${formatDateTime(order.fulfillment?.shipByWindow?.latestDateTime)}"
        }
        val who = listOfNotNull(
            order.address?.name ?: order.buyer?.buyerName,
            listOfNotNull(order.address?.postalCode, order.address?.city).joinToString(" ").ifBlank { null },
        ).joinToString(", ")
        if (who.isNotBlank()) div { +who }
        order.orderItems.take(3).forEach { div("small ellipsis") { +"${it.quantityOrdered} × ${it.product?.title ?: it.product?.sellerSku ?: "Artikel"}" } }
        if (order.orderItems.size > 3) div("small") { +"+ ${order.orderItems.size - 3} weitere Positionen" }
    }
}

fun HTML.orderPage(ctx: Ctx, v: View, orderId: String, order: Order?, loadError: String?, repo: OrdersRepository) =
    page(ctx, "Bestellung $orderId", "orders", v) {
        p { a(href = "/") { +"← Zur Liste" } }
        if (order == null) {
            h1 { +"Bestellung nicht gefunden" }
            loadError?.let { banner(it, "error") }
            return@page
        }
        h1 { +"Bestellung ${order.orderId}" }
        if (v.refreshing) banner("Gerade läuft eine Aktualisierung. Aktionen werden danach ausgeführt (kann bis zu einer Minute dauern).", "info")
        if (order.hasCancellationRequest) {
            div("banner error") {
                strong { +"⚠ Stornierung angefragt" }
                order.cancellationReasons().forEach { div { +it } }
                div("small") { +"Bitte nicht versenden." }
            }
        }

        plentySection(ctx, v, order, repo)

        val messages = v.messagesFor(order.orderId)
        if (messages.isNotEmpty()) {
            section {
                h2 { +"Käufernachrichten (${messages.size})" }
                messages.forEach { messageCard(v, it) }
            }
        }
        if (v.hasGiftCard(order.orderId)) banner("🎁 Mit Geschenkkarte (Plenty-Status ${formatStatus(v.plentyFor(order.orderId)?.statusId)})", "info")
        if (v.goodsIssueBooked(order.orderId)) banner("Warenausgang in Plentymarkets gebucht – bei Amazon noch nicht als versandt bestätigt.", "info")

        section {
            h2 { +"Übersicht" }
            field("Bestellnummer", order.orderId)
            field("Status", statusLabel(order.status))
            field("Bestellt am", formatDateTime(order.createdTime))
            field("Versand spätestens", formatDateTime(order.fulfillment?.shipByWindow?.latestDateTime))
            field("Versand frühestens", formatDateTime(order.fulfillment?.shipByWindow?.earliestDateTime))
            field("Zustellung bis", order.fulfillment?.deliverByWindow?.let { "${formatDate(it.earliestDateTime)} – ${formatDate(it.latestDateTime)}" })
            field("Versandart", serviceLevelLabel(order.fulfillment?.fulfillmentServiceLevel))
            field("Versand durch", when (order.fulfillment?.fulfilledBy) { "MERCHANT" -> "Selbst (FBM)"; "AMAZON" -> "Amazon (FBA)"; else -> null })
            field("Marktplatz", order.salesChannel?.marketplaceName ?: order.salesChannel?.marketplaceId)
            field("Gesamtbetrag", formatMoney(order.proceeds?.grandTotal))
        }

        section {
            h2 { +"Artikel (${order.totalQuantity} Stück)" }
            loadError?.let { banner(it, "error") }
            order.orderItems.forEach { item ->
                val product = item.product
                div("card item") {
                    strong { +(product?.title ?: "Artikel") }
                    div { +("Menge: ${item.quantityOrdered}" + (item.fulfillment?.quantityUnfulfilled?.let { "  (offen: $it)" } ?: "")) }
                    div { +"Einzelpreis: ${formatMoney(product?.price?.unitPrice)}   Summe: ${formatMoney(item.lineTotal())}" }
                    product?.sellerSku?.let { div("small") { +"SKU: $it" } }
                    product?.asin?.let { div("small") { +"ASIN: $it" } }
                    product?.condition?.conditionType?.let { div("small") { +"Zustand: ${if (it == "NEW") "Neu" else it.lowercase()}" } }
                    item.fulfillment?.packing?.giftOption?.giftMessage?.let { div("small") { +"🎁 Geschenknachricht: $it" } }
                    item.cancellationRequest?.let { req ->
                        div("red bold") {
                            +("Stornierung angefragt" + listOfNotNull(requesterLabel(req.requester), req.cancelReason?.let { cancelReasonLabel(it) })
                                .joinToString(", ").let { if (it.isBlank()) "" else " ($it)" })
                        }
                    }
                }
            }
        }

        section {
            h2 { +"Käufer & Lieferadresse" }
            val address = order.address
            if (address == null && order.buyer == null) {
                p { +(if (v.piiIncluded) "Keine Adressdaten von Amazon erhalten." else "Adressdaten nicht freigegeben (Rolle „Direct-to-Consumer Shipping“ fehlt).") }
            }
            order.buyer?.buyerName?.let { field("Käufer", it) }
            order.buyer?.buyerCompanyName?.let { field("Firma", it) }
            order.buyer?.buyerEmail?.let { field("E-Mail", it) }
            order.buyer?.buyerPurchaseOrderNumber?.let { field("Bestellnr. Käufer", it) }
            if (address != null) {
                div("label") { +"Lieferadresse" }
                pre("address") { +address.formatted() }
                address.phone?.let { field("Telefon", it) }
                button(classes = "copy") { attributes["data-copy"] = address.formatted(); +"Adresse kopieren" }
            }
        }

        if (order.packages.isNotEmpty()) {
            section {
                h2 { +"Pakete" }
                order.packages.forEach { div { +listOfNotNull(it.carrier, it.trackingNumber, formatDateTime(it.shipTime)).joinToString(" · ") } }
            }
        }
        div("actions") {
            button(classes = "copy") { attributes["data-copy"] = order.orderId; +"Nr. kopieren" }
            a(href = sellerCentralOrderUrl(order), target = "_blank", classes = "button primary") {
                rel = "noopener noreferrer"; +"Im Seller Central öffnen"
            }
        }
    }

private fun FlowContent.plentySection(ctx: Ctx, v: View, order: Order, repo: OrdersRepository) {
    val id = order.orderId
    val plentyOrder = v.plentyFor(id)
    section("plenty") {
        h2 { +"Plentymarkets" }
        if (!v.plentyEnabled) {
            p("small") { +"Nicht eingerichtet (Einstellungen → Plentymarkets)." }
        } else {
            p {
                +(if (plentyOrder == null) "Noch kein Auftrag in Plentymarkets gefunden (Import kann etwas dauern)."
                else "Auftrag ${plentyOrder.id} · Status ${formatStatus(plentyOrder.statusId)}" + (plentyOrder.statusName?.let { " ($it)" } ?: ""))
            }
            postForm(ctx, "${orderUrl(id)}/plenty") { button { +"Status in Plentymarkets abfragen" } }
        }

        if (order.hasCancellationRequest) cancellationCard(ctx, v, order)
        if (plentyOrder != null && !order.hasCancellationRequest) splitCard(ctx, v, id, plentyOrder, repo)

        if (plentyOrder != null && v.needsAddressCheck(id)) {
            addressFixCard(ctx, v, id, plentyOrder)
        } else if (plentyOrder != null && v.plenty.addressFixes.containsKey(id)) {
            val fix = v.plenty.addressFixes.getValue(id)
            p("green") {
                +"✓ Adresse korrigiert am ${formatTime(fix.acceptedAtEpochMs)} (Versuch ${fix.attempt}), Status auf ${formatStatus(v.settings.plenty.releaseStatus)} gesetzt."
            }
        }
    }
}

private fun FlowContent.cancellationCard(ctx: Ctx, v: View, order: Order) {
    val record = v.plenty.cancellations[order.orderId]
    val cancelStatus = formatStatus(v.settings.plenty.cancelStatus)
    val confirm = "Stornierung annehmen?\n\nBestellung ${order.orderId}:\n1. Plentymarkets: Auftrag auf Status $cancelStatus setzen\n" +
        "2. Amazon: Stornierung bestätigen (Grund „Käufer hat storniert“)\n\nDas kann nicht rückgängig gemacht werden."
    div("card box red-box") {
        strong { +"Stornierungsanfrage bearbeiten" }
        if (record == null) {
            p("small") {
                +("Setzt den Auftrag in Plentymarkets auf Status $cancelStatus und bestätigt die Stornierung bei Amazon " +
                    "(Grund „Käufer hat storniert“, zählt nicht gegen deine Stornoquote).")
            }
            postForm(ctx, "${orderUrl(order.orderId)}/storno", confirm) { button(classes = "danger") { +"Stornierung annehmen" } }
        } else {
            div("small") { +"Ausgeführt am ${formatTime(record.submittedAtEpochMs)}" }
            div(if (record.plentyStatusSet) "green" else "red") {
                +(if (record.plentyStatusSet) "✓ Plentymarkets: Auftrag ${record.plentyOrderId} auf Status $cancelStatus gesetzt"
                else "✗ Plentymarkets: ${record.plentyError ?: "nicht ausgeführt"}")
            }
            div(when { record.amazonError != null -> "red"; record.amazonFeedStatus == "DONE" -> "green"; else -> "" }) {
                +(if (record.amazonFeedId != null) "Amazon: ${feedStatusLabel(record.amazonFeedStatus)}" + (record.amazonError?.let { " – $it" } ?: "")
                else "✗ Amazon: ${record.amazonError ?: "nicht ausgeführt"}")
            }
            div("actions") {
                if (record.amazonFeedId != null) postForm(ctx, "${orderUrl(order.orderId)}/storno-status", classes = "inline") { button { +"Stand bei Amazon prüfen" } }
                if (!record.plentyStatusSet || record.amazonFeedId == null) {
                    postForm(ctx, "${orderUrl(order.orderId)}/storno", confirm, classes = "inline") { button { +"Erneut versuchen" } }
                }
            }
        }
    }
}

private fun FlowContent.addressFixCard(ctx: Ctx, v: View, amazonOrderId: String, plentyOrder: PlentyOrder) {
    val original = plentyOrder.deliveryAddress
    val failed = v.addressFixFailed(amazonOrderId)
    val releaseStatus = formatStatus(v.settings.plenty.releaseStatus)
    div("card box teal-box") {
        strong(if (failed) "red" else null) {
            +(if (failed) "Adresskorrektur war nicht erfolgreich – Auftrag ist wieder im Status ${formatStatus(plentyOrder.statusId)}"
            else "Lieferadresse für DHL prüfen (Status ${formatStatus(plentyOrder.statusId)})")
        }
        if (original == null) {
            p { +"Keine Lieferadresse im Plenty-Auftrag gefunden." }
            return@div
        }
        val suggestion = DhlAddressFixer.suggest(original)
        val a = suggestion.address
        div("label") { +"Bisher:" }
        pre("address") { +formatPlentyAddress(original) }
        if (suggestion.changes.isNotEmpty()) {
            div("label") { +"Vorschlag:" }
            ul { suggestion.changes.forEach { li("small") { +it } } }
        } else {
            p("small") { +"Kein automatischer Fehler gefunden – bitte Felder prüfen und ggf. anpassen." }
        }
        suggestion.warnings.forEach { div("small orange") { +"⚠ $it" } }
        postForm(ctx, "${orderUrl(amazonOrderId)}/adresse",
            "Neue Lieferadresse in Plentymarkets übernehmen (Auftrag ${plentyOrder.id}) und Status auf $releaseStatus setzen?") {
            div("grid") {
                fun f(label: String, name: String, value: String?, cls: String = "") = label(cls) { +label; textInput(name = name) { this.value = value.orEmpty() } }
                f("Firma", "name1", a.name1, "wide")
                f("Vorname", "name2", a.name2)
                f("Nachname", "name3", a.name3)
                f("Straße / PACKSTATION", "address1", a.address1)
                f("Nr.", "address2", a.address2)
                f("Adresszusatz", "address3", a.address3, "wide")
                f("Postnummer (nur Packstation/Filiale)", "postNumber", a.postNumber, "wide")
                f("PLZ", "postalCode", a.postalCode)
                f("Ort", "town", a.town)
            }
            button(classes = "primary") { +"Korrektur übernehmen (Status → $releaseStatus)" }
        }
    }
}

fun formatPlentyAddress(a: PlentyAddress): String = listOfNotNull(
    a.name1, listOfNotNull(a.name2, a.name3).filter { it.isNotBlank() }.joinToString(" "), a.name4,
    listOfNotNull(a.address1, a.address2).filter { it.isNotBlank() }.joinToString(" "),
    a.address3, a.postNumber?.takeIf { it.isNotBlank() }?.let { "Postnummer $it" },
    listOfNotNull(a.postalCode, a.town).filter { it.isNotBlank() }.joinToString(" "),
).filter { it.isNotBlank() }.joinToString("\n")

private fun FlowContent.splitCard(ctx: Ctx, v: View, amazonOrderId: String, plentyOrder: PlentyOrder, repo: OrdersRepository) {
    val record = v.plenty.splits[amazonOrderId]
    if (record != null) {
        p(if (record.error == null) "green" else "red") {
            +(if (record.error == null) "✓ In ${record.deliveryOrderIds.size} Lieferaufträge aufgeteilt" +
                record.deliveryOrderIds.filterNotNull().takeIf { it.isNotEmpty() }?.joinToString(", ", " (", ")").orEmpty()
            else "✗ Aufteilung unvollständig (${record.deliveryOrderIds.size} von ${record.plannedPackages} angelegt): ${record.error}")
        }
        return
    }
    if (plentyOrder.hasDeliveryOrders == true) {
        p("small") { +"Für diesen Auftrag gibt es in Plentymarkets bereits Lieferaufträge." }
        return
    }
    val articles = plentyOrder.orderItems.filter { it.isArticle }
    if (articles.isEmpty()) return
    val limits = v.articles.maxPerPackage
    val missing = articles.filter { limits[it.itemVariationId] == null }
    val plan = repo.planPackages(plentyOrder)
    if (!plan.needsSplit) {
        if (missing.isNotEmpty()) {
            p("small") {
                +"Paketaufteilung: Für ${missing.size} Artikel ist keine Paketgröße hinterlegt ("
                a(href = "/artikel") { +"Artikelliste" }
                +")."
            }
        }
        return
    }
    div("card box blue-box") {
        strong { +"Passt nicht in ein Paket: Aufteilung in ${plan.packageCount} Lieferaufträge" }
        plan.packages.forEachIndexed { i, pkg ->
            div("small") { +("Paket ${i + 1}: " + pkg.joinToString(", ") { "${it.quantity} × ${it.line.name}" }) }
        }
        if (missing.isNotEmpty()) {
            div("small orange") { +("⚠ Ohne Paketgröße (kommt komplett in Paket 1): " + missing.joinToString { it.orderItemName ?: "Artikel" }) }
        }
        postForm(ctx, "${orderUrl(amazonOrderId)}/aufteilen",
            "Plentymarkets-Auftrag ${plentyOrder.id} in ${plan.packageCount} Lieferaufträge aufteilen (ein Lieferauftrag je Paket)? Versandkosten kommen in den ersten Lieferauftrag.") {
            button(classes = "primary") { +"Aufteilung bestätigen" }
        }
    }
}
