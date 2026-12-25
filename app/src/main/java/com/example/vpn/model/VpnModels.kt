package com.example.vpn.model

import java.util.Base64

enum class VpnProtocol(val displayName: String, val badge: String) {
    WIREGUARD("WireGuard", "WIREGUARD"),
    OPENVPN("OpenVPN", "OPENVPN")
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class DnsProvider(val label: String, val ip: String, val description: String) {
    CLOUDFLARE("Cloudflare", "1.1.1.1", "Fast privacy-first DNS"),
    GOOGLE("Google DNS", "8.8.8.8", "Global reliable resolution"),
    QUAD9("Quad9", "9.9.9.9", "Malware-blocking resolver"),
    ADGUARD("AdGuard", "94.140.14.14", "Blocks ads & trackers")
}

data class VpnServer(
    val id: String,
    val name: String,
    val protocol: VpnProtocol = VpnProtocol.WIREGUARD,
    val countryCode: String,
    val countryName: String,
    val city: String = "",
    val endpoint: String,
    // WireGuard fields
    val privateKey: String = "",
    val serverPublicKey: String = "",
    val presharedKey: String = "",
    val clientAddress: String = "10.0.0.2/32",
    val dns: String = "1.1.1.1, 8.8.8.8",
    val allowedIps: String = "0.0.0.0/0, ::/0",
    val mtu: Int = 1420,
    val persistentKeepalive: Int = 25,
    // OpenVPN fields
    val ovpnConfig: String = "",
    val ovpnTransport: String = "UDP",
    // Runtime state
    val latencyMs: Int? = null,
    val isOnline: Boolean? = null,
    val isCustom: Boolean = false
) {
    val flagEmoji: String get() = countryCodeToFlag(countryCode)

    val host: String
        get() {
            val trimmed = endpoint.trim()
            return if (trimmed.startsWith("[")) {
                trimmed.substringAfter("[").substringBefore("]")
            } else {
                trimmed.substringBeforeLast(":")
            }
        }

    val port: Int?
        get() = endpoint.trim().substringAfterLast(":", "").toIntOrNull()
            ?.takeIf { it in 1..65535 }

    val isConfigured: Boolean
        get() {
            val h = host.trim()
            val p = port
            if (h.isEmpty() || p == null) return false
            if (h.contains("YOUR_", ignoreCase = true) || h.contains("REPLACE_", ignoreCase = true)) {
                return false
            }
            return when (protocol) {
                VpnProtocol.WIREGUARD -> isValidWireGuardKey(privateKey) && isValidWireGuardKey(serverPublicKey)
                VpnProtocol.OPENVPN -> isValidOpenVpnConfig(ovpnConfig)
            }
        }

    fun toWireGuardConfigText(
        dnsOverride: String? = null,
        mtuOverride: Int? = null,
        excludedPackages: Set<String> = emptySet()
    ): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = ${privateKey.trim()}")
        appendLine("Address = ${clientAddress.trim()}")
        val dnsValue = dnsOverride?.takeIf { it.isNotBlank() } ?: dns.trim()
        if (dnsValue.isNotBlank()) appendLine("DNS = $dnsValue")
        val finalMtu = mtuOverride ?: mtu
        if (finalMtu in 1280..1500) appendLine("MTU = $finalMtu")
        if (excludedPackages.isNotEmpty()) {
            appendLine("ExcludedApplications = ${excludedPackages.sorted().joinToString(", ")}")
        }
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = ${serverPublicKey.trim()}")
        if (presharedKey.isNotBlank()) appendLine("PresharedKey = ${presharedKey.trim()}")
        appendLine("Endpoint = ${endpoint.trim()}")
        appendLine("AllowedIPs = ${allowedIps.trim().ifBlank { "0.0.0.0/0, ::/0" }}")
        if (persistentKeepalive > 0) appendLine("PersistentKeepalive = $persistentKeepalive")
    }
}

fun isValidWireGuardKey(key: String): Boolean {
    val clean = key.trim()
    if (clean.length != 44 || !clean.endsWith("=")) return false
    if (clean.contains("YOUR_", ignoreCase = true) || clean.contains("REPLACE_", ignoreCase = true)) {
        return false
    }
    return runCatching { Base64.getDecoder().decode(clean).size == 32 }.getOrDefault(false)
}

