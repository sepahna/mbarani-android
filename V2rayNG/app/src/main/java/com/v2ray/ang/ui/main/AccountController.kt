package com.v2ray.ang.ui.main

import android.app.Application
import android.net.Uri
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface AccountAction : MainAction {
    class Submit(val op: String, val mobile: String, val secret: CharArray, val code: String,
                 val name: String, val email: String = "", val lastName: String = "") : AccountAction
    data class TicketCreate(val subject: String, val body: String) : AccountAction
    data class TicketReply(val id: Long, val body: String, val attachment: Uri?) : AccountAction
    class EmailCode(val email: String, val secret: CharArray) : AccountAction
    class EmailVerify(val email: String, val code: String) : AccountAction
    class MobileCode(val secret: CharArray) : AccountAction
    class MobileVerify(val code: String) : AccountAction
    class Usage(val id: Long) : AccountAction
    class OpenFile(val ticket: Long, val message: Long) : AccountAction
    data object CloseFile : AccountAction
    class Messages(val id: Long) : AccountAction
    data object PollOrders : AccountAction
    class ImportOrder(val id: Long) : AccountAction
    class OrderDelivery(val id: Long) : AccountAction
    data object Wallet : AccountAction
    class Rename(val name: String) : AccountAction
    class Quote(val plan: Int, val code: String) : AccountAction
    class Purchase(val request: CheckoutRequest) : AccountAction
    data class Renew(val orderId: Long, val request: RenewalRequest) : AccountAction
    data object Refresh : AccountAction
    data object Logout : AccountAction
    data object Restore : AccountAction
    data object Background : AccountAction
}

internal data class AccountUi(
    val busy: Boolean = false, val page: PersonalPage? = null,
    val meters: Map<Long,Meter> = emptyMap(), val error: Int? = null, val generation: Int = 0,
    val features: Features = Features(), val info: Int? = null,
    val history: WalletHistory? = null, val quote: PriceQuote? = null,
    val submitted: String? = null, val orderNumber: Long? = null,
    val deliveryLinks: Map<Long, String> = emptyMap(),
    val preview: Pair<String, ByteArray>? = null,
    val thread: Pair<Long,List<ThreadEntry>>? = null, val retry: Boolean = false,
)

