package com.example.vpn.network

import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Fetches live public SOCKS5 and HTTP proxy nodes from open public directories.
 * Never invents fake servers — returns strictly live endpoints parsed from API responses.
 */
object PublicServerFetcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun fetchLiveServers(maxCount: Int = 36): Result<List<VpnServer>> {
        val collected = LinkedHashMap<String, VpnServer>()

        // Source 1: GeoNode public proxy directory (rich country/city/protocol metadata)
        runCatching {
            val url = "https://proxylist.geonode.com/api/proxy-list?limit=45&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5%2Chttp"
            fetchText(url)?.let { body ->
                parseGeoNode(body).forEach { server ->
                    collected.putIfAbsent(server.id, server)
                }
            }
        }

        // Source 2: Monosans curated live SOCKS5 JSON list (high availability fallback)
        if (collected.size < 16) {
            runCatching {
                val url = "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.json"
                fetchText(url)?.let { body ->
                    parseMonosans(body, ProxyProtocol.SOCKS5, maxTake = 24).forEach { server ->
                        collected.putIfAbsent(server.id, server)
                    }
                }
            }
        }

        // Source 3: ProxyScrape plain-text live SOCKS5 fallback
        if (collected.size < 12) {
            runCatching {
                val url = "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=socks5&timeout=5000&country=all&simplified=true"
                fetchText(url)?.let { body ->
                    parsePlainHostPort(body, ProxyProtocol.SOCKS5, maxTake = 24).forEach { server ->
                        collected.putIfAbsent(server.id, server)
                    }
                }
            }
        }

        return if (collected.isNotEmpty()) {
            Result.success(collected.values.take(maxCount))
        } else {
            Result.failure(
                IllegalStateException("Could not reach public proxy directories. Check internet or add your own server.")
            )
        }
    }

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AeroTunnel/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()
        }
    }

    private fun parseGeoNode(jsonText: String): List<VpnServer> {
        val data = JSONObject(jsonText).optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<VpnServer>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val host = item.optString("ip").trim()
            val port = item.optString("port").toIntOrNull() ?: continue
            if (host.isEmpty() || port !in 1..65535) continue

            val protos = item.optJSONArray("protocols") ?: continue
            var chosen: ProxyProtocol? = null
            for (p in 0 until protos.length()) {
                val value = protos.optString(p).lowercase(Locale.US)
                if (value == "socks5") {
                    chosen = ProxyProtocol.SOCKS5
                    break
                } else if (value == "http" || value == "https") {
                    chosen = ProxyProtocol.HTTP_CONNECT
                }
            }
            if (chosen == null) continue

            val cc = item.optString("country", "").uppercase(Locale.US)
            val countryName = countryCodeToName(cc)
            val city = item.optString("city", "").trim()
            val displayName = buildString {
                append(countryName.ifBlank { cc.ifBlank { "Global" } })
                if (city.isNotBlank()) append(" · ").append(city)
            }
            out.add(
                VpnServer(
                    id = "${chosen.name}:$host:$port",
                    name = displayName,
                    host = host,
                    port = port,
                    protocol = chosen,
                    countryCode = cc,
                    countryName = countryName,
                    city = city,
                    source = "GeoNode Live"
                )
            )
        }
        return out
    }

    private fun parseMonosans(jsonText: String, protocol: ProxyProtocol, maxTake: Int): List<VpnServer> {
        val arr = JSONArray(jsonText)
        val out = mutableListOf<VpnServer>()
        for (i in 0 until arr.length()) {
            if (out.size >= maxTake) break
            val item = arr.optJSONObject(i) ?: continue
            val host = item.optString("host").trim()
            val port = item.optInt("port", -1)
            if (host.isEmpty() || port !in 1..65535) continue
            val geo = item.optJSONObject("geolocation")
            val countryObj = geo?.optJSONObject("country")
            val cc = countryObj?.optString("iso_code", "")?.uppercase(Locale.US) ?: ""
            val names = countryObj?.optJSONObject("names")
            val countryName = names?.optString("en", "")?.ifBlank { countryCodeToName(cc) }
                ?: countryCodeToName(cc)
            val city = geo?.optJSONObject("city")?.optJSONObject("names")?.optString("en", "") ?: ""
            val displayName = buildString {
                append(countryName.ifBlank { "Global Node" })
                if (city.isNotBlank()) append(" · ").append(city)
            }
            out.add(
                VpnServer(
                    id = "${protocol.name}:$host:$port",
                    name = displayName,
                    host = host,
                    port = port,
                    protocol = protocol,
                    countryCode = cc,
                    countryName = countryName,
                    city = city,
                    source = "Monosans Live"
                )
            )
        }
        return out
    }

    private fun parsePlainHostPort(body: String, protocol: ProxyProtocol, maxTake: Int): List<VpnServer> {
        val out = mutableListOf<VpnServer>()
        body.lineSequence().forEach { line ->
            if (out.size >= maxTake) return out
            val trimmed = line.trim()
            val parts = trimmed.split(':')
            if (parts.size != 2) return@forEach
            val host = parts[0].trim()
            val port = parts[1].trim().toIntOrNull() ?: return@forEach
            if (host.isEmpty() || port !in 1..65535) return@forEach
            out.add(
                VpnServer(
                    id = "${protocol.name}:$host:$port",
                    name = "Node $host",
                    host = host,
                    port = port,
                    protocol = protocol,
                    countryCode = "",
                    countryName = "Public Pool",
                    source = "ProxyScrape Live"
                )
            )
        }
        return out
    }

    private fun countryCodeToName(code: String): String {
        if (code.length != 2) return ""
        return runCatching { Locale("", code).getDisplayCountry(Locale.ENGLISH) }
            .getOrDefault(code)
    }
}
