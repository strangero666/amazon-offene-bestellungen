package com.sellerorders.app.data

import android.content.Context
import com.sellerorders.app.api.SpJson
import com.sellerorders.app.plenty.PlentyArticle
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class ArticleData(
    val fetchedAtEpochMs: Long = 0,
    val articles: List<PlentyArticle> = emptyList(),
    /** Max. Stück pro Paket je Varianten-ID (nur auf diesem Gerät gespeichert). */
    val maxPerPackage: Map<Int, Int> = emptyMap(),
)

class ArticleStore(context: Context) {
    private val file = File(context.filesDir, "articles.json")

    fun read(): ArticleData = runCatching {
        if (!file.exists()) ArticleData() else SpJson.decodeFromString(ArticleData.serializer(), file.readText())
    }.getOrDefault(ArticleData())

    fun write(data: ArticleData) {
        file.writeText(SpJson.encodeToString(ArticleData.serializer(), data))
    }
}
