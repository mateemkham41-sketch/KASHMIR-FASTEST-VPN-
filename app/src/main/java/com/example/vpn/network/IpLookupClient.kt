package com.example.vpn.network

import com.example.vpn.engine.UpstreamProxyClient
import com.example.vpn.model.IpInfo
import com.example.vpn.model.VpnServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Fetches REAL public IP and geolocation information directly or through the active
 * SOCKS5 / HTTP CONNECT proxy so users can verify actual IP changes.
 */
object IpLookupClient {

    private val directClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    fun fetchDirectIp(): IpInfo? {
        return fetchJsonFromUrl("https://ipwho.is/")?.let { parseIpWhoIs(it) }
            ?: fetchJsonFromUrl("https://api.ipify.org?format=json")?.let { parseIpify(it) }
    }

    /**
     * Fetches the real exit IP by manually tunneling TLS (HTTPS) through [server]
     * using [UpstreamProxyClient]. Works identically for SOCKS5 and HTTP CONNECT,
     * including authenticated proxies!
     */
    fun fetchExitIpViaProxy(server: VpnServer, timeoutMs: Int = 9000): IpInfo? {
        return fetchHttpsViaProxy(server, "ipwho.is", "/", timeoutMs)?.let { parseIpWhoIs(it) }
            ?: fetchHttpsViaProxy(server, "api.ipify.org", "/?format=json", timeoutMs)?.let { parseIpify(it) }
    }

    private fun fetchJsonFromUrl(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "AeroTunnel/1.0")
                .build()
            directClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchHttpsViaProxy(
        server: VpnServer,
        host: String,
        path: String,
        timeoutMs: Int
    ): String? {
        return try {
            val rawSocket = UpstreamProxyClient.connectTcp(
                server = server,
                dstHost = host,
                dstIpBytes = null,
                dstPort = 443,
                connectTimeoutMs = timeoutMs,
                readTimeoutMs = timeoutMs
            )
            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val sslSocket = sslFactory.createSocket(rawSocket, host, 443, true) as SSLSocket
            sslSocket.soTimeout = timeoutMs
            sslSocket.use { tls ->
                tls.startHandshake()
                val req = buildString {
                    append("GET ").append(path).append(" HTTP/1.1\r\n")
                    append("Host: ").append(host).append("\r\n")
                    append("Accept: application/json\r\n")
                    append("User-Agent: AeroTunnel/1.0\r\n")
                    append("Connection: close\r\n\r\n")
                }
                val out = tls.getOutputStream()
                out.write(req.toByteArray(StandardCharsets.ISO_8859_1))
                out.flush()

                val reader = BufferedReader(InputStreamReader(tls.getInputStream(), StandardCharsets.UTF_8))
                val full = reader.readText()
                val headerEnd = full.indexOf("\r\n\r\n")
                if (headerEnd == -1) return null
                val headers = full.substring(0, headerEnd)
                val statusOk = headers.lineSequence().firstOrNull()?.contains(" 200") == true
                if (!statusOk) return null
                val rawBody = full.substring(headerEnd + 4)
                val jsonStart = rawBody.indexOf('{')
                val jsonEnd = rawBody.lastIndexOf('}')
                if (jsonStart >= 0 && jsonEnd > jsonStart) {
                    rawBody.substring(jsonStart, jsonEnd + 1)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseIpWhoIs(jsonText: String): IpInfo? = runCatching {
        val o = JSONObject(jsonText)
        if (!o.optBoolean("success", true)) return null
        val ip = o.optString("ip").trim()
        if (ip.isEmpty()) return null
        val conn = o.optJSONObject("connection")
        val isp = conn?.optString("isp")?.ifBlank { conn.optString("org") } ?: ""
        IpInfo(
            ip = ip,
            country = o.optString("country", ""),
            countryCode = o.optString("country_code", ""),
            city = o.optString("city", ""),
            isp = isp
        )
    }.getOrNull()

    private fun parseIpify(jsonText: String): IpInfo? = runCatching {
        val ip = JSONObject(jsonText).optString("ip").trim()
        if (ip.isEmpty()) return null
        IpInfo(ip = ip)
    }.getOrNull()
}
