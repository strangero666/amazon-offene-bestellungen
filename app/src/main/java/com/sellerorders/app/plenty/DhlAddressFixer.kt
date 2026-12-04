package com.sellerorders.app.plenty

/**
 * Erzeugt einen Korrekturvorschlag für eine Lieferadresse, damit DHL ein Label erstellen kann.
 * Regeln (DHL Paket DE): Straße und Hausnummer getrennt, Hausnummer max. 10 Zeichen,
 * Namen/Straße max. 50 Zeichen, PLZ in DE 5-stellig, Packstation = „PACKSTATION“ + 3-stellige
 * Nummer + Postnummer (6–10 Ziffern), bei Packstation keine Firma.
 */
object DhlAddressFixer {
    data class Suggestion(
        val address: PlentyAddress,
        /** Was geändert wurde (für die Anzeige). */
        val changes: List<String>,
        /** Probleme, die nicht automatisch lösbar sind. */
        val warnings: List<String>,
    ) {
        val hasChanges: Boolean get() = changes.isNotEmpty()
    }

    private val HOUSE_NO = """\d{1,5}\s*[a-zA-Z]?(?:\s*[-/+]\s*\d{1,5}\s*[a-zA-Z]?)?"""
    private val STREET_THEN_NO = Regex("""^(.*?[^\d\s,].*?)[\s,]+(?:Nr\.?\s*)?($HOUSE_NO)$""", RegexOption.IGNORE_CASE)
    private val NO_THEN_STREET = Regex("""^($HOUSE_NO)[\s,]+(\D.*)$""")
    private val ONLY_NO = Regex("""^(?:Nr\.?\s*)?($HOUSE_NO)$""", RegexOption.IGNORE_CASE)
    private val PACKSTATION = Regex("""pack\s*-?\s*station|paketstation""", RegexOption.IGNORE_CASE)
    private val POSTFILIALE = Regex("""post\s*-?\s*filiale|postfiliale|filiale|postamt|paketshop|postshop""", RegexOption.IGNORE_CASE)
    private val STREETISH = Regex("""(stra(ß|ss)e|str\.|weg|allee|platz|gasse|ring|damm|ufer|chaussee|steig|pfad|markt|hof)\b""", RegexOption.IGNORE_CASE)

    private fun clean(s: String?): String =
        (s ?: "").replace(Regex("""\s+"""), " ").trim().trim(',').trim()

