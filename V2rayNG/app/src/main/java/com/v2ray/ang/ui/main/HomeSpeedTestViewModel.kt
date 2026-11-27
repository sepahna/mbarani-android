package com.v2ray.ang.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.LineSpeedOutcome
import com.v2ray.ang.handler.LineSpeedPhase
import com.v2ray.ang.handler.LineSpeedProgress
import com.v2ray.ang.handler.LineSpeedTestRunner
import com.v2ray.ang.handler.OkHttpLineSpeedTransport
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeSpeedTestUi(
    val running: Boolean = false,
    val failed: Boolean = false,
    val tested: Boolean = false,
    val phase: LineSpeedPhase = LineSpeedPhase.Ping,
    val pingMillis: Double? = null,
    val jitterMillis: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
)

class HomeSpeedTestViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(HomeSpeedTestUi())
    val state: StateFlow<HomeSpeedTestUi> = _state.asStateFlow()
    private var job: Job? = null

    fun start(useTunnel: Boolean) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val alreadyTested = _state.value.tested
            _state.value = HomeSpeedTestUi(running = true, tested = alreadyTested, phase = LineSpeedPhase.Ping)
            val outcome = try {
                withContext(Dispatchers.IO) {
                    val port = if (useTunnel) SettingsManager.getHttpPort() else 0
                    OkHttpLineSpeedTransport(
                        httpPort = port,
                        proxyUsername = SettingsManager.getSocksUsername(),
                        proxyPassword = SettingsManager.getSocksPassword(),
                        useTunnel = useTunnel,
                    ).use { transport ->
                        LineSpeedTestRunner(
                            transport = transport,
                            pingUrl = SettingsManager.getDelayTestUrl(),
                            extraPingUrls = listOf(
                                AppConfig.DELAY_TEST_URL2,
                                AppConfig.SPEED_PING_URL_2,
                                AppConfig.SITE_URL,
                            ),
                            downloadUrl = AppConfig.SPEED_DOWNLOAD_URL,
                            uploadUrl = AppConfig.SPEED_UPLOAD_URL,
                        ).run(isActive = { isActive }) { progress ->
                            _state.value = progress.toUi(running = true, tested = alreadyTested)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Line speed test failed", error)
                null
            }
            _state.value = when (outcome) {
                is LineSpeedOutcome.Success -> outcome.progress.toUi(running = false, tested = true)
                is LineSpeedOutcome.Failed -> outcome.progress.toUi(running = false, tested = true).copy(
                    failed = true,
                    phase = LineSpeedPhase.Failed,
                )
                null -> _state.value.copy(running = false, failed = true, tested = true, phase = LineSpeedPhase.Failed)
            }
        }
    }
}

private fun LineSpeedProgress.toUi(running: Boolean, tested: Boolean): HomeSpeedTestUi = HomeSpeedTestUi(
    running = running,
    failed = phase == LineSpeedPhase.Failed,
    tested = tested,
    phase = phase,
    pingMillis = pingMillis,
    jitterMillis = jitterMillis,
    downloadMbps = downloadMbps,
    uploadMbps = uploadMbps,
)
