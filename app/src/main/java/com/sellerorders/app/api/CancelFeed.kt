package com.sellerorders.app.api

import kotlinx.serialization.Serializable

@Serializable
data class CreateFeedDocumentResponse(val feedDocumentId: String, val url: String)

@Serializable
data class CreateFeedResponse(val feedId: String)

@Serializable
data class FeedStatus(
    val feedId: String,
    val processingStatus: String? = null,
    val resultFeedDocumentId: String? = null,
)

@Serializable
data class FeedDocument(
    val feedDocumentId: String? = null,
    val url: String,
    val compressionAlgorithm: String? = null,
)

fun feedStatusLabel(status: String?): String = when (status) {
    "IN_QUEUE" -> "Wartet bei Amazon"
    "IN_PROGRESS" -> "Wird von Amazon bearbeitet"
    "DONE" -> "Von Amazon verarbeitet"
    "CANCELLED" -> "Abgebrochen"
    "FATAL" -> "Fehler bei Amazon"
    null -> "Unbekannt"
    else -> status
}

object CancelFeedXml {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /**
     * OrderAcknowledgement-Feed (POST_ORDER_ACKNOWLEDGEMENT_DATA), der die ganze Bestellung mit
     * Grund „BuyerCanceled“ storniert (StatusCode=Failure, jede Position mit CancelReason).
     */
    fun buyerCanceled(sellerId: String, amazonOrderId: String, orderItemIds: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<AmazonEnvelope xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:noNamespaceSchemaLocation="amzn-envelope.xsd">""").append('\n')
        append("  <Header><DocumentVersion>1.01</DocumentVersion><MerchantIdentifier>")
            .append(esc(sellerId.trim())).append("</MerchantIdentifier></Header>\n")
        append("  <MessageType>OrderAcknowledgement</MessageType>\n")
        append("  <Message>\n    <MessageID>1</MessageID>\n    <OrderAcknowledgement>\n")
        append("      <AmazonOrderID>").append(esc(amazonOrderId)).append("</AmazonOrderID>\n")
        append("      <StatusCode>Failure</StatusCode>\n")
        orderItemIds.forEach { id ->
            append("      <Item>\n        <AmazonOrderItemCode>").append(esc(id)).append("</AmazonOrderItemCode>\n")
            append("        <CancelReason>BuyerCanceled</CancelReason>\n      </Item>\n")
        }
        append("    </OrderAcknowledgement>\n  </Message>\n</AmazonEnvelope>\n")
    }
}
