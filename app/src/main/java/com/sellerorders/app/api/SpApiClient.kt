package com.sellerorders.app.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class SpApiException(
    message: String,
    val httpCode: Int? = null,
    val isRateLimited: Boolean = false,
) : Exception(message)

data class FetchResult(
    val orders: List<Order>,
    /** false, wenn Käufer-/Adressdaten nicht freigegeben sind und ohne sie geladen wurde. */
    val piiIncluded: Boolean,
    val warnings: List<String> = emptyList(),
)

val SpJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

/**
 * Minimaler Client für die Amazon Selling Partner API.
 * Seit 2023 braucht die SP-API keine AWS-Signatur mehr: Ein LWA-Access-Token im Header
 * "x-amz-access-token" genügt.
 */
class SpApiClient(
    private val config: SpApiConfig,
    private val http: OkHttpClient = defaultHttpClient(),
    private val lwaTokenUrl: String = LWA_TOKEN_URL,
    private val baseUrl: String = "https://${config.region.host}",
    private val clock: () -> Instant = { Instant.now() },
    private val retryDelaysMs: List<Long> = listOf(2_000, 5_000, 10_000),
) {
    private var accessToken: String? = null
    private var accessTokenExpiry: Instant = Instant.EPOCH

    /** Lädt alle offenen Bestellungen (alle Seiten). */
    suspend fun fetchOpenOrders(): FetchResult = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        if (config.requestPii) {
            try {
                val orders = searchAllPages(withPii = true)
                if (orders.isNotEmpty() && orders.all { it.recipient?.deliveryAddress?.addressLine1 == null }) {
                    warnings += "Amazon liefert keine Lieferadressen. Für Adressdaten braucht deine App " +
                        "die Rolle „Direct-to-Consumer Shipping (Restricted)“."
                }
                return@withContext FetchResult(orders, piiIncluded = true, warnings = warnings)
            } catch (e: SpApiException) {
                // 403 = Rolle "Direct-to-Consumer Shipping" fehlt -> ohne Käuferdaten erneut versuchen.
                if (e.httpCode != 403) throw e
                warnings += "Käufer- und Adressdaten sind für deine App nicht freigegeben " +
                    "(Rolle „Direct-to-Consumer Shipping“ fehlt). Es werden Bestellungen ohne diese Daten angezeigt."
            }
        }
        FetchResult(searchAllPages(withPii = false), piiIncluded = false, warnings = warnings)
    }

    /** Lädt eine einzelne Bestellung mit allen Positionen. */
    suspend fun getOrder(orderId: String, withPii: Boolean): Order = withContext(Dispatchers.IO) {
        val url = "$baseUrl/orders/2026-01-01/orders/$orderId".toHttpUrl().newBuilder()
            .addQueryParameter("includedData", includedData(withPii))
            .build()
        val body = getJson(url)
        val element = SpJson.parseToJsonElement(body).jsonObject
        val orderJson = (element["order"] as? JsonObject) ?: element
        SpJson.decodeFromJsonElement(Order.serializer(), orderJson)
    }

    /**
     * Bestätigt eine vom Käufer angefragte Stornierung bei Amazon über den Feed
     * POST_ORDER_ACKNOWLEDGEMENT_DATA (Grund „BuyerCanceled“). Liefert die Feed-ID.
     * Amazon verarbeitet den Feed asynchron (meist Minuten, bis zu einigen Stunden).
     */
    suspend fun submitBuyerCancellation(sellerId: String, order: Order): String = withContext(Dispatchers.IO) {
        require(sellerId.isNotBlank()) { "Händler-ID (Seller ID) fehlt in den Einstellungen." }
        val itemIds = order.orderItems.mapNotNull { it.orderItemId }
        if (itemIds.isEmpty()) throw SpApiException("Die Bestellung hat keine Positionen – bitte Liste neu laden.")
        val xml = CancelFeedXml.buyerCanceled(sellerId, order.orderId, itemIds)
        val contentType = "text/xml; charset=UTF-8"

        val doc = SpJson.decodeFromString(
            CreateFeedDocumentResponse.serializer(),
            sendJson("POST", "/feeds/2021-06-30/documents", """{"contentType":"$contentType"}"""),
        )
        // Hochladen an die vorab signierte URL (ohne Amazon-Token).
        val upload = Request.Builder().url(doc.url)
            .put(xml.toByteArray(Charsets.UTF_8).toRequestBody(contentType.toMediaType()))
            .build()
        val (code, body) = execute(upload)
        if (code !in 200..299) throw SpApiException("Hochladen des Storno-Feeds fehlgeschlagen ($code): ${body.take(200)}", code)

        val marketplace = order.salesChannel?.marketplaceId ?: config.marketplaceIds.first()
        val feedBody = """{"feedType":"POST_ORDER_ACKNOWLEDGEMENT_DATA","marketplaceIds":["$marketplace"],"inputFeedDocumentId":"${doc.feedDocumentId}"}"""
        SpJson.decodeFromString(CreateFeedResponse.serializer(), sendJson("POST", "/feeds/2021-06-30/feeds", feedBody)).feedId
    }

    suspend fun getFeedStatus(feedId: String): FeedStatus = withContext(Dispatchers.IO) {
        SpJson.decodeFromString(FeedStatus.serializer(), getJson("$baseUrl/feeds/2021-06-30/feeds/$feedId".toHttpUrl()))
    }

    /** Lädt den Verarbeitungsbericht eines Feeds (Text/XML). */
    suspend fun getFeedResult(resultFeedDocumentId: String): String = withContext(Dispatchers.IO) {
        val doc = SpJson.decodeFromString(
            FeedDocument.serializer(),
            getJson("$baseUrl/feeds/2021-06-30/documents/$resultFeedDocumentId".toHttpUrl()),
        )
        val response = http.newCall(Request.Builder().url(doc.url).get().build()).execute()
        response.use { r ->
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (doc.compressionAlgorithm.equals("GZIP", ignoreCase = true)) {
                java.util.zip.GZIPInputStream(bytes.inputStream()).bufferedReader().readText()
            } else {
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    private suspend fun sendJson(method: String, path: String, json: String): String {
        var attempt = 0
        while (true) {
            val request = Request.Builder()
                .url("$baseUrl$path")
                .header("x-amz-access-token", accessToken())
                .header("Accept", "application/json")
                .method(method, json.toRequestBody("application/json".toMediaType()))
                .build()
            val (code, body) = execute(request)
            if (code in 200..299) return body
            if (code == 429 && attempt < retryDelaysMs.size) {
                delay(retryDelaysMs[attempt++])
                continue
            }
            throw SpApiException(describeError(code, body), code, isRateLimited = code == 429)
        }
    }

    private fun includedData(withPii: Boolean): String {
        val parts = mutableListOf("FULFILLMENT", "PROCEEDS", "CANCELLATION")
        if (withPii) parts += listOf("BUYER", "RECIPIENT")
        return parts.joinToString(",")
    }

    private suspend fun searchAllPages(withPii: Boolean): List<Order> {
        val statuses = mutableListOf("UNSHIPPED", "PARTIALLY_SHIPPED")
        if (config.includePending) statuses += "PENDING"
        // createdAfter muss in der Vergangenheit liegen; Amazon verlangt ISO-8601.
        val createdAfter = clock().minus(config.daysBack.toLong(), ChronoUnit.DAYS)
            .truncatedTo(ChronoUnit.SECONDS)

        val result = mutableListOf<Order>()
        var nextToken: String? = null
        var pages = 0
        do {
            val builder = "$baseUrl/orders/2026-01-01/orders".toHttpUrl().newBuilder()
                .addQueryParameter("marketplaceIds", config.marketplaceIds.joinToString(","))
                .addQueryParameter("createdAfter", createdAfter.toString())
                .addQueryParameter("fulfillmentStatuses", statuses.joinToString(","))
                .addQueryParameter("includedData", includedData(withPii))
                .addQueryParameter("maxResultsPerPage", "100")
            if (config.onlyMerchantFulfilled) builder.addQueryParameter("fulfilledBy", "MERCHANT")
            if (nextToken != null) builder.addQueryParameter("paginationToken", nextToken)

            val response = SpJson.decodeFromString(SearchOrdersResponse.serializer(), getJson(builder.build()))
            result += response.orders
            nextToken = response.pagination?.nextToken?.takeIf { it.isNotBlank() }
            pages++
        } while (nextToken != null && pages < MAX_PAGES)
        return result.distinctBy { it.orderId }
    }

    private suspend fun getJson(url: HttpUrl): String {
        var attempt = 0
        while (true) {
            val request = Request.Builder()
                .url(url)
                .header("x-amz-access-token", accessToken())
                .header("Accept", "application/json")
                .header("User-Agent", "OffeneBestellungen/1.0 (Language=Kotlin; Platform=Android)")
                .get()
                .build()
            val (code, body) = execute(request)
            if (code in 200..299) return body
            if (code == 429 && attempt < retryDelaysMs.size) {
                delay(retryDelaysMs[attempt++])
                continue
            }
            if (code == 401 || code == 403) accessToken = null
            throw SpApiException(describeError(code, body), code, isRateLimited = code == 429)
        }
    }

    private fun accessToken(): String {
        val cached = accessToken
        if (cached != null && clock().isBefore(accessTokenExpiry)) return cached

        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", config.refreshToken.trim())
            .add("client_id", config.clientId.trim())
            .add("client_secret", config.clientSecret.trim())
            .build()
        val request = Request.Builder().url(lwaTokenUrl).post(form).build()
        val (code, body) = execute(request)
        val token = runCatching { SpJson.decodeFromString(LwaTokenResponse.serializer(), body) }.getOrNull()
        if (code !in 200..299 || token?.access_token.isNullOrBlank()) {
            val reason = token?.error_description ?: token?.error ?: "HTTP $code"
            throw SpApiException(
                "Anmeldung bei Amazon fehlgeschlagen: $reason. " +
                    "Bitte Client-ID, Client-Secret und Refresh-Token in den Einstellungen prüfen.",
                code,
            )
        }
        accessToken = token!!.access_token
        // 60 Sekunden Puffer vor Ablauf.
        accessTokenExpiry = clock().plusSeconds((token.expires_in ?: 3600L) - 60)
        return token.access_token!!
    }

    private fun execute(request: Request): Pair<Int, String> = try {
        http.newCall(request).execute().use { it.code to (it.body?.string() ?: "") }
    } catch (e: IOException) {
        throw SpApiException("Keine Verbindung zu Amazon: ${e.message ?: e.javaClass.simpleName}")
    }

    private fun describeError(code: Int, body: String): String {
        val apiErrors = runCatching { SpJson.decodeFromString(ApiErrorResponse.serializer(), body).errors }
            .getOrDefault(emptyList())
        val detail = apiErrors.joinToString("; ") { listOfNotNull(it.code, it.message).joinToString(": ") }
            .ifBlank { body.take(300) }
        val hint = when (code) {
            400 -> "Ungültige Anfrage."
            401, 403 -> "Kein Zugriff. Prüfe, ob die App im Seller Central autorisiert ist und die Rolle „Bestellungen“ (Inventory and Order Tracking) hat."
            404 -> "Nicht gefunden. Stimmt die Region zum Marktplatz?"
            429 -> "Amazon begrenzt die Anzahl der Abrufe. Bitte in ein paar Minuten erneut versuchen."
            in 500..599 -> "Amazon-Server antwortet gerade nicht."
            else -> "Fehler $code."
        }
        return "$hint ($code: $detail)"
    }

    companion object {
        const val LWA_TOKEN_URL = "https://api.amazon.com/auth/o2/token"
        private const val MAX_PAGES = 20

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
