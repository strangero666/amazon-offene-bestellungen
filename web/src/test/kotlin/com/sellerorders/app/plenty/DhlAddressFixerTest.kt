package com.sellerorders.app.plenty

import org.junit.Assert.*
import org.junit.Test

class DhlAddressFixerTest {
    private fun addr(
        name1: String? = null, name2: String? = "Erika", name3: String? = "Mustermann",
        a1: String? = null, a2: String? = null, a3: String? = null,
        zip: String? = "10115", town: String? = "Berlin", name4: String? = null,
    ) = PlentyAddress(id = 7, name1 = name1, name2 = name2, name3 = name3, name4 = name4,
        address1 = a1, address2 = a2, address3 = a3, postalCode = zip, town = town, countryId = 1)

    @Test
    fun splitsHouseNumber() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Musterstraße 12a"))
        assertEquals("Musterstraße", s.address.address1)
        assertEquals("12a", s.address.address2)
        assertTrue(s.hasChanges)
        assertTrue(s.warnings.isEmpty())
    }

    @Test
    fun splitsHouseNumberRangeAndComma() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Am Markt, 3 - 5"))
        assertEquals("Am Markt", s.address.address1)
        assertEquals("3-5", s.address.address2)
    }

    @Test
    fun keepsCorrectAddressUnchanged() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Hauptstraße", a2 = "5"))
        assertFalse(s.hasChanges)
        assertTrue(s.warnings.isEmpty())
    }

    @Test
    fun streetInLineTwoCompanyInLineOne() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Beispiel GmbH", a2 = "Industrieweg 7"))
        assertEquals("Industrieweg", s.address.address1)
        assertEquals("7", s.address.address2)
        assertEquals("Beispiel GmbH", s.address.name1)
    }

    @Test
    fun movesExtraFromHouseNumber() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Lindenweg", a2 = "4 Hinterhaus"))
        assertEquals("4", s.address.address2)
        assertEquals("Hinterhaus", s.address.address3)
    }

    @Test
    fun packstationFromFreeText() {
        val s = DhlAddressFixer.suggest(addr(name1 = "Firma X", a1 = "Packstation 123", a3 = "Postnummer 12345678"))
        assertEquals("PACKSTATION", s.address.address1)
        assertEquals("123", s.address.address2)
        assertEquals("12345678", s.address.postNumber)
        assertEquals("", s.address.name1)
        assertEquals("", s.address.address3)
        assertTrue(s.address.isPackstation == true)
        assertTrue(s.warnings.isEmpty())
    }

    @Test
    fun packstationWithoutPostNumberWarns() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Packstation", a2 = "105"))
        assertEquals("105", s.address.address2)
        assertTrue(s.warnings.any { it.contains("Postnummer") })
    }

    @Test
    fun zipInTownAndLeadingZero() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Weg 1", zip = "", town = "01067 Dresden"))
        assertEquals("01067", s.address.postalCode)
        assertEquals("Dresden", s.address.town)
        val s2 = DhlAddressFixer.suggest(addr(a1 = "Weg 1", zip = "1067", town = "Dresden"))
        assertEquals("01067", s2.address.postalCode)
    }

    @Test
    fun missingHouseNumberWarns() {
        val s = DhlAddressFixer.suggest(addr(a1 = "Am Bahnhof"))
        assertTrue(s.warnings.any { it.contains("Hausnummer") })
    }
}
