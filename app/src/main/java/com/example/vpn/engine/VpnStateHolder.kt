package com.example.vpn.engine

import com.example.vpn.model.ConnectionState
import com.example.vpn.model.IpInfo
import com.example.vpn.model.LogEntry
import com.example.vpn.model.LogLevel
import com.example.vpn.model.TunnelStats
import com.example.vpn.model.VpnRuntimeStatus
import com.example.vpn.model.VpnServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared singleton reactive state bridging [AeroVpnService] and the Compose UI.
 */
object VpnStateHolder {
    private val _status = MutableStateFlow(VpnRuntimeStatus())
    val status: StateFlow<VpnRuntimeStatus> = _status.asStateFlow()

    fun setConnecting(server: VpnServer, dnsIp: String) {
        _status.update {
            it.copy(
                state = ConnectionState.CONNECTING,
                activeServer = server,
                errorMessage = null,
                tunnelIp = null,
                activeDnsIp = dnsIp,
                stats = TunnelStats()
            )
        }
        addLog(LogLevel.INFO, "Connecting to ${server.name} (${server.protocol.displayName} ${server.endpoint})…")
    }

    fun setConnected(server: VpnServer, dnsIp: String) {
        _status.update {
            it.copy(
                state = ConnectionState.CONNECTED,
                activeServer = server,
                connectedSinceMillis = System.currentTimeMillis(),
                errorMessage = null,
                activeDnsIp = dnsIp
            )
        }
        addLog(LogLevel.OK, "TUN interface active (10.88.0.2/32) · DNS $dnsIp")
    }

    fun setDisconnected(message: String? = null) {
        _status.update {
            it.copy(
                state = ConnectionState.DISCONNECTED,
                connectedSinceMillis = 0L,
                errorMessage = null,
                tunnelIp = null,
                stats = TunnelStats()
            )
        }
        addLog(LogLevel.INFO, message ?: "Tunnel closed cleanly.")
    }

    fun setError(message: String) {
        _status.update {
            it.copy(
                state = ConnectionState.ERROR,
                connectedSinceMillis = 0L,
                errorMessage = message,
                stats = TunnelStats()
            )
        }
        addLog(LogLevel.ERROR, message)
    }

    fun updateStats(
        bytesIn: Long,
        bytesOut: Long,
        downBps: Long,
        upBps: Long,
        activeSessions: Int,
        dnsRelayed: Long
    ) {
        _status.update { current ->
            val newDownHist = (current.stats.downloadHistory.drop(1) + downBps)
            val newUpHist = (current.stats.uploadHistory.drop(1) + upBps)
            current.copy(
                stats = TunnelStats(
                    bytesIn = bytesIn,
                    bytesOut = bytesOut,
                    downloadBps = downBps,
                    uploadBps = upBps,
                    activeTcpSessions = activeSessions,
                    dnsQueriesRelayed = dnsRelayed,
                    downloadHistory = newDownHist,
                    uploadHistory = newUpHist
                )
            )
        }
    }

    fun setDirectIp(info: IpInfo?) {
        _status.update { it.copy(directIp = info) }
    }

    fun setTunnelIp(info: IpInfo?) {
        _status.update { it.copy(tunnelIp = info) }
    }

    fun setCheckingIp(checking: Boolean) {
        _status.update { it.copy(isCheckingIp = checking) }
    }

    fun addLog(level: LogLevel, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, message)
        _status.update { current ->
            val updated = (listOf(entry) + current.logs).take(60)
            current.copy(logs = updated)
        }
    }

    fun clearLogs() {
        _status.update { it.copy(logs = emptyList()) }
    }
}
