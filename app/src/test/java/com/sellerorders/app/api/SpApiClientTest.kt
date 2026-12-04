package com.sellerorders.app.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Instant

class SpApiClientTest {
    private lateinit var server: MockWebServer
    private val requests = mutableListOf<RecordedRequest>()

    private val page1 = """
        {"orders":[{"orderId":"302-1","createdTime":"2026-12-01T10:00:00Z",
          "salesChannel":{"channelName":"AMAZON","marketplaceId":"A1PA6795UKMFR9","marketplaceName":"Amazon.de"},
          "buyer":{"buyerName":"Erika"},
          "recipient":{"deliveryAddress":{"name":"Erika","addressLine1":"Str. 1","postalCode":"10115","city":"Berlin","countryCode":"DE"}},
          "proceeds":{"grandTotal":{"amount":"39.98","currencyCode":"EUR"}},
          "fulfillment":{"fulfillmentStatus":"UNSHIPPED","fulfilledBy":"MERCHANT","fulfillmentServiceLevel":"STANDARD",
             "shipByWindow":{"earliestDateTime":"2026-12-01T00:00:00Z","latestDateTime":"2026-12-03T23:59:59Z"}},
          "orderItems":[{"orderItemId":"1","quantityOrdered":2,"programs":["X"],
             "product":{"asin":"B0","title":"Flasche","sellerSku":"FL","price":{"unitPrice":{"amount":"19.99","currencyCode":"EUR"}}},
             "cancellation":{"cancellationRequest":{"requester":"BUYER","cancelReason":"NO_LONGER_NEEDED"}}}],
          "unknownField":{"a":1}}],
         "pagination":{"nextToken":"TOKEN2"}}
    """.trimIndent()

    private val page2 = """
        {"orders":[{"orderId":"302-2","createdTime":"2026-12-02T10:00:00Z",
          "fulfillment":{"fulfillmentStatus":"PARTIALLY_SHIPPED","shipByWindow":{"latestDateTime":"2026-12-02T23:59:59Z"}},
          "orderItems":[]}]}
    """.trimIndent()

    private var ordersCalls = 0
    private var piiForbidden = false

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.path ?: ""
                return when {
                    path.startsWith("/auth/o2/token") ->
                        MockResponse().setBody("""{"access_token":"Atza|abc","expires_in":3600}""")
                    path.startsWith("/orders/2026-01-01/orders?") -> {
                        val url = request.requestUrl!!
                        if (piiForbidden && url.queryParameter("includedData")!!.contains("BUYER")) {
                            return MockResponse().setResponseCode(403)
                                .setBody("""{"errors":[{"code":"Unauthorized","message":"Access denied"}]}""")
                        }
                        ordersCalls++
                        if (url.queryParameter("paginationToken") == "TOKEN2") MockResponse().setBody(page2)
                        else MockResponse().setBody(page1)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun client() = SpApiClient(
        SpApiConfig("id", "secret", "Atzr|refresh", Region.EU, listOf("A1PA6795UKMFR9")),
        lwaTokenUrl = server.url("/auth/o2/token").toString(),
        baseUrl = server.url("/").toString().trimEnd('/'),
        clock = { Instant.parse("2026-12-04T08:00:00Z") },
        retryDelaysMs = listOf(1),
    )

    @Test
    fun fetchesAllPagesWithCorrectParameters() = runTest {
        val result = client().fetchOpenOrders()
        assertEquals(listOf("302-1", "302-2"), result.orders.map { it.orderId })
        assertTrue(result.piiIncluded)

        val first = requests.first { it.path!!.startsWith("/orders/") }
        assertEquals("Atza|abc", first.getHeader("x-amz-access-token"))
        val url = first.requestUrl!!
        assertEquals("A1PA6795UKMFR9", url.queryParameter("marketplaceIds"))
        assertEquals("UNSHIPPED,PARTIALLY_SHIPPED,PENDING", url.queryParameter("fulfillmentStatuses"))
        assertEquals("MERCHANT", url.queryParameter("fulfilledBy"))
        assertEquals("2026-11-04T08:00:00Z", url.queryParameter("createdAfter"))
        assertEquals("FULFILLMENT,PROCEEDS,CANCELLATION,BUYER,RECIPIENT", url.queryParameter("includedData"))
        // Token wird nur einmal geholt.
        assertEquals(1, requests.count { it.path!!.startsWith("/auth") })

        val o = result.orders.first()
        assertTrue(o.hasCancellationRequest)
        assertEquals(listOf("Käufer: Wird nicht mehr benötigt"), o.cancellationReasons())
        assertEquals("Berlin", o.address?.city)
        assertEquals(2, o.totalQuantity)
        assertEquals("39.98", o.orderItems.first().lineTotal()?.amount)
    }

    @Test
    fun fallsBackWithoutPiiOn403() = runTest {
        piiForbidden = true
        val result = client().fetchOpenOrders()
        assertFalse(result.piiIncluded)
        assertEquals(2, result.orders.size)
        assertTrue(result.warnings.single().contains("Direct-to-Consumer"))
    }

    @Test
    fun sortsCancellationFirstThenByShipBy() = runTest {
        val sorted = client().fetchOpenOrders().orders.sortedByUrgency()
        assertEquals("302-1", sorted.first().orderId)
        val noCancel = sorted.map { it.copy(orderItems = emptyList()) }.sortedByUrgency()
        assertEquals("302-2", noCancel.first().orderId)
    }

    @Test
    fun reportsLoginError() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"The request has an invalid grant parameter"}""")
        }
        val e = runCatching { client().fetchOpenOrders() }.exceptionOrNull()
        assertTrue(e is SpApiException)
        assertTrue(e!!.message!!.contains("invalid grant"))
    }
}
