package com.example.vpn.model

enum class ProxyProtocol(val displayName: String) {
    SOCKS5("SOCKS5"),
    HTTP_CONNECT("HTTP")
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
    val host: String,
    val port: Int,
    val protocol: ProxyProtocol,
    val countryCode: String,
    val countryName: String,
    val city: String = "",
    val username: String = "",
    val password: String = "",
    val latencyMs: Int? = null,
    val isReachable: Boolean? = null,
    val isCustom: Boolean = false,
    val source: String = "Live Directory"
) {
    val endpoint: String get() = "$host:$port"
    val hasAuth: Boolean get() = username.isNotEmpty()
    val flagEmoji: String get() = countryCodeToFlag(countryCode)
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
    val activeTcpSessions: Int = 0,
    val dnsQueriesRelayed: Long = 0L,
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
    val tunnelAddress: String = "10.88.0.2",
    val activeDnsIp: String = DnsProvider.CLOUDFLARE.ip
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isMessagingOrBrowser: Boolean = false
)

data class VpnSettings(
    val dnsProvider: DnsProvider = DnsProvider.CLOUDFLARE,
    val mtu: Int = 1440,
    val autoVerifyIp: Boolean = true,
    val bypassedPackages: Set<String> = emptySet(),
    val blockNonDnsUdp: Boolean = true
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
