package com.v2ray.ang.handler

fun main() {
    val plans=setOf(7)
    val parts=OrderDraft.card(7,plans," TEST ","note",null)
    check(parts.fields["coupon_code"]=="TEST" && "amount" !in parts.fields && parts.fields["payment_method"]=="card")
    fun reject(block: ()->Unit) = check(runCatching(block).exceptionOrNull() is IllegalArgumentException)
    reject { OrderDraft.card(8,plans,"","note",null) }
    reject { OrderDraft.card(7,plans,"","",null) }
    reject { OrderDraft.card(7,plans,"","",OrderDraft.Receipt("png",ByteArray(5242881))) }
    reject { OrderDraft.card(7,plans,"","",OrderDraft.Receipt("exe",byteArrayOf(1))) }
    fun row(url:String, disabled:Boolean=false, approved:Boolean=true) =
        OrderDraft.Owned(1,9,approved,disabled,url)
    val link="https://mbarani.ir/example"
    val rows=listOf(row(link))
    check(OrderDraft.config(1,9,rows)==link)
    reject { OrderDraft.eligible(2,9,rows) }
    reject { OrderDraft.eligible(1,9,rows+rows) }
    reject { OrderDraft.eligible(1,9,listOf(row(link,true))) }
    reject { OrderDraft.eligible(1,9,listOf(row(link,approved=false))) }
    reject { OrderDraft.config(1,9,listOf(row("https://mbarani.ir@other.invalid/path"))) }
    reject { OrderDraft.config(1,9,listOf(row("http://mbarani.ir/path"))) }
    println("12 offline order checks passed")
}