fun isValidOpenVpnConfig(rawText: String): Boolean {
    val clean = rawText.trim()
    if (clean.length < 40) return false
    if (clean.contains("YOUR_", ignoreCase = true) || clean.contains("REPLACE_", ignoreCase = true)) {
        return false
    }
    val hasRemote = clean.lineSequence().any { line ->
        line.trim().startsWith("remote ", ignoreCase = true)
    }
    val hasCertOrCa = clean.contains("<ca>", ignoreCase = true) ||
        clean.contains("BEGIN CERTIFICATE", ignoreCase = true)
    return hasRemote && hasCertOrCa
}

/**
 * Parses a standard WireGuard .conf text block into a [VpnServer].
 */
fun parseWireGuardConfig(
    rawText: String,
    name: String,
    countryCode: String,
    countryName: String,
    city: String = "",
    id: String
): Result<VpnServer> {
    var privateKey = ""
    var clientAddress = "10.0.0.2/32"
    var dns = "1.1.1.1, 8.8.8.8"
    var mtu = 1420
    var publicKey = ""
    var presharedKey = ""
    var endpoint = ""
    var allowedIps = "0.0.0.0/0, ::/0"
    var keepalive = 25

    var section = ""
    rawText.lineSequence().forEach { line ->
        val clean = line.substringBefore('#').trim()
        if (clean.isEmpty()) return@forEach
        when {
            clean.equals("[Interface]", ignoreCase = true) -> section = "interface"
            clean.equals("[Peer]", ignoreCase = true) -> section = "peer"
            '=' in clean -> {
                val k = clean.substringBefore('=').trim().lowercase()
                val v = clean.substringAfter('=').trim()
                if (section == "interface") {
                    when (k) {
                        "privatekey" -> privateKey = v
                        "address" -> clientAddress = v
                        "dns" -> dns = v
                        "mtu" -> mtu = v.toIntOrNull()?.coerceIn(1280, 1500) ?: 1420
                    }
                } else if (section == "peer") {
                    when (k) {
                        "publickey" -> publicKey = v
                        "presharedkey" -> presharedKey = v
                        "endpoint" -> endpoint = v
                        "allowedips" -> allowedIps = v
                        "persistentkeepalive" -> keepalive = v.toIntOrNull() ?: 25
                    }
                }
            }
        }
    }

    if (!isValidWireGuardKey(privateKey)) {
        return Result.failure(IllegalArgumentException("Invalid or missing [Interface] PrivateKey."))
    }
    if (!isValidWireGuardKey(publicKey)) {
        return Result.failure(IllegalArgumentException("Invalid or missing [Peer] PublicKey."))
    }
    if (endpoint.isBlank() || !endpoint.contains(':')) {
        return Result.failure(IllegalArgumentException("Invalid or missing [Peer] Endpoint (host:port)."))
    }
    val port = endpoint.substringAfterLast(':').toIntOrNull()
    if (port == null || port !in 1..65535) {
        return Result.failure(IllegalArgumentException("Endpoint port must be between 1 and 65535."))
    }

    return Result.success(
        VpnServer(
            id = id,
            name = name.trim().ifBlank { endpoint },
            protocol = VpnProtocol.WIREGUARD,
            countryCode = countryCode.trim().uppercase(),
            countryName = countryName.trim().ifBlank { "Custom" },
            city = city.trim(),
            endpoint = endpoint,
            privateKey = privateKey,
            serverPublicKey = publicKey,
            presharedKey = presharedKey,
            clientAddress = clientAddress,
            dns = dns,
            allowedIps = allowedIps,
            mtu = mtu,
            persistentKeepalive = keepalive,
            isCustom = true
        )
    )
}

/**
 * Parses a standard OpenVPN .ovpn profile text block into a [VpnServer].
 */
