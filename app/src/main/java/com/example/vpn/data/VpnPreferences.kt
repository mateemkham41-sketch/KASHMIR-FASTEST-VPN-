package com.example.vpn.data

import android.content.Context
import com.example.vpn.model.DnsProvider
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.model.VpnSettings
import org.json.JSONArray
import org.json.JSONObject

class VpnPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): VpnSettings {
        val dnsName = prefs.getString(KEY_DNS_PROVIDER, DnsProvider.CLOUDFLARE.name)
        val dns = runCatching { DnsProvider.valueOf(dnsName ?: "") }.getOrDefault(DnsProvider.CLOUDFLARE)
        val mtu = prefs.getInt(KEY_MTU, 1420).coerceIn(1280, 1500)
        val autoVerify = prefs.getBoolean(KEY_AUTO_VERIFY_IP, true)
        val bypassed = prefs.getStringSet(KEY_BYPASSED_PACKAGES, emptySet())?.toSet() ?: emptySet()
        return VpnSettings(
            dnsProvider = dns,
            mtu = mtu,
            autoVerifyIp = autoVerify,
            bypassedPackages = bypassed
        )
    }

    fun saveSettings(settings: VpnSettings) {
        prefs.edit()
            .putString(KEY_DNS_PROVIDER, settings.dnsProvider.name)
            .putInt(KEY_MTU, settings.mtu)
            .putBoolean(KEY_AUTO_VERIFY_IP, settings.autoVerifyIp)
            .putStringSet(KEY_BYPASSED_PACKAGES, settings.bypassedPackages)
            .apply()
    }

    fun loadSelectedServerId(): String? = prefs.getString(KEY_SELECTED_SERVER_ID, null)

    fun saveSelectedServerId(id: String?) {
        prefs.edit().putString(KEY_SELECTED_SERVER_ID, id).apply()
    }

    fun loadCustomServers(): List<VpnServer> {
        val raw = prefs.getString(KEY_CUSTOM_SERVERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val endpoint = o.optString("endpoint").trim()
                    if (endpoint.isEmpty()) continue
                    val protoName = o.optString("protocol", VpnProtocol.WIREGUARD.name)
                    val protocol = runCatching { VpnProtocol.valueOf(protoName) }
                        .getOrDefault(VpnProtocol.WIREGUARD)
                    val privateKey = o.optString("privateKey").trim()
                    val serverPublicKey = o.optString("serverPublicKey").trim()
                    val ovpnConfig = o.optString("ovpnConfig").trim()
                    if (protocol == VpnProtocol.WIREGUARD && (privateKey.isEmpty() || serverPublicKey.isEmpty())) {
                        continue
                    }
                    if (protocol == VpnProtocol.OPENVPN && ovpnConfig.isEmpty()) {
                        continue
                    }
                    add(
                        VpnServer(
                            id = o.optString("id", "${protocol.name}:$endpoint"),
                            name = o.optString("name", endpoint),
                            protocol = protocol,
                            countryCode = o.optString("countryCode", ""),
                            countryName = o.optString("countryName", "Custom"),
                            city = o.optString("city", ""),
                            endpoint = endpoint,
                            privateKey = privateKey,
                            serverPublicKey = serverPublicKey,
                            presharedKey = o.optString("presharedKey", ""),
                            clientAddress = o.optString("clientAddress", "10.0.0.2/32"),
                            dns = o.optString("dns", "1.1.1.1, 8.8.8.8"),
                            allowedIps = o.optString("allowedIps", "0.0.0.0/0, ::/0"),
                            mtu = o.optInt("mtu", 1420).coerceIn(1280, 1500),
                            persistentKeepalive = o.optInt("persistentKeepalive", 25),
                            ovpnConfig = ovpnConfig,
                            ovpnTransport = o.optString("ovpnTransport", "UDP"),
                            isCustom = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomServers(servers: List<VpnServer>) {
        val arr = JSONArray()
        servers.forEach { s ->
            val obj = JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("protocol", s.protocol.name)
                put("countryCode", s.countryCode)
                put("countryName", s.countryName)
                put("city", s.city)
                put("endpoint", s.endpoint)
                put("privateKey", s.privateKey)
                put("serverPublicKey", s.serverPublicKey)
                put("presharedKey", s.presharedKey)
                put("clientAddress", s.clientAddress)
                put("dns", s.dns)
                put("allowedIps", s.allowedIps)
                put("mtu", s.mtu)
                put("persistentKeepalive", s.persistentKeepalive)
                put("ovpnConfig", s.ovpnConfig)
                put("ovpnTransport", s.ovpnTransport)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_CUSTOM_SERVERS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "kaladam_wg_prefs"
        private const val KEY_DNS_PROVIDER = "dns_provider"
        private const val KEY_MTU = "mtu"
        private const val KEY_AUTO_VERIFY_IP = "auto_verify_ip"
        private const val KEY_BYPASSED_PACKAGES = "bypassed_packages"
        private const val KEY_SELECTED_SERVER_ID = "selected_server_id"
        private const val KEY_CUSTOM_SERVERS = "custom_wg_servers"
    }
}
