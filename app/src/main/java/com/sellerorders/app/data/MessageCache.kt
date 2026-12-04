package com.sellerorders.app.data

import android.content.Context
import com.sellerorders.app.api.SpJson
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.SentReply
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class CachedMessages(
    val fetchedAtEpochMs: Long = 0,
    val messages: List<BuyerMessage> = emptyList(),
    /** Aus der App gesendete Antworten (bleiben auch nach neuem Abruf erhalten). */
    val replies: List<SentReply> = emptyList(),
)

class MessageCache(context: Context) {
    private val file = File(context.filesDir, "messages_cache.json")

    fun read(): CachedMessages = runCatching {
        if (!file.exists()) CachedMessages() else SpJson.decodeFromString(CachedMessages.serializer(), file.readText())
    }.getOrDefault(CachedMessages())

    fun write(data: CachedMessages) {
        file.writeText(SpJson.encodeToString(CachedMessages.serializer(), data))
    }

    fun clear() {
        file.delete()
    }
}