fun parseOpenVpnConfig(
    rawText: String,
    name: String,
    countryCode: String,
    countryName: String,
    city: String = "",
    id: String
): Result<VpnServer> {
    val clean = rawText.trim()
    if (clean.isEmpty()) {
        return Result.failure(IllegalArgumentException("Paste or pick a valid .ovpn profile."))
    }

    var host = ""
    var port = 1194
    var proto = "UDP"

    clean.lineSequence().forEach { line ->
        val trimmed = line.substringBefore('#').substringBefore(';').trim()
        if (trimmed.isEmpty()) return@forEach
        val parts = trimmed.split(Regex("\\s+"))
        when (parts[0].lowercase()) {
            "remote" -> {
                if (host.isEmpty() && parts.size >= 2) {
                    host = parts[1].trim()
                    if (parts.size >= 3) {
                        parts[2].toIntOrNull()?.takeIf { it in 1..65535 }?.let { port = it }
                    }
                    if (parts.size >= 4) {
                        proto = parts[3].uppercase().take(3)
                    }
                }
            }
            "proto" -> {
                if (parts.size >= 2) {
                    proto = if (parts[1].contains("tcp", ignoreCase = true)) "TCP" else "UDP"
                }
            }
        }
    }

    if (host.isEmpty()) {
        return Result.failure(IllegalArgumentException("Missing 'remote <host> <port>' line in .ovpn file."))
    }
    if (!clean.contains("<ca>", ignoreCase = true) && !clean.contains("BEGIN CERTIFICATE", ignoreCase = true)) {
        return Result.failure(IllegalArgumentException("OpenVPN profile should include an inline <ca> certificate."))
    }

    return Result.success(
        VpnServer(
            id = id,
            name = name.trim().ifBlank { "$host:$port" },
            protocol = VpnProtocol.OPENVPN,
            countryCode = countryCode.trim().uppercase(),
            countryName = countryName.trim().ifBlank { "Custom" },
            city = city.trim(),
            endpoint = "$host:$port",
            ovpnConfig = clean,
            ovpnTransport = proto,
            isCustom = true
        )
    )
}

data class IpInfo(
    val ip: String,
    val country: String = "",
    val countryCode: String = "",
    val city: String = "",
    val isp: String = "",
    val checkedAtMillis: Long = System.currentTimeMillis()
) {
    val flagEmoji: String get() = countryCodeToFlag(countryCode)
    val locationLabel: String
        get() = listOf(city, country).filter { it.isNotBlank() }.joinToString(", ")
            .ifBlank { "Unknown location" }
}

data class TunnelStats(
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L,
    val downloadBps: Long = 0L,
    val uploadBps: Long = 0L,
    val latestHandshakeMs: Long = 0L,
    val downloadHistory: List<Long> = List(24) { 0L },
    val uploadHistory: List<Long> = List(24) { 0L }
)

data class LogEntry(
    val timestampMillis: Long,
    val level: LogLevel,
    val message: String
)

enum class LogLevel { INFO, OK, WARN, ERROR }

data class VpnRuntimeStatus(
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val activeServer: VpnServer? = null,
    val connectedSinceMillis: Long = 0L,
    val errorMessage: String? = null,
    val stats: TunnelStats = TunnelStats(),
    val directIp: IpInfo? = null,
    val tunnelIp: IpInfo? = null,
    val isCheckingIp: Boolean = false,
    val logs: List<LogEntry> = emptyList(),
    val activeDnsIp: String = DnsProvider.CLOUDFLARE.ip
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isMessagingOrBrowser: Boolean = false
)

data class VpnSettings(
    val dnsProvider: DnsProvider = DnsProvider.CLOUDFLARE,
    val mtu: Int = 1420,
    val autoVerifyIp: Boolean = true,
    val bypassedPackages: Set<String> = emptySet()
)

fun countryCodeToFlag(rawCode: String): String {
    val code = rawCode.trim().uppercase()
    if (code.length != 2 || code.any { it !in 'A'..'Z' }) return "🌐"
    val first = 0x1F1E6 + (code[0] - 'A')
    val second = 0x1F1E6 + (code[1] - 'A')
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}

fun formatSpeed(bps: Long): String {
    if (bps < 1024L) return "$bps B/s"
    val kbps = bps / 1024.0
    if (kbps < 1024.0) return String.format(java.util.Locale.US, "%.1f KB/s", kbps)
    val mbps = kbps / 1024.0
    return String.format(java.util.Locale.US, "%.2f MB/s", mbps)
}

fun formatDuration(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
}
