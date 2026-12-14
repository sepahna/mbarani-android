package com.v2ray.ang.ui.main

import android.app.Application
import android.net.Uri
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface AccountAction : MainAction {
    class Enroll(val uri: Uri) : AccountAction
    class Login(val mobile: String, val secret: CharArray) : AccountAction
    class Usage(val id: Long) : AccountAction
    data object Refresh : AccountAction
    data object Logout : AccountAction
    data object Background : AccountAction
}

internal class AccountUi(
    val enrolled: Boolean = false, val busy: Boolean = false, val page: PersonalPage? = null,
    val meters: Map<Long, Meter> = emptyMap(), val error: Int? = null, val generation: Int = 0,
)

internal class AccountController(private val app: Application, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(AccountUi())
    val state = current.asStateFlow()
    private var permit: OwnerPermit? = null
    private var session: SiteLogin? = null
    private var job: Job? = null
    private var timer: Job? = null
    private var generation = 0

    fun clear(error: Int? = null) {
        generation++
        timer?.cancel()
        job?.cancel()
        session?.close()
        session = null
        permit = null
        current.value = AccountUi(error = error, generation = generation)
    }

    fun act(action: AccountAction) {
        if (action == AccountAction.Logout || action == AccountAction.Background) {
            clear()
            return
        }
        val old = current.value
        if (old.busy) {
            if (action is AccountAction.Login) action.secret.fill('\u0000')
            return
        }
        val revision = generation
        current.value = AccountUi(old.enrolled, true, old.page, old.meters, generation = revision)
        job = scope.launch {
            try {
                when (action) {
                    is AccountAction.Enroll -> {
                        check(session == null && action.uri.scheme == "content")
                        permit = withContext(Dispatchers.IO) {
                            val bytes = requireNotNull(app.contentResolver.openInputStream(action.uri)).use { input ->
                                val buffer = ByteArray(1025)
                                var count = 0
                                while (count < buffer.size) {
                                    val read = input.read(buffer, count, buffer.size - count)
                                    if (read <= 0) break
                                    count += read
                                }
                                buffer.copyOf(count)
                            }
                            OwnerPermit.parse(bytes, BuildConfig.OWNER_KEY, System.currentTimeMillis() / 1000)
                        }
                        current.value = AccountUi(enrolled = true, generation = revision)
                    }
                    is AccountAction.Login -> {
                        val allowed = checkNotNull(permit)
                        check(session == null)
                        val api = SiteLogin()
                        session = api
                        val page = withContext(Dispatchers.IO) { api.open(action.mobile, action.secret, allowed) }
                        if (api.remainingMs() == 0L) throw SessionEnded()
                        current.value = AccountUi(page = page, generation = revision)
                        permit = null
                        timer = scope.launch {
                            delay(api.remainingMs())
                            if (generation == revision) clear(R.string.account_expired)
                        }
                    }
                    AccountAction.Refresh -> {
                        val api = checkNotNull(session)
                        val page = withContext(Dispatchers.IO) { api.read() }
                        current.value = AccountUi(page = page, generation = revision)
                    }
                    is AccountAction.Usage -> {
                        val api = checkNotNull(session)
                        val meter = withContext(Dispatchers.IO) { api.usage(action.id) }
                        current.value = AccountUi(page = old.page, meters = old.meters + (action.id to meter),
                            generation = revision)
                    }
                    else -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (revision == generation) {
                    val message = when {
                        action is AccountAction.Enroll || e is AccountDenied -> R.string.account_denied
                        e is LoginLimited -> R.string.account_limit
                        e is SessionEnded -> R.string.account_expired
                        else -> R.string.account_error
                    }
                    if (action is AccountAction.Usage && e !is AccountDenied && e !is SessionEnded) {
                        current.value = AccountUi(page = old.page, meters = old.meters - action.id,
                            error = message, generation = revision)
                    } else clear(message)
                }
            } finally {
                if (action is AccountAction.Login) action.secret.fill('\u0000')
            }
        }
    }
}
