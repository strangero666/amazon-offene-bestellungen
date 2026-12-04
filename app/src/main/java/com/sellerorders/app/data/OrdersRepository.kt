package com.sellerorders.app.data

import com.sellerorders.app.api.FetchResult
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiClient
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.MailClient
import com.sellerorders.app.mail.SentReply
import kotlinx.coroutines.delay

class OrdersRepository(
    private val settingsStore: SettingsStore,
    private val cache: OrderCache,
    private val messageCache: MessageCache,
) {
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
}