internal class AccountController(app: Application, private val scope: CoroutineScope,
    private val importOrder: (Long, String) -> Unit) {
    private val current = MutableStateFlow(AccountUi())
    val state = current.asStateFlow()
    private val api = SiteLogin(
        BridgeVault(app,true),
        app.contentResolver,
        if (BuildConfig.DEBUG && BuildConfig.BARANI_LOCAL_ALPHA8_API) {
            "http://127.0.0.1:18332/".toHttpUrl()
        } else "https://mbarani.ir/".toHttpUrl(),
    )
    private val serial = Mutex()
    @Volatile private var generation = 0

    fun clear() {
        current.value = AccountUi(generation = ++generation)
    }

    fun act(action: AccountAction) {
        if (action == AccountAction.Background) return clear()
        val old = current.value
        if (old.busy && action != AccountAction.Logout) {
            if (action is AccountAction.Submit) action.secret.fill('\u0000')
            if (action is AccountAction.EmailCode) action.secret.fill('\u0000')
            if (action is AccountAction.MobileCode) action.secret.fill('\u0000')
            return
        }
        if (action == AccountAction.Restore && old.page != null) return
        if (action == AccountAction.Logout) clear()
        val revision = generation
        current.value = current.value.copy(busy=true,error=null,info=null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                serial.withLock {
                    try {
                        when (action) {
                            AccountAction.Restore -> AccountUi(features=api.features().let { features ->
                                if (BuildConfig.DEBUG && BuildConfig.BARANI_LOCAL_ALPHA8_API) features
                                else features.copy(commerce = false, checkout = false, renewal = false)
                            },page=api.restore())
                            AccountAction.Logout -> {
                                api.logout()
                                AccountUi(features=old.features,info=R.string.a6_signed_out)
                            }
                            AccountAction.PollOrders -> {
                                val rows = api.refreshOrders()
                                old.copy(page=old.page?.copy(orders=rows), meters=old.meters.filterKeys { id ->
                                    rows.any { it.id == id && it.issued && !it.disabled && it.status == "approved" }
                                }, deliveryLinks=old.deliveryLinks.filterKeys { id ->
                                    rows.any { it.id == id && it.issued && !it.disabled && it.status == "approved" }
                                })
                            }
                            is AccountAction.ImportOrder -> {
                                val url = api.delivery(action.id)
                                check(revision == generation)
                                importOrder(action.id, url)
                                old.copy(error = null, info = R.string.a8_imported)
                            }
                            is AccountAction.OrderDelivery -> old.copy(
                                deliveryLinks = old.deliveryLinks + (action.id to api.delivery(action.id)), error = null)
                            AccountAction.Wallet -> old.copy(history = api.walletHistory(), error = null)
                            is AccountAction.Rename -> {
                                api.saveName(action.name)
                                old.copy(page = api.read(), error = null)
                            }
                            is AccountAction.Quote -> old.copy(quote = api.quote(action.plan, action.code), error = null)
                            is AccountAction.Purchase -> {
                                require(old.features.checkout && old.page != null && old.submitted != action.request.id)
                                val number = api.checkout(action.request)
                                old.copy(submitted = action.request.id, orderNumber = number, quote = null,
                                    history = null, error = null)
                            }
                            is AccountAction.Renew -> {
                                require(old.features.renewal && old.page != null)
                                val orderId = api.renew(action.orderId, action.request)
                                check(orderId == action.orderId && revision == generation)
                                old.copy(page = api.read(), info = R.string.a8_renew_submitted, error = null)
                            }
                            AccountAction.Refresh -> AccountUi(features=old.features,page=api.read())
                            is AccountAction.Usage -> old.copy(meters=old.meters+(action.id to api.usage(action.id)),error=null)
                            AccountAction.CloseFile -> old.copy(preview = null)
                            is AccountAction.OpenFile -> {
                                val thread = requireNotNull(old.thread)
                                require(thread.first == action.ticket)
                                val entry = thread.second.single { it.messageId == action.message }
                                require(entry.attachment.isNotBlank())
                                old.copy(preview = entry.attachment to api.privateFile(action.ticket, action.message))
                            }
                            is AccountAction.Messages -> old.copy(preview = null, thread=action.id to api.messages(action.id),page=api.read(),error=null)
                            is AccountAction.TicketCreate -> {
                                api.createTicket(action.subject,action.body)
                                AccountUi(features=old.features,page=api.read(),info=R.string.site_ticket_created)
                            }
                            is AccountAction.TicketReply -> {
                                api.replyTicket(action.id,action.body,action.attachment)
                                AccountUi(features=old.features,page=api.read(),
                                    thread=action.id to api.messages(action.id),info=R.string.site_ticket_sent)
                            }
                            is AccountAction.Submit -> {
                                api.submit(action.op,action.mobile,action.secret,action.code,action.name,action.email,action.lastName)
                                when (action.op) {
                                    "login","register" -> AccountUi(features=old.features,page=api.read(),
                                        info=if(action.op=="register") R.string.site_account_created else null)
                                    "reset","email-reset" -> AccountUi(features=old.features,info=R.string.a6_done)
                                    "email-request" -> old.copy(info=R.string.a61_recovery_sent,error=null)
                                    else -> old.copy(info=R.string.a6_sent,error=null)
                                }
                            }
                            is AccountAction.EmailCode -> {
                                api.sendProfileEmailCode(action.email,action.secret)
                                old.copy(info=R.string.a61_email_code_sent,error=null)
                            }
                            is AccountAction.EmailVerify -> {
                                api.verifyProfileEmail(action.email,action.code)
                                AccountUi(features=old.features,page=api.read(),info=R.string.a61_email_verified)
                            }
                            is AccountAction.MobileCode -> {
                                api.sendProfileMobileCode(action.secret)
                                old.copy(info=R.string.site_mobile_code_sent,error=null)
                            }
                            is AccountAction.MobileVerify -> {
                                api.verifyProfileMobile(action.code)
                                AccountUi(features=old.features,page=api.read(),info=R.string.site_mobile_verified)
                            }
                            else -> old
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        val msg = when(e) {
                            is SessionEnded,is AccountDenied -> R.string.account_expired
                            is InvalidForm -> R.string.a6_invalid
                            is LoginLimited -> R.string.account_limit
                            is OfflineLogout -> R.string.a6_offline
                            else -> R.string.account_error
                        }
                        if (e is SessionEnded || e is AccountDenied) {
                            runCatching { api.forget() }
                            AccountUi(features=old.features,error=msg)
                        } else if (action == AccountAction.PollOrders) old
                        else if (action is AccountAction.Quote) old.copy(quote = null, error = msg)
                        else if (action is AccountAction.Purchase) old.copy(submitted = action.request.id,
                            orderNumber = null, error = R.string.a8_check_orders)
                        else if (action is AccountAction.ImportOrder || action is AccountAction.OrderDelivery ||
                            action == AccountAction.Wallet || action is AccountAction.Renew || action is AccountAction.Rename ||
                            action is AccountAction.OpenFile || action is AccountAction.Messages || action is AccountAction.Usage ||
                            action is AccountAction.TicketCreate || action is AccountAction.TicketReply ||
                            action is AccountAction.EmailCode || action is AccountAction.EmailVerify ||
                            action is AccountAction.MobileCode || action is AccountAction.MobileVerify) {
                            old.copy(error=msg,info=null)
                        } else AccountUi(features=old.features,error=msg,
                            retry=action==AccountAction.Restore || action==AccountAction.Refresh ||
                                (action is AccountAction.Submit && action.op=="login" && msg==R.string.account_error))
                    } finally {
                        if (action is AccountAction.Submit) action.secret.fill('\u0000')
                        if (action is AccountAction.EmailCode) action.secret.fill('\u0000')
                        if (action is AccountAction.MobileCode) action.secret.fill('\u0000')
                    }
                }
            }
            if (revision==generation) {
                if (result.info==R.string.a6_done) generation++
                current.value = result.copy(generation=generation,busy=false)
            }
        }
    }
}
