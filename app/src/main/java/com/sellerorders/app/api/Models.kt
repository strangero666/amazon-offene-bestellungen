package com.sellerorders.app.api

import kotlinx.serialization.Serializable

/*
 * Datenmodell der Amazon Selling Partner API, Orders API v2026-01-01
 * (GET /orders/2026-01-01/orders und GET /orders/2026-01-01/orders/{orderId}).
 * Alle Felder sind optional, weil Amazon je nach includedData und Rollen Felder weglässt.
 */

@Serializable
data class SearchOrdersResponse(
    val orders: List<Order> = emptyList(),
    val pagination: Pagination? = null,
)

@Serializable
data class GetOrderResponse(
    val order: Order? = null,
)

@Serializable
data class Pagination(val nextToken: String? = null)

@Serializable
data class Money(
    val amount: String? = null,
    val currencyCode: String? = null,
)

@Serializable
data class SalesChannel(
    val channelName: String? = null,
    val marketplaceId: String? = null,
    val marketplaceName: String? = null,
)

@Serializable
data class Buyer(
    val buyerName: String? = null,
    val buyerEmail: String? = null,
    val buyerCompanyName: String? = null,
    val buyerPurchaseOrderNumber: String? = null,
)

@Serializable
data class Address(
    val name: String? = null,
    val companyName: String? = null,
    val addressLine1: String? = null,
    val addressLine2: String? = null,
    val addressLine3: String? = null,
    val city: String? = null,
    val districtOrCounty: String? = null,
    val stateOrRegion: String? = null,
    val municipality: String? = null,
    val postalCode: String? = null,
    val countryCode: String? = null,
    val phone: String? = null,
    val addressType: String? = null,
)

@Serializable
data class Recipient(
    val deliveryAddress: Address? = null,
)

@Serializable
data class OrderProceeds(
    val grandTotal: Money? = null,
)

@Serializable
data class TimeWindow(
    val earliestDateTime: String? = null,
    val latestDateTime: String? = null,
)

@Serializable
data class OrderFulfillment(
    val fulfillmentStatus: String? = null,
    val fulfilledBy: String? = null,
    val fulfillmentServiceLevel: String? = null,
    val shipByWindow: TimeWindow? = null,
    val deliverByWindow: TimeWindow? = null,
)

@Serializable
data class Condition(
    val conditionType: String? = null,
    val conditionSubtype: String? = null,
    val conditionNote: String? = null,
)

@Serializable
data class ProductPrice(
    val unitPrice: Money? = null,
    val priceDesignation: String? = null,
)

@Serializable
data class Product(
    val asin: String? = null,
    val title: String? = null,
    val sellerSku: String? = null,
    val condition: Condition? = null,
    val price: ProductPrice? = null,
)

@Serializable
data class GiftOption(
    val giftMessage: String? = null,
    val giftWrapLevel: String? = null,
)

@Serializable
data class Packing(val giftOption: GiftOption? = null)

@Serializable
data class ItemFulfillment(
    val quantityFulfilled: Int? = null,
    val quantityUnfulfilled: Int? = null,
    val packing: Packing? = null,
)

@Serializable
data class ItemProceeds(val proceedsTotal: Money? = null)

@Serializable
data class CancellationRequest(
    val requester: String? = null,
    val cancelReason: String? = null,
)

@Serializable
data class CancellationExecution(
    val cancelledBy: String? = null,
    val cancelReason: String? = null,
)

@Serializable
data class ItemCancellation(
    val cancellationRequest: CancellationRequest? = null,
    val cancellationExecution: CancellationExecution? = null,
)

@Serializable
data class OrderItem(
    val orderItemId: String? = null,
    val quantityOrdered: Int = 0,
    val product: Product? = null,
    val fulfillment: ItemFulfillment? = null,
    val proceeds: ItemProceeds? = null,
    val cancellation: ItemCancellation? = null,
)

@Serializable
data class OrderPackage(
    val packageReferenceId: String? = null,
    val carrier: String? = null,
    val trackingNumber: String? = null,
    val shipTime: String? = null,
)

@Serializable
data class Order(
    val orderId: String,
    val createdTime: String? = null,
    val lastUpdatedTime: String? = null,
    val salesChannel: SalesChannel? = null,
    val buyer: Buyer? = null,
    val recipient: Recipient? = null,
    val proceeds: OrderProceeds? = null,
    val fulfillment: OrderFulfillment? = null,
    val orderItems: List<OrderItem> = emptyList(),
    val packages: List<OrderPackage> = emptyList(),
)

@Serializable
data class ApiError(
    val code: String? = null,
    val message: String? = null,
    val details: String? = null,
)

@Serializable
data class ApiErrorResponse(val errors: List<ApiError> = emptyList())

@Serializable
data class LwaTokenResponse(
    val access_token: String? = null,
    val expires_in: Long? = null,
    val error: String? = null,
    val error_description: String? = null,
)
