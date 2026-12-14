package com.v2ray.ang.ui.main

import android.app.Application
import com.v2ray.ang.R
import com.v2ray.ang.handler.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface AccountAction : MainAction {
    class Submit(val op: String, val mobile: String, val secret: CharArray, val code: String, val name: String) : AccountAction
    class Usage(val id: Long) : AccountAction
    class Messages(val id: Long) : AccountAction
    data object Refresh : AccountAction
    data object Logout : AccountAction
    data object Restore : AccountAction
    data object Background : AccountAction
}

internal data class AccountUi(
    val busy: Boolean = false, val page: PersonalPage? = null,
    val meters: Map<Long,Meter> = emptyMap(), val error: Int? = null, val generation: Int = 0,
    val features: Features = Features(), val info: Int? = null,
    val thread: Pair<Long,List<ThreadEntry>>? = null, val retry: Boolean = false,
)

internal class AccountController(app: Application, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(AccountUi())
    val state = current.asStateFlow()
    private val api = SiteLogin(BridgeVault(app,true))
    private val serial = Mutex()
    private var generation = 0

    fun clear() {
        current.value = AccountUi(generation = ++generation)
    }

    fun act(action: AccountAction) {
        if (action == AccountAction.Background) return clear()
        val old = current.value
        if (old.busy && action != AccountAction.Logout) {
            if (action is AccountAction.Submit) action.secret.fill('\u0000')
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
                            AccountAction.Restore -> AccountUi(features=api.features(),page=api.restore())
                            AccountAction.Logout -> {
                                api.logout()
                                AccountUi(features=old.features,info=R.string.a6_signed_out)
                            }
                            AccountAction.Refresh -> AccountUi(features=old.features,page=api.read())
                            is AccountAction.Usage -> old.copy(meters=old.meters+(action.id to api.usage(action.id)),error=null)
                            is AccountAction.Messages -> old.copy(thread=action.id to api.messages(action.id),error=null)
                            is AccountAction.Submit -> {
                                api.submit(action.op,action.mobile,action.secret,action.code,action.name)
                                when (action.op) {
                                    "login" -> AccountUi(features=old.features,page=api.read())
                                    "register","reset" -> AccountUi(features=old.features,info=R.string.a6_done)
                                    else -> old.copy(info=R.string.a6_sent,error=null)
                                }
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
                        } else if (action is AccountAction.Messages || action is AccountAction.Usage) {
                            old.copy(error=msg,thread=null)
                        } else AccountUi(features=old.features,error=msg,
                            retry=action==AccountAction.Restore || action==AccountAction.Refresh ||
                                (action is AccountAction.Submit && action.op=="login" && msg==R.string.account_error))
                    } finally {
                        if (action is AccountAction.Submit) action.secret.fill('\u0000')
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
