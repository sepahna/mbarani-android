package com.v2ray.ang.handler

/** No credentials or HTTP transport in the public catalog. Bind only after owner-only enrollment. */
internal interface WebsiteIdentity {
    suspend fun login(identifier: String, password: CharArray)
    suspend fun register(identifier: String, password: CharArray)
    suspend fun logout()
}

internal data class OwnedOrder(val id: Long, val status: String, val expiresAtEpochSeconds: Long?)
internal data class OwnedTicket(val id: Long, val subject: String, val status: String = "", val unread: Int = 0)
internal data class AccountSummary(val id: Long, val displayName: String)
internal data class Entitlement(val orderId: Long, val remainingBytes: Long?, val expiresAtEpochSeconds: Long?)

internal interface WebsiteReads {
    suspend fun me(): AccountSummary
    suspend fun orders(): List<OwnedOrder>
    suspend fun usage(orderId: Long): Entitlement
    suspend fun tickets(): List<OwnedTicket>
}

/** Bind to one authenticated session. Enrollment is provisioned outside the APK. */
internal class OwnerSession(private val enrolledId: Long, private val api: WebsiteReads) {
    private var closed = false
    init { require(enrolledId > 0) }

    fun invalidate() { closed = true }

    suspend fun profile(): AccountSummary {
        check(!closed)
        val account = api.me()
        if (account.id != enrolledId) invalidate()
        check(!closed)
        return account
    }

    suspend fun orders(): List<OwnedOrder> {
        profile()
        return api.orders().also { check(!closed) }
    }

    suspend fun usage(orderId: Long): Entitlement {
        require(orderId > 0 && orders().any { it.id == orderId })
        return api.usage(orderId).also { check(!closed && it.orderId == orderId) }
    }

    suspend fun tickets(): List<OwnedTicket> {
        profile()
        return api.tickets().also { check(!closed) }
    }
}

/** Domain intent only. No submit, payment, config import or fulfillment capability. */
internal sealed interface PurchaseIntent {
    val planId: Int
    data class New(override val planId: Int, val devices: Int) : PurchaseIntent
    data class Renewal(override val planId: Int, val ownedOrderId: Long) : PurchaseIntent
}

internal sealed interface PurchaseStage {
    data class Selected(val intent: PurchaseIntent) : PurchaseStage
    data class AwaitingTransfer(val quoteId: String) : PurchaseStage
    data class ReceiptSelected(val quoteId: String) : PurchaseStage
    data class PendingReview(val orderId: Long) : PurchaseStage
    data class Rejected(val orderId: Long) : PurchaseStage
    data class Approved(val orderId: Long) : PurchaseStage
}
