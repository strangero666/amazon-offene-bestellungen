package com.sellerorders.app.data

import com.sellerorders.app.api.*
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyAddressRelation
import com.sellerorders.app.plenty.PlentyOrder
import com.sellerorders.app.plenty.PlentyOrderProperty
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Beispieldaten, um die App ohne Amazon-Zugang auszuprobieren. */
object DemoData {
    fun orders(now: Instant = Instant.now()): List<Order> {
        fun t(hours: Long) = now.plus(hours, ChronoUnit.HOURS).toString()
        fun eur(v: String) = Money(v, "EUR")
        val channel = SalesChannel("AMAZON", "A1PA6795UKMFR9", "Amazon.de")
        return listOf(
            Order(
                orderId = "302-1234567-7654321",
                createdTime = t(-30),
                salesChannel = channel,
                buyer = Buyer(buyerName = "Erika Mustermann", buyerEmail = "abc123@marketplace.amazon.de"),
                recipient = Recipient(Address(name = "Erika Mustermann", addressLine1 = "Musterstraße 12",
                    postalCode = "10115", city = "Berlin", countryCode = "DE", phone = "+49 30 1234567")),
                proceeds = OrderProceeds(eur("54.98")),
                fulfillment = OrderFulfillment("UNSHIPPED", "MERCHANT", "STANDARD",
                    TimeWindow(t(-24), t(-2)), TimeWindow(t(24), t(72))),
                orderItems = listOf(
                    OrderItem("11111111111111", 2, Product("B0EXAMPLE1", "Edelstahl-Trinkflasche 750 ml, blau",
                        "FL-750-BL", Condition("NEW", "NEW"), ProductPrice(eur("19.99"))),
                        ItemFulfillment(0, 2)),
                    OrderItem("11111111111112", 1, Product("B0EXAMPLE2", "Ersatzdeckel für Trinkflasche",
                        "DK-01", Condition("NEW", "NEW"), ProductPrice(eur("14.99"))),
                        ItemFulfillment(0, 1, Packing(GiftOption("Alles Gute zum Geburtstag!")))),
                ),
            ),
            Order(
                orderId = "028-7777777-1111111",
                createdTime = t(-6),
                salesChannel = channel,
                buyer = Buyer(buyerName = "Max Beispiel"),
                recipient = Recipient(Address(name = "Max Beispiel", companyName = "Beispiel GmbH",
                    addressLine1 = "Hauptstraße 5", postalCode = "80331", city = "München", countryCode = "DE")),
                proceeds = OrderProceeds(eur("129.00")),
                fulfillment = OrderFulfillment("UNSHIPPED", "MERCHANT", "EXPEDITED",
                    TimeWindow(t(-6), t(8)), TimeWindow(t(20), t(30))),
                orderItems = listOf(
                    OrderItem("22222222222221", 1, Product("B0EXAMPLE3", "Bluetooth-Lautsprecher wasserdicht",
                        "BT-SPK-01", Condition("NEW", "NEW"), ProductPrice(eur("129.00"))),
                        ItemFulfillment(0, 1),
                        cancellation = ItemCancellation(CancellationRequest("BUYER", "FOUND_CHEAPER_PRICE"))),
                ),
            ),
            Order(
                orderId = "305-5555555-2222222",
                createdTime = t(-50),
                salesChannel = channel,
                buyer = Buyer(buyerName = "Anna Schmidt"),
                recipient = Recipient(Address(name = "Anna Schmidt", addressLine1 = "Am Markt 1",
                    postalCode = "50667", city = "Köln", countryCode = "DE")),
                proceeds = OrderProceeds(eur("39.97")),
                fulfillment = OrderFulfillment("PARTIALLY_SHIPPED", "MERCHANT", "STANDARD",
                    TimeWindow(t(-48), t(30)), TimeWindow(t(60), t(110))),
                orderItems = listOf(
                    OrderItem("33333333333331", 3, Product("B0EXAMPLE4", "Baumwoll-Einkaufsbeutel 3er Set",
                        "BAG-3", Condition("NEW", "NEW"), ProductPrice(eur("13.32"))),
                        ItemFulfillment(1, 2)),
                ),
            ),
            Order(
                orderId = "306-9999999-3333333",
                createdTime = t(-1),
                salesChannel = channel,
                proceeds = OrderProceeds(eur("9.99")),
                fulfillment = OrderFulfillment("PENDING", "MERCHANT", "STANDARD",
                    TimeWindow(t(24), t(72)), null),
                orderItems = listOf(
                    OrderItem("44444444444441", 1, Product("B0EXAMPLE5", "Kabelbinder wiederverwendbar 50 Stück",
                        "KB-50", Condition("NEW", "NEW"), ProductPrice(eur("9.99")))),
                ),
            ),
            Order(
                orderId = "303-4444444-5555555",
                createdTime = t(-26),
                salesChannel = channel,
                buyer = Buyer(buyerName = "Lena Lang"),
                recipient = Recipient(Address(name = "Lena Lang", addressLine1 = "Seestraße 9",
                    postalCode = "70173", city = "Stuttgart", countryCode = "DE")),
                proceeds = OrderProceeds(eur("24.90")),
                fulfillment = OrderFulfillment("UNSHIPPED", "MERCHANT", "STANDARD",
                    TimeWindow(t(-24), t(10)), TimeWindow(t(30), t(80))),
                orderItems = listOf(
                    OrderItem("55555555555551", 1, Product("B0EXAMPLE6", "Thermobecher 400 ml",
                        "TB-400", Condition("NEW", "NEW"), ProductPrice(eur("24.90"))),
                        ItemFulfillment(0, 1)),
                ),
            ),
        )
    }

