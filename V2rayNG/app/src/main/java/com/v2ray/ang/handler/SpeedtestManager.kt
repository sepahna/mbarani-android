package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.IPAPIInfo
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.Utils
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException

object SpeedtestManager {

    data class RemoteEndpointInfo(
        val country: String?,
        val ipAddress: String?,
    )

    /**
     * Measures the time taken to establish a TCP connection to a given URL and port.
     *
     * @param url The URL to connect to.
     * @param port The port to connect to.
     * @return The connection time in milliseconds, or -1 if the connection failed.
     */
    fun socketConnectTime(url: String, port: Int, timeoutMs: Int = 1500): Long {
        var socket: Socket? = null
        val start = System.currentTimeMillis()

        try {
            socket = Socket()
            socket.connect(InetSocketAddress(url, port), timeoutMs)

            return System.currentTimeMillis() - start
        } catch (e: UnknownHostException) {
            LogUtil.e(AppConfig.TAG, "Unknown host: $url", e)
        } catch (e: IOException) {
            LogUtil.e(AppConfig.TAG, "socketConnectTime IOException: ${e.message}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to establish socket connection to $url:$port", e)
        } finally {
            socket?.let { s ->
                try {
                    if (!s.isClosed) {
                        s.close()
                    }
                } catch (closeEx: IOException) {
                }
            }
        }
        return -1
    }

    fun getRemoteIPInfo(): RemoteEndpointInfo? = lookupProxyEndpoint(preferV4 = false)

    fun getHomeProxyEndpoint(): RemoteEndpointInfo? = lookupProxyEndpoint(preferV4 = true)

    private fun lookupProxyEndpoint(preferV4: Boolean): RemoteEndpointInfo? {
        val url = MmkvManager.decodeSettingsString(AppConfig.PREF_IP_API_URL)
            .takeIf { !it.isNullOrBlank() } ?: AppConfig.IP_API_URL
        val request = UrlContentRequest(
            url = url, timeout = 5000, httpPort = SettingsManager.getHttpPort(),
            proxyUsername = SettingsManager.getSocksUsername(),
            proxyPassword = SettingsManager.getSocksPassword()
        )
        return resolveProxyEndpoint(request, preferV4, HttpUtil::getUrlContent)
    }

    internal fun resolveProxyEndpoint(
        request: UrlContentRequest,
        preferV4: Boolean,
        fetch: (UrlContentRequest) -> String?
    ): RemoteEndpointInfo? {
        if (request.httpPort !in 1..65535) return null
        fun lookup(req: UrlContentRequest): RemoteEndpointInfo? {
            val content = fetch(req) ?: return null
            return JsonUtil.fromJsonSafe(content, IPAPIInfo::class.java)?.let(::endpointFrom)
        }
        // Keep custom providers private. Only use IP.SB's IPv4 endpoint for its default URL.
        if (preferV4 && request.url == "https://api.ip.sb/geoip") {
            val ip = fetch(request.copy(url = "https://api-ipv4.ip.sb/ip", timeout = 3000))?.trim()
            if (ip != null && ':' !in ip && Utils.isPureIpAddress(ip)) {
                val geo = lookup(request.copy(url = "${request.url}/$ip", timeout = 3000))
                return RemoteEndpointInfo(geo?.takeIf { it.ipAddress == ip }?.country, ip)
            }
        }
        return lookup(request)
    }

    /** Public address on the device's own line. The app is excluded from the VPN, so this bypasses the tunnel. */
    fun getDirectIPInfo(): RemoteEndpointInfo? {
        val url = MmkvManager.decodeSettingsString(AppConfig.PREF_IP_API_URL)
            .takeIf { !it.isNullOrBlank() } ?: AppConfig.IP_API_URL
        val content = HttpUtil.getUrlContent(
            UrlContentRequest(url = url, timeout = 5000)
        ) ?: return null
        val ipInfo = JsonUtil.fromJsonSafe(content, IPAPIInfo::class.java) ?: return null
        return endpointFrom(ipInfo)
    }

    internal fun endpointFrom(ipInfo: IPAPIInfo): RemoteEndpointInfo? {
        val ip = listOf(
            ipInfo.ip,
            ipInfo.clientIp,
            ipInfo.ip_addr,
            ipInfo.query
        ).firstOrNull { !it.isNullOrBlank() }

        val country = listOf(
            ipInfo.country_code,
            ipInfo.country,
            ipInfo.countryCode,
            ipInfo.location?.country_code
        ).firstOrNull { !it.isNullOrBlank() }

        if (ip.isNullOrBlank() && country.isNullOrBlank()) return null
        return RemoteEndpointInfo(
            country = country,
            ipAddress = ip,
        )
    }
}
