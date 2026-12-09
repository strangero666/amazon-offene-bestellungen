package com.sellerorders.app.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class CancelFeedTest {
    @Test
    fun submitsOrderAcknowledgementFeed() = runTest {
        val server = MockWebServer()
        val seen = mutableListOf<RecordedRequest>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val path = request.path!!
                return when {
                    path.startsWith("/auth") -> MockResponse().setBody("""{"access_token":"Atza|t","expires_in":3600}""")
                    path == "/feeds/2021-06-30/documents" ->
                        MockResponse().setBody("""{"feedDocumentId":"DOC1","url":"${server.url("/upload/DOC1")}"}""")
                    path == "/upload/DOC1" -> MockResponse().setResponseCode(200)
                    path == "/feeds/2021-06-30/feeds" -> MockResponse().setResponseCode(202).setBody("""{"feedId":"F42"}""")
                    path == "/feeds/2021-06-30/feeds/F42" ->
                        MockResponse().setBody("""{"feedId":"F42","processingStatus":"DONE","resultFeedDocumentId":"R1"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = SpApiClient(
                SpApiConfig("id", "secret", "Atzr|r", Region.EU, listOf("A1PA6795UKMFR9")),
                lwaTokenUrl = server.url("/auth/o2/token").toString(),
                baseUrl = server.url("/").toString().trimEnd('/'),
                clock = { Instant.parse("2026-12-04T08:00:00Z") },
            )
            val order = Order(
                orderId = "302-1111111-2222222",
                salesChannel = SalesChannel(marketplaceId = "A1PA6795UKMFR9"),
                orderItems = listOf(OrderItem("ITEM1", 1), OrderItem("ITEM2", 2)),
            )
            assertEquals("F42", client.submitBuyerCancellation("A2SELLER", order))

            val createDoc = seen.first { it.path == "/feeds/2021-06-30/documents" }
            assertEquals("""{"contentType":"text/xml; charset=UTF-8"}""", createDoc.body.readUtf8())
            assertEquals("Atza|t", createDoc.getHeader("x-amz-access-token"))

            val upload = seen.first { it.path == "/upload/DOC1" }
            assertEquals("PUT", upload.method)
            assertNull(upload.getHeader("x-amz-access-token"))
            assertEquals("text/xml; charset=UTF-8", upload.getHeader("Content-Type"))
            val xml = upload.body.readUtf8()
            assertTrue(xml.contains("<MerchantIdentifier>A2SELLER</MerchantIdentifier>"))
            assertTrue(xml.contains("<AmazonOrderID>302-1111111-2222222</AmazonOrderID>"))
            assertTrue(xml.contains("<StatusCode>Failure</StatusCode>"))
            assertEquals(2, Regex("<CancelReason>BuyerCanceled</CancelReason>").findAll(xml).count())

            val feed = seen.first { it.path == "/feeds/2021-06-30/feeds" }
            assertEquals(
                """{"feedType":"POST_ORDER_ACKNOWLEDGEMENT_DATA","marketplaceIds":["A1PA6795UKMFR9"],"inputFeedDocumentId":"DOC1"}""",
                feed.body.readUtf8(),
            )
            assertEquals("DONE", client.getFeedStatus("F42").processingStatus)
        } finally {
            server.shutdown()
        }
    }
}
