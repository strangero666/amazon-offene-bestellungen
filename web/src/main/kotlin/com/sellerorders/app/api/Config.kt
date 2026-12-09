package com.sellerorders.app.api

/** Amazon-Regionen mit ihren SP-API-Endpunkten. */
enum class Region(val label: String, val host: String) {
    EU("Europa (inkl. DE, UK, FR, IT, ES, NL, PL, SE, BE, TR)", "sellingpartnerapi-eu.amazon.com"),
    NA("Nordamerika (US, CA, MX, BR)", "sellingpartnerapi-na.amazon.com"),
    FE("Fernost (JP, AU, SG)", "sellingpartnerapi-fe.amazon.com"),
}

/** Bekannte Marktplätze; die ID wird in der API verwendet. */
enum class Marketplace(val id: String, val label: String, val region: Region, val sellerCentral: String) {
    DE("A1PA6795UKMFR9", "Deutschland (amazon.de)", Region.EU, "sellercentral.amazon.de"),
    AT_DE("A1PA6795UKMFR9", "Österreich (über amazon.de)", Region.EU, "sellercentral.amazon.de"),
    FR("A13V1IB3VIYZZH", "Frankreich (amazon.fr)", Region.EU, "sellercentral.amazon.fr"),
    IT("APJ6JRA9NG5V4", "Italien (amazon.it)", Region.EU, "sellercentral.amazon.it"),
    ES("A1RKKUPIHCS9HS", "Spanien (amazon.es)", Region.EU, "sellercentral.amazon.es"),
    UK("A1F83G8C2ARO7P", "Großbritannien (amazon.co.uk)", Region.EU, "sellercentral.amazon.co.uk"),
    NL("A1805IZSGTT6HS", "Niederlande (amazon.nl)", Region.EU, "sellercentral.amazon.nl"),
    PL("A1C3SOZRARQ6R3", "Polen (amazon.pl)", Region.EU, "sellercentral.amazon.pl"),
    SE("A2NODRKZP88ZB9", "Schweden (amazon.se)", Region.EU, "sellercentral.amazon.se"),
    BE("AMEN7PMS3EDWL", "Belgien (amazon.com.be)", Region.EU, "sellercentral.amazon.com.be"),
    US("ATVPDKIKX0DER", "USA (amazon.com)", Region.NA, "sellercentral.amazon.com");

    companion object {
        /** Liefert den passenden Seller-Central-Host für eine Marktplatz-ID. */
        fun sellerCentralFor(marketplaceId: String?): String =
            entries.firstOrNull { it.id == marketplaceId }?.sellerCentral ?: "sellercentral.amazon.de"

        fun distinctById(): List<Marketplace> = entries.filter { it != AT_DE }
    }
}

data class SpApiConfig(
    val clientId: String,
    val clientSecret: String,
    val refreshToken: String,
    val region: Region,
    val marketplaceIds: List<String>,
    /** Wie viele Tage zurück nach offenen Bestellungen gesucht wird. */
    val daysBack: Int = 30,
    /** Nur selbst versendete Bestellungen (FBM / MERCHANT). */
    val onlyMerchantFulfilled: Boolean = true,
    /** Auch noch nicht bezahlte ("Pending") Bestellungen zeigen. */
    val includePending: Boolean = true,
    /** Käufer- und Adressdaten anfordern (benötigt die Rolle "Direct-to-Consumer Shipping"). */
    val requestPii: Boolean = true,
) {
    val isComplete: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank() &&
            refreshToken.isNotBlank() && marketplaceIds.isNotEmpty()
}
