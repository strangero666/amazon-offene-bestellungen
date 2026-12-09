package com.sellerorders.app.data

import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiConfig
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.MailConfig
import com.sellerorders.app.mail.SentReply
import com.sellerorders.app.plenty.PlentyArticle
import com.sellerorders.app.plenty.PlentyConfig
import com.sellerorders.app.plenty.PlentyOrder
import kotlinx.serialization.Serializable

/*
 * Plattformunabhängige Datenklassen: werden von der Android-App und von der Website (Ordner web/) genutzt.
 */

data class AppSettings(
    val api: SpApiConfig,
    val demoMode: Boolean,
    val mail: MailConfig = MailConfig(),
    val plenty: PlentyConfig = PlentyConfig(),
    /** Amazon Händler-ID (Merchant Token), nötig für Storno-Feeds. */
    val sellerId: String = "",
)

@Serializable
data class CachedOrders(
    val fetchedAtEpochMs: Long,
    val orders: List<Order>,
    val piiIncluded: Boolean,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class CachedMessages(
    val fetchedAtEpochMs: Long = 0,
    val messages: List<BuyerMessage> = emptyList(),
    /** Aus der App gesendete Antworten (bleiben auch nach neuem Abruf erhalten). */
    val replies: List<SentReply> = emptyList(),
)

@Serializable
data class ArticleData(
    val fetchedAtEpochMs: Long = 0,
    val articles: List<PlentyArticle> = emptyList(),
    /** Max. Stück pro Paket je Varianten-ID (nur auf diesem Gerät gespeichert). */
    val maxPerPackage: Map<Int, Int> = emptyMap(),
)

@Serializable
data class CancelRecord(
    val amazonOrderId: String,
    val submittedAtEpochMs: Long,
    val plentyOrderId: Int? = null,
    val plentyStatusSet: Boolean = false,
    val plentyError: String? = null,
    val amazonFeedId: String? = null,
    val amazonFeedStatus: String? = null,
    val amazonError: String? = null,
)

@Serializable
data class AddressFixRecord(
    val amazonOrderId: String,
    val plentyOrderId: Int,
    val acceptedAtEpochMs: Long,
    val attempt: Int = 1,
)

@Serializable
data class SplitRecord(
    val amazonOrderId: String,
    val plentyOrderId: Int,
    val doneAtEpochMs: Long,
    val deliveryOrderIds: List<Int?> = emptyList(),
    val plannedPackages: Int = 0,
    val error: String? = null,
)

@Serializable
data class PlentyState(
    val fetchedAtEpochMs: Long = 0,
    /** Plenty-Aufträge nach Amazon-Bestellnummer. */
    val orders: Map<String, PlentyOrder> = emptyMap(),
    /** Amazon-Bestellnummern, deren Plenty-Auftrag beim letzten Abruf im Prüfstatus (2) war. */
    val inCheckStatus: Set<String> = emptySet(),
    val addressFixes: Map<String, AddressFixRecord> = emptyMap(),
    val cancellations: Map<String, CancelRecord> = emptyMap(),
    val splits: Map<String, SplitRecord> = emptyMap(),
    val error: String? = null,
)
