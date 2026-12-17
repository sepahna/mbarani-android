package com.v2ray.ang.handler

/** Isolated order preparation. The caller supplies a server-listed plan and owned orders.
 * Never send a renewal through the new-order endpoint. No prices are computed locally.
 */
internal object OrderDraft {
    class Receipt(val extension: String, val bytes: ByteArray)
    class Parts(val fields: Map<String,String>, val receipt: Receipt?)
    class Owned(val owner: Long, val id: Long, val approved: Boolean, val disabled: Boolean,
                val config: String?)

    fun card(planId: Int, available: Set<Int>, coupon: String, note: String, receipt: Receipt?): Parts {
        require(planId > 0 && planId in available)
        require(note.trim().length <= 2000 && (receipt != null || note.trim().length >= 4))
        if (receipt != null) {
            require(receipt.bytes.size in 1..5*1024*1024)
            require(receipt.extension in setOf("jpg","jpeg","png","webp"))
        }
        return Parts(mapOf("plan_id" to planId.toString(), "devices" to "android",
            "payment_method" to "card", "receipt_note" to note.trim(),
            "coupon_code" to coupon.trim()),receipt)
    }

    fun eligible(owner: Long, id: Long, orders: List<Owned>): Owned {
        require(owner>0 && id>0)
        val row = requireNotNull(orders.singleOrNull { it.id==id })
        require(row.owner==owner && row.approved && !row.disabled)
        return row
    }

    fun config(owner: Long, id: Long, orders: List<Owned>): String {
        val link=requireNotNull(eligible(owner,id,orders).config)
        val uri=java.net.URI(link)
        require(uri.scheme=="https" && uri.host=="mbarani.ir" && uri.userInfo==null &&
            uri.port in setOf(-1,443) && uri.rawPath.length>1 && uri.fragment==null)
        return link
    }
}
