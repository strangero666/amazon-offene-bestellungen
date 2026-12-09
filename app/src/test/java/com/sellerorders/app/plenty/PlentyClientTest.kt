package com.sellerorders.app.plenty

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test

class PlentyClientTest {
    private val orderJson = """
        {"id":4711,"statusId":2.1,"referrerId":4.01,
         "addressRelations":[{"typeId":1,"addressId":10},{"typeId":2,"addressId":11}],
         "addresses":[{"id":10,"name2":"Erika","name3":"M","address1":"Rechnungsweg","address2":"1","postalCode":"10115","town":"Berlin","countryId":1},
                      {"id":11,"name2":"Erika","name3":"M","address1":"Packstation 123","postalCode":"10115","town":"Berlin","countryId":1,
                       "options":[{"id":99,"typeId":6,"value":"12345678"}]}],
         "properties":[{"typeId":7,"value":"302-1111111-2222222"},{"typeId":3,"value":4}]}
    """.trimIndent()

    @Test
    fun loginFindUpdateAndSetStatus() = runTest {
        val server = MockWebServer()
        val seen = mutableListOf<RecordedRequest>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val p = request.path!!
                return when {
                    p == "/rest/login" -> MockResponse().setBody("""{"token_type":"Bearer","expires_in":86400,"access_token":"TOK"}""")
                    p.startsWith("/rest/orders?externalOrderId=") ->
                        MockResponse().setBody("""{"page":1,"isLastPage":true,"entries":[$orderJson]}""")
                    p.startsWith("/rest/orders?statusFrom=") ->
                        MockResponse().setBody("""{"page":1,"isLastPage":true,"entries":[$orderJson]}""")
                    p == "/rest/orders/4711/delivery_orders" -> MockResponse().setBody("""{"id":4711,"typeId":2}""")
                    p.startsWith("/rest/orders/4711") -> MockResponse().setBody("{}")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = PlentyClient(PlentyConfig(server.url("/").toString().removeSuffix("/").replace("http://", "http://") + "/rest/", "api", "pw"))
            val order = client.findByExternalOrderId("302-1111111-2222222")!!
            assertEquals(4711, order.id)
            assertTrue(order.hasStatus(2.0))
            assertFalse(order.hasStatus(5.0))
            assertEquals("302-1111111-2222222", order.externalOrderId)
            assertEquals(11, order.deliveryAddressId)
            assertEquals("12345678", order.deliveryAddress?.postNumber)

            val find = seen.first { it.path!!.startsWith("/rest/orders?externalOrderId") }
            assertEquals("Bearer TOK", find.getHeader("Authorization"))
            assertEquals("addresses", find.requestUrl!!.queryParameter("with[]"))

            assertEquals(1, client.ordersWithStatus(2.0).size)
            val byStatus = seen.first { it.path!!.startsWith("/rest/orders?statusFrom") }.requestUrl!!
            assertEquals("2", byStatus.queryParameter("statusFrom"))
            assertEquals("2.99", byStatus.queryParameter("statusTo"))

            val fixed = DhlAddressFixer.suggest(order.deliveryAddress!!).address
            client.updateDeliveryAddress(order.id, order.deliveryAddressId!!, fixed)
            val put = seen.first { it.path == "/rest/orders/4711/addresses/11/2" }
            assertEquals("PUT", put.method)
            val body = put.body.readUtf8()
            assertTrue(body, body.contains("\"address1\":\"PACKSTATION\""))
            assertTrue(body, body.contains("\"address2\":\"123\""))
            assertTrue(body, body.contains("{\"id\":99,\"typeId\":6,\"value\":\"12345678\"}"))
            assertTrue(body, body.contains("\"isPackstation\":true"))

            assertEquals(4711, client.createDeliveryOrder(order.id, mapOf(1 to 4, 2 to 0, 3 to 1)))
            val split = seen.first { it.path == "/rest/orders/4711/delivery_orders" }
            assertEquals("""{"quantities":[{"orderItemId":1,"quantity":4},{"orderItemId":3,"quantity":1}]}""", split.body.readUtf8())

            client.setStatus(order.id, 5.0)
            client.setStatus(order.id, 8.1)
            val statusBodies = seen.filter { it.path == "/rest/orders/4711" && it.method == "PUT" }.map { it.body.readUtf8() }
            assertEquals(listOf("""{"statusId":5}""", """{"statusId":8.1}"""), statusBodies)
            assertEquals(1, seen.count { it.path == "/rest/login" })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun normalizesBaseUrl() {
        assertEquals("https://p123.my.plentysystems.com", PlentyConfig("p123.my.plentysystems.com/rest/").normalizedBaseUrl)
        assertEquals("https://p123.my.plentysystems.com", PlentyConfig("https://p123.my.plentysystems.com").normalizedBaseUrl)
    }
}

class PlentyArticleParsingTest {
    private fun parse(json: String) = PlentyClient.parseArticle(com.sellerorders.app.api.SpJson.parseToJsonElement(json))

    @org.junit.Test
    fun parsesPimEntry() {
        val a = parse("""{"id":5,"base":{"id":5,"itemId":2,"number":"FL-1","name":"","isActive":true,
            "stock":[{"warehouseId":1,"stockNet":4},{"warehouseId":2,"stockNet":3.5}],
            "texts":[{"lang":"en","name":"Bottle"},{"lang":"de","name":"Flasche"}]}}""")!!
        org.junit.Assert.assertEquals(5, a.variationId)
        org.junit.Assert.assertEquals("Flasche", a.name)
        org.junit.Assert.assertEquals(7.5, a.stockNet, 0.001)
    }

    @org.junit.Test
    fun parsesClassicEntryAndSkipsInactive() {
        val a = parse("""{"id":9,"itemId":3,"number":"X","name":"Deckel","isActive":true,"stock":[{"netStock":2}]}""")!!
        org.junit.Assert.assertEquals("Deckel", a.name)
        org.junit.Assert.assertEquals(2.0, a.stockNet, 0.001)
        org.junit.Assert.assertNull(parse("""{"id":1,"isActive":false}"""))
    }
}
