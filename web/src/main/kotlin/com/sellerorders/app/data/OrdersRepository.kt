package com.sellerorders.app.data

import com.sellerorders.app.api.FetchResult
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiClient
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.MailClient
import com.sellerorders.app.mail.SentReply
import com.sellerorders.app.api.cancellationRequest
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyClient
import com.sellerorders.app.plenty.PlentyOrder
import kotlinx.coroutines.delay

private const val MAX_PLENTY_LOOKUPS = 150

class OrdersRepository(
    private val settingsStore: SettingsStorage,
    private val cache: OrderCacheStorage,
    private val messageCache: MessageCacheStorage,
    private val plentyStore: PlentyStateStorage,
    private val articleStore: ArticleStorage,
) {
    private var plentyClient: PlentyClient? = null
    private var plentyClientConfig: Any? = null

    private var client: SpApiClient? = null
    private var clientSettings: AppSettings? = null

    fun settings(): AppSettings = settingsStore.load()

    fun saveSettings(settings: AppSettings) {
        val old = settingsStore.load()
        settingsStore.save(settings)
        if (old.api != settings.api || old.demoMode != settings.demoMode) {
            cache.clear()
            client = null
        }
        if (old.mail != settings.mail || old.demoMode != settings.demoMode) {
            messageCache.write(messageCache.read().copy(fetchedAtEpochMs = 0, messages = emptyList()))
        }
    }

    fun cached(): CachedOrders? = cache.read()

    suspend fun refresh(): CachedOrders {
        val settings = settingsStore.load()
        val result: FetchResult = if (settings.demoMode) {
            delay(600)
            FetchResult(DemoData.orders(), piiIncluded = true, warnings = listOf("Demo-Modus: Es werden Beispieldaten angezeigt."))
        } else {
            clientFor(settings).fetchOpenOrders()
        }
        val data = CachedOrders(System.currentTimeMillis(), result.orders, result.piiIncluded, result.warnings)
        cache.write(data)
        return data
    }

    suspend fun loadOrderDetails(orderId: String): Order? {
        val settings = settingsStore.load()
        if (settings.demoMode) return DemoData.orders().firstOrNull { it.orderId == orderId }
        val withPii = cache.read()?.piiIncluded ?: settings.api.requestPii
        return clientFor(settings).getOrder(orderId, withPii)
    }

    private fun clientFor(settings: AppSettings): SpApiClient {
        val existing = client
        if (existing != null && clientSettings == settings) return existing
        return SpApiClient(settings.api).also {
            client = it
            clientSettings = settings
        }
    }

    fun cachedMessages(): CachedMessages = messageCache.read()

    fun messagesEnabled(): Boolean {
        val s = settingsStore.load()
        return s.demoMode || s.mail.isComplete
    }

    suspend fun refreshMessages(): CachedMessages {
        val settings = settingsStore.load()
        val messages: List<BuyerMessage> = when {
            settings.demoMode -> DemoData.messages()
            settings.mail.isComplete -> MailClient(settings.mail).fetchBuyerMessages()
            else -> emptyList()
        }
        val data = messageCache.read().copy(fetchedAtEpochMs = System.currentTimeMillis(), messages = messages)
        messageCache.write(data)
        return data
    }

    suspend fun sendReply(message: BuyerMessage, text: String): CachedMessages {
        val settings = settingsStore.load()
        val reply: SentReply = if (settings.demoMode) {
            delay(500)
            SentReply(message.messageId, text, System.currentTimeMillis())
        } else {
            MailClient(settings.mail).sendReply(message, text)
        }
        val current = messageCache.read()
        val data = current.copy(replies = current.replies + reply)
        messageCache.write(data)
        return data
    }

    // ---------------- Plentymarkets ----------------

    fun plentyState(): PlentyState = plentyStore.read()

    fun plentyEnabled(): Boolean {
        val s = settingsStore.load()
        return s.demoMode || s.plenty.isComplete
    }

    private fun plenty(settings: AppSettings): PlentyClient {
        val existing = plentyClient
        if (existing != null && plentyClientConfig == settings.plenty) return existing
        return PlentyClient(settings.plenty).also { plentyClient = it; plentyClientConfig = settings.plenty }
    }

    private fun demoPlentyOrders(state: PlentyState): Map<String, PlentyOrder> =
        DemoData.plentyOrders().associateBy { it.externalOrderId!! }.mapValues { (k, v) -> state.orders[k] ?: v }

    /**
     * Aktualisiert den Plenty-Stand der offenen Amazon-Bestellungen:
     * 1. alle Plenty-Aufträge im Prüfstatus (Standard 2) in einem Abruf,
     * 2. für alle übrigen Amazon-Bestellungen einzeln über die externe Auftragsnummer
     *    (damit Status wie 4.1 = Geschenkkarte oder 7 = Warenausgang gebucht bekannt sind).
     */
    suspend fun refreshPlenty(amazonOrderIds: List<String>): PlentyState {
        val settings = settingsStore.load()
        val state = plentyStore.read()
        val checkStatus = settings.plenty.addressCheckStatus
        val found = mutableMapOf<String, PlentyOrder>()
        val notFound = mutableSetOf<String>()
        var error: String? = null
        when {
            settings.demoMode -> {
                val demo = demoPlentyOrders(state)
                found.putAll(demo)
                notFound += amazonOrderIds.filter { it !in demo }
            }
            settings.plenty.isComplete -> {
                val client = plenty(settings)
                client.ordersWithStatus(checkStatus).forEach { o -> o.externalOrderId?.let { found[it] = o } }
                // Einzelabfragen nacheinander (Plenty erlaubt ca. 200 Lesezugriffe pro Minute).
                for (id in amazonOrderIds.filter { it !in found }.take(MAX_PLENTY_LOOKUPS)) {
                    try {
                        val o = client.findByExternalOrderId(id)
                        if (o != null) found[id] = o else notFound += id
                    } catch (e: Exception) {
                        error = e.message
                        if ((e as? com.sellerorders.app.plenty.PlentyException)?.httpCode in listOf(401, 403, 429)) break
                    }
                }
            }
            else -> return state
        }
        val merged = state.orders.toMutableMap()
        merged.putAll(found)
        notFound.forEach { merged.remove(it) }
        val newState = state.copy(
            fetchedAtEpochMs = System.currentTimeMillis(),
            orders = merged,
            inCheckStatus = merged.filterValues { it.hasStatus(checkStatus) }.keys,
            error = error,
        )
        plentyStore.write(newState)
        return newState
    }

    /** Fragt den Plenty-Auftrag zu einer Amazon-Bestellung ab. */
    suspend fun lookupPlenty(amazonOrderId: String): PlentyState {
        val settings = settingsStore.load()
        val state = plentyStore.read()
        val order = when {
            settings.demoMode -> demoPlentyOrders(state)[amazonOrderId]
            settings.plenty.isComplete -> plenty(settings).findByExternalOrderId(amazonOrderId)
            else -> null
        }
        val inCheck = if (order?.hasStatus(settings.plenty.addressCheckStatus) == true)
            state.inCheckStatus + amazonOrderId else state.inCheckStatus - amazonOrderId
        val newState = state.copy(
            orders = if (order != null) state.orders + (amazonOrderId to order) else state.orders - amazonOrderId,
            inCheckStatus = inCheck,
        )
        plentyStore.write(newState)
        return newState
    }

    /** Übernimmt die korrigierte Lieferadresse in Plenty und setzt den Auftrag auf den Freigabe-Status (Standard 5). */
    suspend fun acceptAddressFix(amazonOrderId: String, plentyOrder: PlentyOrder, address: PlentyAddress): PlentyState {
        val settings = settingsStore.load()
        val addressId = plentyOrder.deliveryAddressId
            ?: throw IllegalStateException("Der Plenty-Auftrag hat keine Lieferadresse.")
        val release = settings.plenty.releaseStatus
        if (settings.demoMode) {
            delay(500)
        } else {
            val client = plenty(settings)
            client.updateDeliveryAddress(plentyOrder.id, addressId, address)
            client.setStatus(plentyOrder.id, release)
        }
        val state = plentyStore.read()
        val previous = state.addressFixes[amazonOrderId]
        val updatedOrder = plentyOrder.copy(
            statusId = release,
            addresses = plentyOrder.addresses.map { if (it.id == addressId) address.copy(id = addressId) else it },
        )
        val newState = state.copy(
            orders = state.orders + (amazonOrderId to updatedOrder),
            inCheckStatus = state.inCheckStatus - amazonOrderId,
            addressFixes = state.addressFixes + (amazonOrderId to AddressFixRecord(
                amazonOrderId, plentyOrder.id, System.currentTimeMillis(), (previous?.attempt ?: 0) + 1,
            )),
        )
        plentyStore.write(newState)
        return newState
    }

    /**
     * Nimmt die vom Käufer angefragte Stornierung an:
     * 1. Plenty-Auftrag suchen, 2. Stornierung bei Amazon per Feed bestätigen (Grund „BuyerCanceled“),
     * 3. Plenty-Auftrag auf den Storno-Status (Standard 8) setzen.
     */
    suspend fun acceptCancellation(order: Order): PlentyState {
        val settings = settingsStore.load()
        val buyerRequested = order.orderItems.any { it.cancellationRequest?.requester.equals("BUYER", true) } ||
            order.orderItems.any { it.cancellationRequest != null && it.cancellationRequest?.requester == null }
        require(buyerRequested) { "Für diese Bestellung liegt keine Stornierungsanfrage des Käufers vor." }

        var record = CancelRecord(order.orderId, System.currentTimeMillis())
        var plentyOrder: PlentyOrder? = null

        if (settings.demoMode) {
            delay(700)
            val demo = demoPlentyOrders(plentyStore.read())[order.orderId]
            plentyOrder = demo
            record = record.copy(plentyOrderId = demo?.id, plentyStatusSet = demo != null,
                plentyError = if (demo == null) "Demo: kein Plenty-Auftrag" else null,
                amazonFeedId = "DEMO-FEED", amazonFeedStatus = "IN_QUEUE")
        } else {
            // 1. Plenty-Auftrag suchen
            if (settings.plenty.isComplete) {
                plentyOrder = runCatching { plenty(settings).findByExternalOrderId(order.orderId) }
                    .onFailure { record = record.copy(plentyError = it.message) }.getOrNull()
                if (plentyOrder == null && record.plentyError == null) {
                    record = record.copy(plentyError = "Auftrag in Plentymarkets nicht gefunden (noch nicht importiert?).")
                }
            } else {
                record = record.copy(plentyError = "Plentymarkets ist nicht eingerichtet.")
            }
            // 2. Amazon
            if (settings.sellerId.isBlank()) {
                record = record.copy(amazonError = "Händler-ID (Seller ID) fehlt in den Einstellungen.")
            } else {
                runCatching { clientFor(settings).submitBuyerCancellation(settings.sellerId, order) }
                    .onSuccess { record = record.copy(amazonFeedId = it, amazonFeedStatus = "IN_QUEUE") }
                    .onFailure { record = record.copy(amazonError = it.message) }
            }
            // 3. Plenty-Status setzen
            val po = plentyOrder
            if (po != null) {
                runCatching { plenty(settings).setStatus(po.id, settings.plenty.cancelStatus) }
                    .onSuccess { record = record.copy(plentyOrderId = po.id, plentyStatusSet = true) }
                    .onFailure { record = record.copy(plentyOrderId = po.id, plentyError = it.message) }
            }
        }

        val state = plentyStore.read()
        val finalPlenty = plentyOrder
        val newState = state.copy(
            cancellations = state.cancellations + (order.orderId to record),
            orders = if (finalPlenty != null && record.plentyStatusSet)
                state.orders + (order.orderId to finalPlenty.copy(statusId = settings.plenty.cancelStatus)) else state.orders,
            inCheckStatus = if (record.plentyStatusSet) state.inCheckStatus - order.orderId else state.inCheckStatus,
        )
        plentyStore.write(newState)
        return newState
    }

    /** Fragt den Verarbeitungsstand des Amazon-Storno-Feeds ab. */
    suspend fun refreshCancelFeed(amazonOrderId: String): PlentyState {
        val settings = settingsStore.load()
        val state = plentyStore.read()
        val record = state.cancellations[amazonOrderId] ?: return state
        val feedId = record.amazonFeedId ?: return state
        var updated = record
        if (settings.demoMode) {
            updated = record.copy(amazonFeedStatus = "DONE")
        } else {
            val status = clientFor(settings).getFeedStatus(feedId)
            updated = record.copy(amazonFeedStatus = status.processingStatus)
            if (status.processingStatus == "DONE" && status.resultFeedDocumentId != null) {
                val report = runCatching { clientFor(settings).getFeedResult(status.resultFeedDocumentId) }.getOrNull()
                val errors = report?.let { Regex("""<MessagesWithError>(\d+)</MessagesWithError>""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                if (errors != null && errors > 0) {
                    val desc = Regex("""<ResultDescription>(.*?)</ResultDescription>""", RegexOption.DOT_MATCHES_ALL)
                        .find(report)?.groupValues?.get(1)?.trim()
                    updated = updated.copy(amazonError = "Amazon meldet einen Fehler: ${desc ?: "siehe Seller Central"}")
                }
            }
        }
        val newState = state.copy(cancellations = state.cancellations + (amazonOrderId to updated))
        plentyStore.write(newState)
        return newState
    }

    // ---------------- Artikel & Paketaufteilung ----------------

    fun articles(): ArticleData = articleStore.read()

    suspend fun refreshArticles(): ArticleData {
        val settings = settingsStore.load()
        val list = when {
            settings.demoMode -> DemoData.plentyArticles()
            settings.plenty.isComplete -> plenty(settings).activeArticlesWithStock()
            else -> return articleStore.read()
        }
        val data = articleStore.read().copy(fetchedAtEpochMs = System.currentTimeMillis(), articles = list)
        articleStore.write(data)
        return data
    }

    fun setMaxPerPackage(variationId: Int, max: Int?): ArticleData {
        val data = articleStore.read()
        val map = if (max == null || max <= 0) data.maxPerPackage - variationId else data.maxPerPackage + (variationId to max)
        val updated = data.copy(maxPerPackage = map)
        articleStore.write(updated)
        return updated
    }

    /** Aufteilungsvorschlag für einen Plenty-Auftrag. */
    fun planPackages(plentyOrder: PlentyOrder): com.sellerorders.app.plenty.PackagePlanner.Plan {
        val lines = plentyOrder.orderItems.filter { it.isArticle }.map {
            com.sellerorders.app.plenty.PackagePlanner.Line(it.id, it.itemVariationId!!, it.orderItemName ?: "Artikel", it.quantity.toInt())
        }
        return com.sellerorders.app.plenty.PackagePlanner.plan(lines, articleStore.read().maxPerPackage)
    }

    /**
     * Teilt den Plenty-Auftrag in Lieferaufträge auf (ein Lieferauftrag je Paket).
     * Positionen ohne Artikel (z. B. Versandkosten) kommen in den ersten Lieferauftrag,
     * damit keine Restmengen am Hauptauftrag bleiben.
     */
    suspend fun splitIntoDeliveryOrders(amazonOrderId: String, plentyOrder: PlentyOrder): PlentyState {
        val settings = settingsStore.load()
        val plan = planPackages(plentyOrder)
        require(plan.needsSplit) { "Der Auftrag passt in ein Paket – keine Aufteilung nötig." }
        require(plentyOrder.hasDeliveryOrders != true) { "Für diesen Auftrag gibt es in Plentymarkets schon Lieferaufträge." }
        val others = plentyOrder.orderItems.filter { !it.isArticle && it.quantity > 0 }
        val created = mutableListOf<Int?>()
        var error: String? = null
        for ((index, pkg) in plan.packages.withIndex()) {
            val quantities = pkg.associate { it.line.orderItemId to it.quantity }.toMutableMap()
            if (index == 0) others.forEach { quantities[it.id] = it.quantity.toInt().coerceAtLeast(1) }
            try {
                created += if (settings.demoMode) { delay(300); 5000 + index } else
                    plenty(settings).createDeliveryOrder(plentyOrder.id, quantities)
            } catch (e: Exception) {
                error = "Paket ${index + 1} von ${plan.packageCount}: ${e.message}"
                break
            }
        }
        val record = SplitRecord(amazonOrderId, plentyOrder.id, System.currentTimeMillis(), created, plan.packageCount, error)
        val state = plentyStore.read()
        val newState = state.copy(
            splits = state.splits + (amazonOrderId to record),
            orders = if (created.isNotEmpty()) state.orders + (amazonOrderId to plentyOrder.copy(hasDeliveryOrders = true)) else state.orders,
        )
        plentyStore.write(newState)
        return newState
    }
}