    fun suggest(original: PlentyAddress): Suggestion {
        val changes = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        var name1 = clean(original.name1)
        var name2 = clean(original.name2)
        var name3 = clean(original.name3)
        var name4 = clean(original.name4)
        var a1 = clean(original.address1)
        var a2 = clean(original.address2)
        var a3 = clean(original.address3)
        val a4 = clean(original.address4)
        var zip = clean(original.postalCode)
        var town = clean(original.town)
        var options = original.options
        var isPackstation = original.isPackstation == true
        var isPostfiliale = original.isPostfiliale == true
        val germany = original.countryId == null || original.countryId == PlentyAddress.COUNTRY_GERMANY

        if (listOf(name1 to original.name1, name2 to original.name2, name3 to original.name3, a1 to original.address1,
                a2 to original.address2, a3 to original.address3, zip to original.postalCode, town to original.town)
                .any { (n, o) -> n != (o ?: "") }
        ) changes += "Überflüssige Leerzeichen und Kommas entfernt"

        val allText = listOf(name1, name2, name3, name4, a1, a2, a3, a4).joinToString(" ")
        val packstation = PACKSTATION.containsMatchIn(allText) || a1.equals("PACKSTATION", true)
        val filiale = !packstation && (POSTFILIALE.containsMatchIn("$a1 $a2 $a3") || a1.equals("POSTFILIALE", true))

        if (packstation || filiale) {
            val label = if (packstation) "PACKSTATION" else "POSTFILIALE"
            // Nummern aus Adressfeldern (und notfalls Namensfeldern) sammeln.
            val numbers = Regex("""\d+""").findAll(listOf(a1, a2, a3, a4, name4, name1).joinToString(" "))
                .map { it.value }.toList()
            val existingPost = original.postNumber?.filter(Char::isDigit)
            val postNumber = existingPost?.takeIf { it.length in 6..10 }
                ?: numbers.firstOrNull { it.length in 6..10 }
            val stationNo = numbers.firstOrNull { it.length == 3 }
            if (a1 != label) changes += "„$label“ in Straße eingetragen"
            a1 = label
            if (stationNo != null) {
                if (a2 != stationNo) changes += "${if (packstation) "Packstation" else "Filial"}-Nummer $stationNo als Hausnummer eingetragen"
                a2 = stationNo
            } else {
                warnings += "${if (packstation) "Packstation" else "Filial"}-Nummer (3-stellig) nicht gefunden – bitte ergänzen."
            }
            if (postNumber != null) {
                if (original.postNumber != postNumber) changes += "Postnummer $postNumber übernommen"
                options = options.filter { it.typeId != PlentyAddress.OPTION_POST_NUMBER } +
                    PlentyAddressOption(
                        id = original.options.firstOrNull { it.typeId == PlentyAddress.OPTION_POST_NUMBER }?.id,
                        typeId = PlentyAddress.OPTION_POST_NUMBER, value = postNumber,
                    )
            } else {
                warnings += "Postnummer (6–10 Ziffern) fehlt – DHL liefert ohne Postnummer nicht an die $label. Bitte beim Käufer nachfragen."
            }
            // Nummern und Stichworte aus den übrigen Feldern entfernen.
            val strip = { s: String ->
                clean(s.replace(PACKSTATION, "").replace(POSTFILIALE, "")
                    .replace(Regex("""(?i)post\s*-?\s*(nummer|nr\.?|no\.?)|kunden\s*-?\s*(nummer|nr\.?)|nr\.?|:"""), "")
                    .let { t -> numbers.sortedByDescending { it.length }.fold(t) { acc, n -> acc.replace(n, "") } })
            }
            if (a3.isNotEmpty()) { val n = strip(a3); if (n != a3) { a3 = n; changes += "Zusatzfeld bereinigt" } }
            if (name4.isNotEmpty()) { val n = strip(name4); if (n != name4) { name4 = n; changes += "c/o-Feld bereinigt" } }
            if (name1.isNotEmpty()) {
                val n = strip(name1)
                if (n.isNotEmpty() && name2.isEmpty() && name3.isEmpty()) {
                    name3 = n; changes += "Name aus Firmenfeld in Nachname verschoben"
                } else if (n.isNotEmpty()) {
                    changes += "Firma „$n“ entfernt (bei $label nicht erlaubt)"
                }
                name1 = ""
            }
            isPackstation = packstation
            isPostfiliale = filiale
            if (!germany) warnings += "$label gibt es nur in Deutschland – bitte Land prüfen."
        } else {
            // Normale Hausadresse: Straße und Hausnummer trennen.
            if (a1.isEmpty() && a2.isNotEmpty() && !ONLY_NO.matches(a2)) {
                a1 = a2; a2 = ""; changes += "Straße aus Hausnummernfeld übernommen"
            }
            // Amazon: Zeile 1 = Firma/Zusatz, Zeile 2 = Straße
            if (a1.isNotEmpty() && !a1.any(Char::isDigit) && !STREETISH.containsMatchIn(a1) &&
                a2.isNotEmpty() && STREET_THEN_NO.matches(a2)
            ) {
                val extra = a1
                a1 = a2; a2 = ""
                if (name1.isEmpty() && name2.isNotEmpty()) {
                    name1 = extra; changes += "„$extra“ als Firma eingetragen, Straße aus Zeile 2 übernommen"
                } else {
                    a3 = clean(listOf(extra, a3).filter { it.isNotEmpty() }.joinToString(", "))
                    changes += "„$extra“ in Adresszusatz verschoben, Straße aus Zeile 2 übernommen"
                }
            }
            if (a2.isEmpty()) {
                val m = STREET_THEN_NO.find(a1)
                val m2 = NO_THEN_STREET.find(a1)
                when {
                    m != null -> {
                        a1 = clean(m.groupValues[1]); a2 = m.groupValues[2].replace(" ", "")
                        changes += "Hausnummer „$a2“ von der Straße getrennt"
                    }
                    m2 != null && germany -> {
                        a2 = m2.groupValues[1].replace(" ", ""); a1 = clean(m2.groupValues[2])
                        changes += "Hausnummer „$a2“ von der Straße getrennt"
                    }
                    ONLY_NO.matches(a3) -> {
                        a2 = a3; a3 = ""; changes += "Hausnummer aus Adresszusatz übernommen"
                    }
                    else -> warnings += "Keine Hausnummer gefunden – bitte prüfen."
                }
            } else if (!ONLY_NO.matches(a2) && germany) {
                // Hausnummernfeld enthält mehr als die Nummer, z. B. „12 Hinterhaus“
                val m = Regex("""^($HOUSE_NO)[\s,]+(.+)$""").find(a2)
                if (m != null) {
                    a2 = m.groupValues[1].replace(" ", "")
                    a3 = clean(listOf(m.groupValues[2], a3).filter { it.isNotEmpty() }.joinToString(", "))
                    changes += "Zusatz aus Hausnummer in Adresszusatz verschoben"
                } else {
                    warnings += "Hausnummer „$a2“ sieht ungewöhnlich aus – bitte prüfen."
                }
            }
            if (a2.length > 10) warnings += "Hausnummer ist länger als 10 Zeichen."
            if (a1.length > 50) warnings += "Straße ist länger als 50 Zeichen."
            if (Regex("""(?i)\bstr\b(?!\.)""").containsMatchIn(a1)) {
                a1 = a1.replace(Regex("""(?i)\bstr\b(?!\.)"""), "str."); changes += "„str“ zu „str.“ ergänzt"
            }
        }

        // PLZ
        if (germany) {
            val digits = zip.filter(Char::isDigit)
            if (digits != zip && digits.length == 5) { zip = digits; changes += "PLZ bereinigt" }
            if (zip.length == 4 && zip.all(Char::isDigit)) { zip = "0$zip"; changes += "Führende 0 in PLZ ergänzt" }
            if (!(zip.length == 5 && zip.all(Char::isDigit))) warnings += "PLZ „$zip“ ist keine gültige deutsche PLZ."
            // PLZ im Ort, z. B. „10115 Berlin“
            val zm = Regex("""^(\d{5})\s+(.+)$""").find(town)
            if (zm != null) {
                if (zip.isEmpty() || zip == zm.groupValues[1]) { zip = zm.groupValues[1] }
                town = zm.groupValues[2]; changes += "PLZ aus Ortsfeld entfernt"
            }
        }
        if (town.isEmpty()) warnings += "Ort fehlt."
        if (town.length > 40) warnings += "Ort ist länger als 40 Zeichen."
        if (name1.isEmpty() && name2.isEmpty() && name3.isEmpty()) warnings += "Empfängername fehlt."
        listOf(name1, name2, name3).forEach { if (it.length > 50) warnings += "Name „${it.take(20)}…“ ist länger als 50 Zeichen." }

        val fixed = original.copy(
            name1 = name1, name2 = name2, name3 = name3, name4 = name4,
            address1 = a1, address2 = a2, address3 = a3, address4 = a4,
            postalCode = zip, town = town, options = options,
            isPackstation = isPackstation, isPostfiliale = isPostfiliale,
        )
        return Suggestion(fixed, changes.distinct(), warnings.distinct())
    }
}
