package com.example.vpn.data

import android.content.Context
import com.example.vpn.model.DnsProvider
import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.model.VpnSettings
import org.json.JSONArray
import org.json.JSONObject

class VpnPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): VpnSettings {
        val dnsName = prefs.getString(KEY_DNS_PROVIDER, DnsProvider.CLOUDFLARE.name)
        val dns = runCatching { DnsProvider.valueOf(dnsName ?: "") }.getOrDefault(DnsProvider.CLOUDFLARE)
        val mtu = prefs.getInt(KEY_MTU, 1440).coerceIn(1280, 1500)
        val autoVerify = prefs.getBoolean(KEY_AUTO_VERIFY_IP, true)
        val blockUdp = prefs.getBoolean(KEY_BLOCK_NON_DNS_UDP, true)
        val bypassed = prefs.getStringSet(KEY_BYPASSED_PACKAGES, emptySet())?.toSet() ?: emptySet()
        return VpnSettings(
            dnsProvider = dns,
            mtu = mtu,
            autoVerifyIp = autoVerify,
            bypassedPackages = bypassed,
            blockNonDnsUdp = blockUdp
        )
    }

    fun saveSettings(settings: VpnSettings) {
        prefs.edit()
            .putString(KEY_DNS_PROVIDER, settings.dnsProvider.name)
            .putInt(KEY_MTU, settings.mtu)
            .putBoolean(KEY_AUTO_VERIFY_IP, settings.autoVerifyIp)
            .putBoolean(KEY_BLOCK_NON_DNS_UDP, settings.blockNonDnsUdp)
            .putStringSet(KEY_BYPASSED_PACKAGES, settings.bypassedPackages)
            .apply()
    }

    fun loadSelectedServerId(): String? = prefs.getString(KEY_SELECTED_SERVER_ID, null)

    fun saveSelectedServerId(id: String?) {
        prefs.edit().putString(KEY_SELECTED_SERVER_ID, id).apply()
    }

    fun loadCustomServers(): List<VpnServer> =
        decodeServerList(prefs.getString(KEY_CUSTOM_SERVERS, null), isCustomDefault = true)

    fun saveCustomServers(servers: List<VpnServer>) {
        prefs.edit().putString(KEY_CUSTOM_SERVERS, encodeServerList(servers)).apply()
    }

    fun loadCachedPublicServers(): List<VpnServer> =
        decodeServerList(prefs.getString(KEY_PUBLIC_SERVERS_CACHE, null), isCustomDefault = false)

    fun saveCachedPublicServers(servers: List<VpnServer>) {
        prefs.edit()
            .putString(KEY_PUBLIC_SERVERS_CACHE, encodeServerList(servers))
            .putLong(KEY_PUBLIC_FETCH_MS, System.currentTimeMillis())
            .apply()
    }

    fun getLastPublicFetchMs(): Long = prefs.getLong(KEY_PUBLIC_FETCH_MS, 0L)

    private fun encodeServerList(servers: List<VpnServer>): String {
        val arr = JSONArray()
        servers.forEach { s ->
            val obj = JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("host", s.host)
                put("port", s.port)
                put("protocol", s.protocol.name)
                put("countryCode", s.countryCode)
                put("countryName", s.countryName)
                put("city", s.city)
                put("username", s.username)
                put("password", s.password)
                if (s.latencyMs != null) put("latencyMs", s.latencyMs)
                if (s.isReachable != null) put("isReachable", s.isReachable)
                put("isCustom", s.isCustom)
                put("source", s.source)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeServerList(raw: String?, isCustomDefault: Boolean): List<VpnServer> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val host = o.optString("host").trim()
                    val port = o.optInt("port", -1)
                    if (host.isEmpty() || port !in 1..65535) continue
                    val protoName = o.optString("protocol", ProxyProtocol.SOCKS5.name)
                    val protocol = runCatching { ProxyProtocol.valueOf(protoName) }
                        .getOrDefault(ProxyProtocol.SOCKS5)
                    add(
                        VpnServer(
                            id = o.optString("id", "$protocol:$host:$port"),
                            name = o.optString("name", host),
                            host = host,
                            port = port,
                            protocol = protocol,
                            countryCode = o.optString("countryCode", ""),
                            countryName = o.optString("countryName", ""),
                            city = o.optString("city", ""),
                            username = o.optString("username", ""),
                            password = o.optString("password", ""),
                            latencyMs = if (o.has("latencyMs") && !o.isNull("latencyMs")) o.optInt("latencyMs") else null,
                            isReachable = if (o.has("isReachable") && !o.isNull("isReachable")) o.optBoolean("isReachable") else null,
                            isCustom = o.optBoolean("isCustom", isCustomDefault),
                            source = o.optString("source", if (isCustomDefault) "Custom" else "Live Directory")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "aerotunnel_prefs"
        private const val KEY_DNS_PROVIDER = "dns_provider"
        private const val KEY_MTU = "mtu"
        private const val KEY_AUTO_VERIFY_IP = "auto_verify_ip"
        private const val KEY_BLOCK_NON_DNS_UDP = "block_non_dns_udp"
        private const val KEY_BYPASSED_PACKAGES = "bypassed_packages"
        private const val KEY_SELECTED_SERVER_ID = "selected_server_id"
        private const val KEY_CUSTOM_SERVERS = "custom_servers"
        private const val KEY_PUBLIC_SERVERS_CACHE = "public_servers_cache"
        private const val KEY_PUBLIC_FETCH_MS = "public_fetch_ms"
    }
}
