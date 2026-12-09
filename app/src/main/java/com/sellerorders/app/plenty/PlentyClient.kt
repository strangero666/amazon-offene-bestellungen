package com.sellerorders.app.plenty

import com.sellerorders.app.api.SpJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Minimaler Client für die plentymarkets / plentyONE REST-API. */
class PlentyClient(
    private val config: PlentyConfig,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private var token: String? = null
    private var tokenExpiry = 0L
    private val base get() = config.normalizedBaseUrl

    /** Sucht den Plenty-Auftrag zur Amazon-Bestellnummer (externe Auftragsnummer). */
    suspend fun findByExternalOrderId(amazonOrderId: String): PlentyOrder? = withContext(Dispatchers.IO) {
        val url = "$base/rest/orders".toHttpUrl().newBuilder()
            .addQueryParameter("externalOrderId", amazonOrderId)
            .addQueryParameter("with[]", "addresses")
            .build()
        val page = SpJson.decodeFromString(PlentyOrderPage.serializer(), get(url))
        // Sicherheitshalber prüfen, dass die externe Nummer wirklich passt.
        page.entries.firstOrNull { it.externalOrderId == null || it.externalOrderId == amazonOrderId }
    }

    /** Alle Aufträge mit einem Status (inkl. Unterstatus), z. B. 2 = Warten auf Freischaltung. */
    suspend fun ordersWithStatus(status: Double, maxPages: Int = 5): List<PlentyOrder> = withContext(Dispatchers.IO) {
        val to = if (status == Math.floor(status)) status + 0.99 else status
        val result = mutableListOf<PlentyOrder>()
        var page = 1
        while (page <= maxPages) {
            val url = "$base/rest/orders".toHttpUrl().newBuilder()
                .addQueryParameter("statusFrom", formatStatus(status))
                .addQueryParameter("statusTo", to.toString())
                .addQueryParameter("with[]", "addresses")
                .addQueryParameter("itemsPerPage", "250")
                .addQueryParameter("page", page.toString())
                .build()
            val p = SpJson.decodeFromString(PlentyOrderPage.serializer(), get(url))
            result += p.entries
            if (p.isLastPage || p.entries.isEmpty()) break
            page++
        }
        result
    }

    suspend fun getOrder(orderId: Int): PlentyOrder = withContext(Dispatchers.IO) {
        val url = "$base/rest/orders/$orderId".toHttpUrl().newBuilder()
            .addQueryParameter("with[]", "addresses").build()
        SpJson.decodeFromString(PlentyOrder.serializer(), get(url))
    }

    suspend fun setStatus(orderId: Int, status: Double) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("statusId", if (status == Math.floor(status)) JsonPrimitive(status.toInt()) else JsonPrimitive(status)) }
        send("PUT", "$base/rest/orders/$orderId", body.toString())
    }

    /** Ändert die Lieferadresse eines Auftrags (Beziehungstyp 2 = Lieferadresse). */
    suspend fun updateDeliveryAddress(orderId: Int, addressId: Int, address: PlentyAddress) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("name1", address.name1.orEmpty())
            put("name2", address.name2.orEmpty())
            put("name3", address.name3.orEmpty())
            put("name4", address.name4.orEmpty())
            put("address1", address.address1.orEmpty())
            put("address2", address.address2.orEmpty())
            put("address3", address.address3.orEmpty())
            put("address4", address.address4.orEmpty())
            put("postalCode", address.postalCode.orEmpty())
            put("town", address.town.orEmpty())
            address.countryId?.let { put("countryId", it) }
            address.stateId?.let { put("stateId", it) }
            put("isPackstation", address.isPackstation == true)
            put("isPostfiliale", address.isPostfiliale == true)
            put("options", JsonArray(address.options.map { o ->
                buildJsonObject {
                    o.id?.let { put("id", it) }
                    put("typeId", o.typeId)
                    put("value", o.value.orEmpty())
                }
            }))
        }
        send("PUT", "$base/rest/orders/$orderId/addresses/$addressId/${PlentyOrder.RELATION_DELIVERY}", body.toString())
    }

    /**
     * Legt aus einem Auftrag einen Lieferauftrag mit den angegebenen Mengen an
     * (POST /rest/orders/{orderId}/delivery_orders). Liefert die ID des neuen Lieferauftrags.
     */
    suspend fun createDeliveryOrder(orderId: Int, quantities: Map<Int, Int>): Int? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("quantities", JsonArray(quantities.filterValues { it > 0 }.map { (itemId, qty) ->
                buildJsonObject { put("orderItemId", itemId); put("quantity", qty) }
            }))
        }
        val response = send("POST", "$base/rest/orders/$orderId/delivery_orders", body.toString())
        runCatching { SpJson.decodeFromString(PlentyOrder.serializer(), response).id }.getOrNull()
    }

    /**
     * Alle aktiven Varianten mit Netto-Bestand > 0.
     * Nutzt die PIM-Suche (/rest/pim/variations); falls nicht verfügbar, /rest/items/variations.
     */
    suspend fun activeArticlesWithStock(maxPages: Int = 40): List<PlentyArticle> = withContext(Dispatchers.IO) {
        try {
            pagedArticles(maxPages) { page ->
                "$base/rest/pim/variations".toHttpUrl().newBuilder()
                    .addQueryParameter("isActive", "true")
                    .addQueryParameter("with", "base,base.stock,base.texts")
                    .addQueryParameter("itemsPerPage", "250")
                    .addQueryParameter("page", page.toString()).build()
            }
        } catch (e: PlentyException) {
            if (e.httpCode != 404 && e.httpCode != 400) throw e
            pagedArticles(maxPages) { page ->
                "$base/rest/items/variations".toHttpUrl().newBuilder()
                    .addQueryParameter("isActive", "true")
                    .addQueryParameter("with", "stock")
                    .addQueryParameter("lang", "de")
                    .addQueryParameter("itemsPerPage", "250")
                    .addQueryParameter("page", page.toString()).build()
            }
        }.filter { it.stockNet > 0 }.sortedBy { it.name.lowercase() }
    }

    private fun pagedArticles(maxPages: Int, url: (Int) -> HttpUrl): List<PlentyArticle> {
        val result = mutableListOf<PlentyArticle>()
        var page = 1
        while (page <= maxPages) {
            val root = SpJson.parseToJsonElement(get(url(page))) as? JsonObject ?: break
            val entries = root["entries"] as? JsonArray ?: break
            entries.mapNotNullTo(result) { parseArticle(it) }
            val last = (root["isLastPage"] as? JsonPrimitive)?.booleanOrNull
            if (last != false || entries.isEmpty()) break
            page++
        }
        return result
    }

    companion object Parsing {
        private fun JsonElement?.obj() = this as? JsonObject
        private fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        private fun JsonElement?.num() = (this as? JsonPrimitive)?.doubleOrNull

        /** Liest eine Variante aus PIM- oder klassischer Antwort. */
        fun parseArticle(e: JsonElement): PlentyArticle? {
            val entry = e.obj() ?: return null
            val base = entry["base"].obj() ?: entry
            val id = (base["id"] as? JsonPrimitive)?.intOrNull ?: (entry["id"] as? JsonPrimitive)?.intOrNull ?: return null
            if ((base["isActive"] as? JsonPrimitive)?.booleanOrNull == false) return null
            val stockRows = (base["stock"] as? JsonArray) ?: (entry["stock"] as? JsonArray) ?: JsonArray(emptyList())
            val stock = stockRows.sumOf { row ->
                val r = row.obj()
                (r?.get("stockNet").num() ?: r?.get("netStock").num() ?: 0.0)
            }
            val texts = (base["texts"] as? JsonArray) ?: (entry["texts"] as? JsonArray) ?: JsonArray(emptyList())
            val text = texts.mapNotNull { it.obj() }.let { list ->
                list.firstOrNull { it["lang"].str() == "de" } ?: list.firstOrNull()
            }
            val number = base["number"].str()
            val name = base["name"].str() ?: text?.get("name").str() ?: text?.get("name1").str()
                ?: entry["name"].str() ?: number ?: "Variante $id"
            return PlentyArticle(id, (base["itemId"] as? JsonPrimitive)?.intOrNull, number, name, stock)
        }
    }

    /** Lieferaufträge (Typ 2), die zu einem Auftrag gehören. */
    suspend fun deliveryOrders(parentOrderId: Int): List<PlentyOrder> = withContext(Dispatchers.IO) {
        val url = "$base/rest/orders".toHttpUrl().newBuilder()
            .addQueryParameter("parentOrderId", parentOrderId.toString())
            .addQueryParameter("orderTypes", "2")
            .build()
        SpJson.decodeFromString(PlentyOrderPage.serializer(), get(url)).entries.filter { it.id != parentOrderId }
    }

    private fun login(): String {
        token?.let { if (now() < tokenExpiry) return it }
        val body = buildJsonObject {
            put("username", config.username.trim())
            put("password", config.password)
        }.toString()
        val req = Request.Builder().url("$base/rest/login")
            .header("Accept", "application/json")
            .post(body.toRequestBody(JSON)).build()
        val (code, text) = execute(req)
        val resp = runCatching { SpJson.decodeFromString(PlentyLoginResponse.serializer(), text) }.getOrNull()
        val t = resp?.access_token ?: resp?.accessToken
        if (code !in 200..299 || t.isNullOrBlank()) {
            throw PlentyException(
                when (code) {
                    401, 403 -> "Plentymarkets-Anmeldung abgelehnt. Benutzername/Passwort prüfen (Benutzer braucht REST-API-Rechte)."
                    404 -> "Plentymarkets-Adresse nicht gefunden. Bitte die System-URL prüfen (z. B. https://p12345.my.plentysystems.com)."
                    429 -> "Plentymarkets: zu viele gleichzeitige Anmeldungen. Bitte kurz warten."
                    else -> "Plentymarkets-Anmeldung fehlgeschlagen ($code)."
                },
                code,
            )
        }
        token = t
        tokenExpiry = now() + ((resp?.expires_in ?: resp?.expiresIn ?: 86400L) - 300) * 1000
        return t
    }

    private fun get(url: HttpUrl): String {
        val req = Request.Builder().url(url).header("Authorization", "Bearer ${login()}")
            .header("Accept", "application/json").get().build()
        return checked(execute(req))
    }

    private fun send(method: String, url: String, json: String): String {
        val req = Request.Builder().url(url).header("Authorization", "Bearer ${login()}")
            .header("Accept", "application/json").method(method, json.toRequestBody(JSON)).build()
        return checked(execute(req))
    }

    private fun checked(result: Pair<Int, String>): String {
        val (code, body) = result
        if (code in 200..299) return body
        if (code == 401) token = null
        val msg = runCatching {
            (SpJson.parseToJsonElement(body) as? JsonObject)?.let { o ->
                (o["error"] as? JsonObject)?.get("message")?.toString()?.trim('"') ?: o["message"]?.toString()?.trim('"')
            }
        }.getOrNull() ?: body.take(200)
        throw PlentyException("Plentymarkets-Fehler $code: $msg", code)
    }

    private fun execute(request: Request): Pair<Int, String> = try {
        http.newCall(request).execute().use { it.code to (it.body?.string() ?: "") }
    } catch (e: IOException) {
        throw PlentyException("Keine Verbindung zu Plentymarkets: ${e.message ?: e.javaClass.simpleName}")
    }

    private val JSON = "application/json".toMediaType()
}
