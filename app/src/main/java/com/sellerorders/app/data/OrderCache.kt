package com.sellerorders.app.data

import android.content.Context
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpJson
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class CachedOrders(
    val fetchedAtEpochMs: Long,
    val orders: List<Order>,
    val piiIncluded: Boolean,
    val warnings: List<String> = emptyList(),
)

/**
 * Letzter Abruf wird lokal gespeichert, damit die Liste beim Öffnen sofort da ist.
 * (Amazon erlaubt nur wenige Abrufe pro Minute.)
 */
class OrderCache(context: Context) {
    private val file = File(context.filesDir, "orders_cache.json")

    fun read(): CachedOrders? = runCatching {
        if (!file.exists()) null else SpJson.decodeFromString(CachedOrders.serializer(), file.readText())
    }.getOrNull()

    fun write(data: CachedOrders) {
        file.writeText(SpJson.encodeToString(CachedOrders.serializer(), data))
    }

    fun clear() {
        file.delete()
    }
}
