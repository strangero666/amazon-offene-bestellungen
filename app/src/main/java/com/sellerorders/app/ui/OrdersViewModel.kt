package com.sellerorders.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiException
import com.sellerorders.app.api.sortedByUrgency
import com.sellerorders.app.data.AppSettings
import com.sellerorders.app.data.MessageCache
import com.sellerorders.app.data.PlentyState
import com.sellerorders.app.data.ArticleData
import com.sellerorders.app.data.ArticleStore
import com.sellerorders.app.data.PlentyStateStore
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyOrder
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.SentReply
import com.sellerorders.app.data.OrderCache
import com.sellerorders.app.data.OrdersRepository
import com.sellerorders.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object List : Screen
    data class Detail(val orderId: String) : Screen
    data object Settings : Screen
    data object Messages : Screen
    data object Articles : Screen
    data class Message(val messageId: String, val from: Screen = Messages) : Screen
}

data class UiState(
    val screen: Screen = Screen.List,
    val settings: AppSettings? = null,
    val orders: List<Order> = emptyList(),
    val fetchedAtEpochMs: Long? = null,
    val piiIncluded: Boolean = true,
    val warnings: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    /** Vollständig geladene Bestellungen (getOrder), nach ID. */
    val details: Map<String, Order> = emptyMap(),
    val search: String = "",
    val messagesEnabled: Boolean = false,
    val messages: List<BuyerMessage> = emptyList(),
    val replies: List<SentReply> = emptyList(),
    val messagesLoading: Boolean = false,
    val messagesError: String? = null,
    val sending: Boolean = false,
    val sendError: String? = null,
    /** Erhöht sich nach jedem erfolgreichen Senden (zum Leeren des Eingabefelds). */
    val sentCounter: Int = 0,
    val plentyEnabled: Boolean = false,
    val plenty: PlentyState = PlentyState(),
    val plentyLoading: Boolean = false,
    val plentyError: String? = null,
    /** Läuft gerade eine Plenty-/Storno-Aktion? */
    val actionRunning: Boolean = false,
    val actionError: String? = null,
    val actionDone: String? = null,
    val articles: ArticleData = ArticleData(),
    val articlesLoading: Boolean = false,
    val articlesError: String? = null,
) {
    fun plentyFor(amazonOrderId: String): PlentyOrder? = plenty.orders[amazonOrderId]

    /** Plenty-Status 7: Warenausgang gebucht, bei Amazon aber noch offen. */
    fun goodsIssueBooked(amazonOrderId: String): Boolean =
        plentyFor(amazonOrderId)?.hasStatus(settings?.plenty?.shippedStatus ?: 7.0) == true

    /** Plenty-Status 4.1: Auftrag mit Geschenkkarte. */
    fun hasGiftCard(amazonOrderId: String): Boolean =
        plentyFor(amazonOrderId)?.hasExactStatus(settings?.plenty?.giftCardStatus ?: 4.1) == true
    fun needsAddressCheck(amazonOrderId: String) = amazonOrderId in plenty.inCheckStatus
    fun addressFixFailed(amazonOrderId: String) =
        needsAddressCheck(amazonOrderId) && plenty.addressFixes.containsKey(amazonOrderId)

    fun messagesFor(orderId: String) = messages.filter { it.orderId == orderId }
    fun repliesFor(messageId: String) = replies.filter { it.inReplyTo == messageId }
    fun isAnswered(m: BuyerMessage) = replies.any { it.inReplyTo == m.messageId }
    val unansweredCount: Int get() = messages.count { !isAnswered(it) }

    val isConfigured: Boolean get() = settings?.demoMode == true || settings?.api?.isComplete == true
}

class OrdersViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = OrdersRepository(SettingsStore(app), OrderCache(app), MessageCache(app), PlentyStateStore(app), ArticleStore(app))
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    init {
        val settings = repo.settings()
        val cached = repo.cached()
        _state.value = UiState(
            screen = if (settings.demoMode || settings.api.isComplete) Screen.List else Screen.Settings,
            settings = settings,
            orders = cached?.orders?.sortedByUrgency() ?: emptyList(),
            fetchedAtEpochMs = cached?.fetchedAtEpochMs,
            piiIncluded = cached?.piiIncluded ?: true,
            warnings = cached?.warnings ?: emptyList(),
            messagesEnabled = repo.messagesEnabled(),
            messages = repo.cachedMessages().messages,
            replies = repo.cachedMessages().replies,
            plentyEnabled = repo.plentyEnabled(),
            plenty = repo.plentyState(),
            articles = repo.articles(),
        )
        // Beim Start automatisch laden, wenn der letzte Abruf älter als 5 Minuten ist.
        val stale = cached == null || System.currentTimeMillis() - cached.fetchedAtEpochMs > 5 * 60_000
        if (_state.value.isConfigured && stale) refresh()
        else {
            refreshMessages()
            refreshPlenty()
        }
    }

    fun refreshPlenty() {
        if (!_state.value.plentyEnabled || _state.value.plentyLoading) return
        _state.update { it.copy(plentyLoading = true, plentyError = null) }
        viewModelScope.launch {
            try {
                val p = repo.refreshPlenty(_state.value.orders.map { it.orderId })
                _state.update { it.copy(plentyLoading = false, plenty = p, plentyError = p.error) }
            } catch (e: Exception) {
                _state.update { it.copy(plentyLoading = false, plentyError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun lookupPlenty(amazonOrderId: String) {
        if (!_state.value.plentyEnabled) return
        _state.update { it.copy(plentyLoading = true, plentyError = null) }
        viewModelScope.launch {
            try {
                val p = repo.lookupPlenty(amazonOrderId)
                _state.update { it.copy(plentyLoading = false, plenty = p, plentyError = p.error) }
            } catch (e: Exception) {
                _state.update { it.copy(plentyLoading = false, plentyError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private fun runAction(done: String, block: suspend () -> PlentyState) {
        if (_state.value.actionRunning) return
        _state.update { it.copy(actionRunning = true, actionError = null, actionDone = null) }
        viewModelScope.launch {
            try {
                val p = block()
                _state.update { it.copy(actionRunning = false, plenty = p, actionDone = done) }
            } catch (e: Exception) {
                _state.update { it.copy(actionRunning = false, actionError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun acceptAddressFix(amazonOrderId: String, plentyOrder: PlentyOrder, address: PlentyAddress) =
        runAction("Adresse in Plentymarkets geändert und Status gesetzt.") {
            repo.acceptAddressFix(amazonOrderId, plentyOrder, address)
        }

    fun acceptCancellation(order: Order) = runAction("Stornierung ausgeführt.") { repo.acceptCancellation(order) }

    fun refreshCancelFeed(amazonOrderId: String) = runAction("Stand bei Amazon abgefragt.") {
        repo.refreshCancelFeed(amazonOrderId)
    }

    fun openArticles() {
        _state.update { it.copy(screen = Screen.Articles) }
        val a = _state.value.articles
        if (a.articles.isEmpty() || System.currentTimeMillis() - a.fetchedAtEpochMs > 60 * 60_000) refreshArticles()
    }

    fun refreshArticles() {
        if (!_state.value.plentyEnabled || _state.value.articlesLoading) return
        _state.update { it.copy(articlesLoading = true, articlesError = null) }
        viewModelScope.launch {
            try {
                val a = repo.refreshArticles()
                _state.update { it.copy(articlesLoading = false, articles = a) }
            } catch (e: Exception) {
                _state.update { it.copy(articlesLoading = false, articlesError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun setMaxPerPackage(variationId: Int, max: Int?) {
        val a = repo.setMaxPerPackage(variationId, max)
        _state.update { it.copy(articles = a) }
    }

    fun planPackages(order: PlentyOrder) = repo.planPackages(order)

    fun splitIntoDeliveryOrders(amazonOrderId: String, order: PlentyOrder) =
        runAction("Lieferaufträge in Plentymarkets angelegt.") { repo.splitIntoDeliveryOrders(amazonOrderId, order) }

    fun refreshMessages() {
        if (!_state.value.messagesEnabled || _state.value.messagesLoading) return
        _state.update { it.copy(messagesLoading = true, messagesError = null) }
        viewModelScope.launch {
            try {
                val data = repo.refreshMessages()
                _state.update { it.copy(messagesLoading = false, messages = data.messages, replies = data.replies) }
            } catch (e: Exception) {
                _state.update { it.copy(messagesLoading = false, messagesError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun sendReply(message: BuyerMessage, text: String) {
        if (text.isBlank() || _state.value.sending) return
        _state.update { it.copy(sending = true, sendError = null) }
        viewModelScope.launch {
            try {
                val data = repo.sendReply(message, text.trim())
                _state.update { it.copy(sending = false, replies = data.replies, sentCounter = it.sentCounter + 1) }
            } catch (e: Exception) {
                _state.update { it.copy(sending = false, sendError = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun openMessages() {
        _state.update { it.copy(screen = Screen.Messages) }
        refreshMessages()
    }

    fun openMessage(messageId: String, from: Screen) =
        _state.update { it.copy(screen = Screen.Message(messageId, from), sendError = null) }

    fun back() = _state.update {
        val target = when (val sc = it.screen) {
            is Screen.Message -> sc.from
            else -> Screen.List
        }
        it.copy(screen = target)
    }

    fun refresh() {
        refreshMessages()
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val data = repo.refresh()
                _state.update {
                    it.copy(
                        loading = false,
                        orders = data.orders.sortedByUrgency(),
                        fetchedAtEpochMs = data.fetchedAtEpochMs,
                        piiIncluded = data.piiIncluded,
                        warnings = data.warnings,
                        details = emptyMap(),
                    )
                }
                refreshPlenty()
            } catch (e: SpApiException) {
                _state.update { it.copy(loading = false, error = e.message) }
                refreshPlenty()
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = "Unerwarteter Fehler: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    fun openOrder(orderId: String) {
        _state.update { it.copy(screen = Screen.Detail(orderId), detailError = null, actionError = null, actionDone = null) }
        if (_state.value.plentyFor(orderId) == null || _state.value.plentyFor(orderId)?.statusId == null) lookupPlenty(orderId)
        val order = _state.value.orders.firstOrNull { it.orderId == orderId }
        // Wenn in der Liste keine Positionen enthalten sind, die Bestellung einzeln nachladen.
        if (order != null && order.orderItems.isNotEmpty()) return
        if (_state.value.details.containsKey(orderId)) return
        _state.update { it.copy(detailLoading = true) }
        viewModelScope.launch {
            try {
                val full = repo.loadOrderDetails(orderId)
                _state.update {
                    it.copy(
                        detailLoading = false,
                        details = if (full != null) it.details + (orderId to full) else it.details,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(detailLoading = false, detailError = e.message) }
            }
        }
    }

    fun openSettings() = _state.update { it.copy(screen = Screen.Settings) }


    fun setSearch(text: String) = _state.update { it.copy(search = text) }

    fun saveSettings(settings: AppSettings) {
        val old = _state.value.settings
        val changed = old?.api != settings.api || old?.demoMode != settings.demoMode
        val mailChanged = old?.mail != settings.mail || old?.demoMode != settings.demoMode
        repo.saveSettings(settings)
        _state.update {
            it.copy(
                messagesEnabled = repo.messagesEnabled(),
                messages = if (mailChanged) emptyList() else it.messages,
                messagesError = null,
                plentyEnabled = repo.plentyEnabled(),
            )
        }
        _state.update {
            if (changed) {
                it.copy(settings = settings, screen = Screen.List, orders = emptyList(), fetchedAtEpochMs = null,
                    warnings = emptyList(), error = null, details = emptyMap())
            } else {
                it.copy(settings = settings, screen = Screen.List)
            }
        }
        val plentyChanged = old?.plenty != settings.plenty || old?.demoMode != settings.demoMode
        if (changed && _state.value.isConfigured) refresh()
        else {
            if (mailChanged) refreshMessages()
            if (plentyChanged) refreshPlenty()
        }
    }
}
