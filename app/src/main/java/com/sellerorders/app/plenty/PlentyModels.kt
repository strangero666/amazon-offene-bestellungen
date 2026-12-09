package com.sellerorders.app.plenty

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class PlentyConfig(
    /** z. B. https://p12345.my.plentysystems.com */
    val baseUrl: String = "",
    val username: String = "",
    val password: String = "",
    /** Status für stornierte Aufträge (Standard 8 = Storniert). */
    val cancelStatus: Double = 8.0,
    /** Status, bei dem die Adresse geprüft werden muss (Standard 2). */
    val addressCheckStatus: Double = 2.0,
    /** Status nach erfolgter Adresskorrektur (Standard 5 = Freigabe Versand). */
    val releaseStatus: Double = 5.0,
    /** Warenausgang gebucht (Standard 7): bei Amazon noch nicht als versandt bestätigt. */
    val shippedStatus: Double = 7.0,
    /** Auftrag mit Geschenkkarte (Standard 4.1). */
    val giftCardStatus: Double = 4.1,
) {
    val isComplete: Boolean get() = baseUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    val normalizedBaseUrl: String
        get() {
            var u = baseUrl.trim().trimEnd('/')
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            return u.removeSuffix("/rest")
        }
}

@Serializable
data class PlentyLoginResponse(
    val access_token: String? = null,
    val token_type: String? = null,
    val expires_in: Long? = null,
    // ältere Systeme liefern camelCase
    val accessToken: String? = null,
    val expiresIn: Long? = null,
)

@Serializable
data class PlentyAddressOption(
    val id: Int? = null,
    val typeId: Int,
    val value: String? = null,
)

@Serializable
data class PlentyAddress(
    val id: Int? = null,
    val gender: String? = null,
    val name1: String? = null,
    val name2: String? = null,
    val name3: String? = null,
    val name4: String? = null,
    val address1: String? = null,
    val address2: String? = null,
    val address3: String? = null,
    val address4: String? = null,
    val postalCode: String? = null,
    val town: String? = null,
    val countryId: Int? = null,
    val stateId: Int? = null,
    val isPackstation: Boolean? = null,
    val isPostfiliale: Boolean? = null,
    val options: List<PlentyAddressOption> = emptyList(),
) {
    fun option(typeId: Int): String? = options.firstOrNull { it.typeId == typeId }?.value

    val postNumber: String? get() = option(OPTION_POST_NUMBER)

    companion object {
        const val OPTION_POST_NUMBER = 6
        const val COUNTRY_GERMANY = 1
    }
}

@Serializable
data class PlentyAddressRelation(
    val typeId: Int,
    val addressId: Int,
)

@Serializable
data class PlentyOrderProperty(
    val typeId: Int,
    val value: JsonElement? = null,
) {
    val text: String? get() = (value as? JsonPrimitive)?.contentOrNull
}

@Serializable
data class PlentyOrderItem(
    val id: Int,
    val typeId: Int? = null,
    val itemVariationId: Int? = null,
    val quantity: Double = 0.0,
    val orderItemName: String? = null,
) {
    /** Typ 1–3 = Artikel/Variante (inkl. Set/Bundle); Versandkosten u. a. haben andere Typen. */
    val isArticle: Boolean get() = itemVariationId != null && itemVariationId > 0 && (typeId == null || typeId in 1..3)
}

@Serializable
data class PlentyOrder(
    val id: Int,
    val typeId: Int? = null,
    val hasDeliveryOrders: Boolean? = null,
    val orderItems: List<PlentyOrderItem> = emptyList(),
    val statusId: Double? = null,
    val statusName: String? = null,
    val referrerId: Double? = null,
    val addressRelations: List<PlentyAddressRelation> = emptyList(),
    val addresses: List<PlentyAddress> = emptyList(),
    val properties: List<PlentyOrderProperty> = emptyList(),
) {
    /** Externe Auftragsnummer (Eigenschaft 7) = Amazon-Bestellnummer. */
    val externalOrderId: String? get() = properties.firstOrNull { it.typeId == PROPERTY_EXTERNAL_ORDER_ID }?.text

    val deliveryAddressId: Int?
        get() = addressRelations.firstOrNull { it.typeId == RELATION_DELIVERY }?.addressId
            ?: addressRelations.firstOrNull { it.typeId == RELATION_BILLING }?.addressId

    val deliveryAddress: PlentyAddress? get() = addresses.firstOrNull { it.id == deliveryAddressId }

    /** Exakter Vergleich ohne Unterstatus (z. B. 4.1). */
    fun hasExactStatus(status: Double): Boolean = statusId?.let { Math.abs(it - status) < 0.0001 } == true

    fun hasStatus(status: Double): Boolean {
        val s = statusId ?: return false
        // Status 2 umfasst auch Unterstatus wie 2.1.
        return if (status == Math.floor(status)) s >= status && s < status + 1 else s == status
    }

    companion object {
        const val PROPERTY_EXTERNAL_ORDER_ID = 7
        const val RELATION_BILLING = 1
        const val RELATION_DELIVERY = 2
    }
}

@Serializable
data class PlentyOrderPage(
    val page: Int = 1,
    val isLastPage: Boolean = true,
    val entries: List<PlentyOrder> = emptyList(),
)

@Serializable
data class PlentyArticle(
    val variationId: Int,
    val itemId: Int? = null,
    val number: String? = null,
    val name: String,
    val stockNet: Double = 0.0,
)

class PlentyException(message: String, val httpCode: Int? = null) : Exception(message)

fun formatStatus(status: Double?): String = when {
    status == null -> "–"
    status == Math.floor(status) -> status.toInt().toString()
    else -> status.toString()
}
