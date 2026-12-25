package com.example.vpn.engine

import android.content.Context
import android.net.TrafficStats
import com.example.vpn.data.VpnPreferences
import com.example.vpn.model.LogLevel
import com.example.vpn.model.VpnServer
import com.example.vpn.network.IpLookupClient
import com.tim.basevpn.vpn.api.VpnClientApiFactory
import com.tim.basevpn.vpn.api.VpnClientApiHandle
import com.tim.basevpn.vpn.api.VpnConfig
import com.tim.basevpn.vpn.api.VpnState
import com.tim.openvpn.OpenVpnProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages real OpenVPN 3 (`libovpn3.so`) connections using `io.github.tim06:vpnprotocols-openvpn`.
 * Observes real IPC tunnel state transitions, tracks live byte throughput via [TrafficStats],
 * and verifies the exit IP once connected.
 */
class OpenVpnController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var handle: VpnClientApiHandle? = null
    private var stateObserverJob: Job? = null
    private var statsJob: Job? = null
    private var activeServer: VpnServer? = null
    private var userRequestedConnection = false

    private fun ensureHandle(): VpnClientApiHandle {
        return handle ?: VpnClientApiFactory.createAppScoped(
            appContext,
            OpenVpnProtocol.descriptor
        ).also { created ->
            handle = created
            startObservingState(created)
        }
    }

    private fun startObservingState(apiHandle: VpnClientApiHandle) {
        stateObserverJob?.cancel()
        stateObserverJob = scope.launch {
            apiHandle.api.observeState().collect { vpnState ->
                val server = activeServer
                val settings = VpnPreferences(appContext).loadSettings()
                when (vpnState.status) {
                    VpnState.Status.CONNECTING_IPC,
                    VpnState.Status.CONNECTING -> {
                        if (server != null && userRequestedConnection) {
                            VpnStateHolder.setConnecting(server, settings.dnsProvider.ip)
                        }
                    }

                    VpnState.Status.CONNECTED -> {
                        if (server != null) {
                            VpnStateHolder.setConnected(server, settings.dnsProvider.ip)
                            startTrafficPolling()
                            if (settings.autoVerifyIp) {
                                launchVerifyExitIp()
                            }
                        }
                    }

                    VpnState.Status.DISCONNECTING -> {
                        stopTrafficPolling()
                    }

                    VpnState.Status.DISCONNECTED -> {
                        stopTrafficPolling()
                        if (userRequestedConnection) {
                            userRequestedConnection = false
                            VpnStateHolder.setDisconnected("OpenVPN tunnel disconnected.")
                        }
                    }
                }
            }
        }
    }

    fun connect(server: VpnServer) {
        if (!server.isConfigured) {
            VpnStateHolder.setError("OpenVPN profile for ${server.name} is not configured yet.")
            return
        }
        val settings = VpnPreferences(appContext).loadSettings()
        activeServer = server
        userRequestedConnection = true
        VpnStateHolder.setConnecting(server, settings.dnsProvider.ip)

        scope.launch {
            try {
                val apiHandle = ensureHandle()
                val ovpnPayload = server.ovpnConfig.trim()
                apiHandle.api.connect(VpnConfig(ovpnPayload), "kaladam_user_connect")
            } catch (e: Exception) {
                userRequestedConnection = false
                stopTrafficPolling()
                VpnStateHolder.setError("OpenVPN error: ${e.message ?: "failed to start tunnel"}")
            }
        }
    }

    fun disconnect() {
        stopTrafficPolling()
        userRequestedConnection = false
        val currentHandle = handle
        activeServer = null
        scope.launch {
            if (currentHandle != null) {
                runCatching { currentHandle.api.disconnect("kaladam_user_disconnect") }
            }
            VpnStateHolder.setDisconnected("OpenVPN disconnected by user.")
        }
    }

    private fun launchVerifyExitIp() {
        scope.launch {
            delay(1500L)
            VpnStateHolder.setCheckingIp(true)
            val exitIp = IpLookupClient.fetchCurrentIp()
            if (exitIp != null) {
                VpnStateHolder.setTunnelIp(exitIp)
                VpnStateHolder.addLog(
                    LogLevel.OK,
                    "OpenVPN exit IP verified: ${exitIp.ip} (${exitIp.locationLabel})"
                )
            } else {
                VpnStateHolder.addLog(
                    LogLevel.WARN,
                    "Exit IP check timed out. Confirm your .ovpn profile & credentials."
                )
            }
            VpnStateHolder.setCheckingIp(false)
        }
    }

    private fun startTrafficPolling() {
        statsJob?.cancel()
        val baseRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val baseTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        statsJob = scope.launch {
            var prevRx = baseRx
            var prevTx = baseTx
            val connectedAt = System.currentTimeMillis()
            while (isActive) {
                delay(1000L)
                val nowRx = TrafficStats.getTotalRxBytes().coerceAtLeast(baseRx)
                val nowTx = TrafficStats.getTotalTxBytes().coerceAtLeast(baseTx)
                val downBps = (nowRx - prevRx).coerceAtLeast(0L)
                val upBps = (nowTx - prevTx).coerceAtLeast(0L)
                prevRx = nowRx
                prevTx = nowTx
                VpnStateHolder.updateStats(
                    bytesIn = (nowRx - baseRx).coerceAtLeast(0L),
                    bytesOut = (nowTx - baseTx).coerceAtLeast(0L),
                    downBps = downBps,
                    upBps = upBps,
                    latestHandshakeMs = connectedAt
                )
            }
        }
    }

    private fun stopTrafficPolling() {
        statsJob?.cancel()
        statsJob = null
    }

    fun release() {
        stopTrafficPolling()
        stateObserverJob?.cancel()
        runCatching { handle?.close() }
        handle = null
    }
}
