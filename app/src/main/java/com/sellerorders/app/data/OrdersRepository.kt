package com.sellerorders.app.data

import com.sellerorders.app.api.FetchResult
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiClient
import kotlinx.coroutines.delay

class OrdersRepository(
    private val settingsStore: SettingsStore,
    private val cache: OrderCache,
) {
    private var client: SpApiClient? = null
    private var clientSettings: AppSettings? = null

    fun settings(): AppSettings = settingsStore.load()

    fun saveSettings(settings: AppSettings) {
        val old = settingsStore.load()
        settingsStore.save(settings)
        if (old != settings) {
            cache.clear()
            client = null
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
}
