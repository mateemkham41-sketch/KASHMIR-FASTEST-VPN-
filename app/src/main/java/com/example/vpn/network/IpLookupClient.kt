package com.example.vpn.network

import com.example.vpn.model.IpInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Fetches REAL public IP and geolocation information over HTTPS.
 * Before connecting this reports the user's real ISP IP; once WireGuard is UP
 * traffic automatically exits through the encrypted tunnel so this reports the real VPN exit IP.
 */
object IpLookupClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    fun fetchCurrentIp(): IpInfo? {
        return fetchJson("https://ipwho.is/")?.let(::parseIpWhoIs)
            ?: fetchJson("https://api.ipify.org?format=json")?.let(::parseIpify)
    }

    private fun fetchJson(url: String): String? = try {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "KaladamFastKashmirVPN/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    } catch (_: Exception) {
        null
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
        if (ip.isEmpty()) null else IpInfo(ip = ip)
    }.getOrNull()
}
