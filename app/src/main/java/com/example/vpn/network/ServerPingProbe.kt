package com.example.vpn.network

import com.example.vpn.model.VpnServer
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.util.regex.Pattern
import kotlin.math.roundToInt

/**
 * Measures REAL ICMP ping latency in milliseconds to a WireGuard server endpoint host.
 * Returns null if the server is unconfigured, offline, or times out.
 */
object ServerPingProbe {

    private val TIME_PATTERN = Pattern.compile("time=([0-9]+(?:\\.[0-9]+)?)\\s*ms")

    fun measurePingMs(server: VpnServer, timeoutSec: Int = 2): Int? {
        if (!server.isConfigured) return null
        val host = server.host.trim()
        if (host.isEmpty()) return null

        // Primary: real system ICMP ping to capture exact RTT in ms
        val icmpMs = runSystemPing(host, timeoutSec)
        if (icmpMs != null) return icmpMs.coerceAtLeast(1)

        // Fallback: Java InetAddress reachability check
        return try {
            val startNs = System.nanoTime()
            val reachable = InetAddress.getByName(host).isReachable(timeoutSec * 1000)
            if (reachable) {
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun runSystemPing(host: String, timeoutSec: Int): Int? {
        var process: Process? = null
        return try {
            process = ProcessBuilder(
                "/system/bin/ping",
                "-c", "1",
                "-W", timeoutSec.toString(),
                host
            ).redirectErrorStream(true).start()

            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val output = reader.readText()
            val exitCode = process.waitFor()
            if (exitCode != 0) return null

            val matcher = TIME_PATTERN.matcher(output)
            if (matcher.find()) {
                matcher.group(1)?.toFloatOrNull()?.roundToInt()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { process?.destroy() }
        }
    }
}