    fun messages(now: Instant = Instant.now()): List<BuyerMessage> = listOf(
        BuyerMessage(
            messageId = "<demo-1@marketplace.amazon.de>",
            replyTo = "demo1@marketplace.amazon.de",
            buyerName = "Max Beispiel",
            subject = "Frage zur Bestellung 028-7777777-1111111",
            receivedEpochMs = now.minus(2, ChronoUnit.HOURS).toEpochMilli(),
            text = "Hallo, ich habe den Lautsprecher woanders günstiger gefunden und möchte bitte stornieren. Danke!",
            fullText = "Hallo, ich habe den Lautsprecher woanders günstiger gefunden und möchte bitte stornieren. Danke!",
            orderId = "028-7777777-1111111",
        ),
        BuyerMessage(
            messageId = "<demo-2@marketplace.amazon.de>",
            replyTo = "demo2@marketplace.amazon.de",
            buyerName = "Erika Mustermann",
            subject = "Lieferung an Packstation? (Bestellung: 302-1234567-7654321)",
            receivedEpochMs = now.minus(20, ChronoUnit.HOURS).toEpochMilli(),
            text = "Guten Tag, kann die Lieferung auch an meine Packstation gehen? Viele Grüße",
            fullText = "Guten Tag, kann die Lieferung auch an meine Packstation gehen? Viele Grüße",
            orderId = "302-1234567-7654321",
        ),
    )

    fun plentyArticles(): List<com.sellerorders.app.plenty.PlentyArticle> = listOf(
        com.sellerorders.app.plenty.PlentyArticle(2001, 1, "FL-750-BL", "Edelstahl-Trinkflasche 750 ml, blau", 120.0),
        com.sellerorders.app.plenty.PlentyArticle(2002, 2, "DK-01", "Ersatzdeckel für Trinkflasche", 300.0),
        com.sellerorders.app.plenty.PlentyArticle(2003, 3, "BT-SPK-01", "Bluetooth-Lautsprecher wasserdicht", 15.0),
        com.sellerorders.app.plenty.PlentyArticle(2004, 4, "BAG-3", "Baumwoll-Einkaufsbeutel 3er Set", 80.0),
    )

    fun plentyOrders(): List<PlentyOrder> {
        fun order(id: Int, amazonId: String, status: Double, address: PlentyAddress) = PlentyOrder(
            id = id, statusId = status, referrerId = 4.01,
            addressRelations = listOf(PlentyAddressRelation(1, address.id!!), PlentyAddressRelation(2, address.id)),
            addresses = listOf(address),
            properties = listOf(PlentyOrderProperty(7, JsonPrimitive(amazonId))),
        )
        return listOf(
            order(1001, "302-1234567-7654321", 2.0, PlentyAddress(id = 501, name2 = "Erika", name3 = "Mustermann",
                address1 = "Musterstraße 12", address2 = "", postalCode = "10115", town = "Berlin", countryId = 1)),
            order(1002, "028-7777777-1111111", 5.0, PlentyAddress(id = 502, name1 = "Beispiel GmbH", name2 = "Max",
                name3 = "Beispiel", address1 = "Hauptstraße", address2 = "5", postalCode = "80331", town = "München", countryId = 1)),
            order(1004, "306-9999999-3333333", 4.1, PlentyAddress(id = 504, name2 = "Tom", name3 = "Test",
                address1 = "Gartenweg", address2 = "3", postalCode = "20095", town = "Hamburg", countryId = 1)),
            order(1005, "303-4444444-5555555", 7.0, PlentyAddress(id = 505, name2 = "Lena", name3 = "Lang",
                address1 = "Seestraße", address2 = "9", postalCode = "70173", town = "Stuttgart", countryId = 1)),
            order(1003, "305-5555555-2222222", 2.0, PlentyAddress(id = 503, name2 = "Anna", name3 = "Schmidt",
                address1 = "Packstation 123", address3 = "Postnummer 87654321", postalCode = "50667", town = "Köln", countryId = 1)),
        ).map { o ->
            if (o.id != 1001) o else o.copy(
                orderItems = listOf(
                    com.sellerorders.app.plenty.PlentyOrderItem(9001, 1, 2001, 10.0, "Edelstahl-Trinkflasche 750 ml, blau"),
                    com.sellerorders.app.plenty.PlentyOrderItem(9002, 1, 2002, 3.0, "Ersatzdeckel für Trinkflasche"),
                    com.sellerorders.app.plenty.PlentyOrderItem(9003, 6, null, 1.0, "Versandkosten"),
                ),
            )
        }
    }
}
