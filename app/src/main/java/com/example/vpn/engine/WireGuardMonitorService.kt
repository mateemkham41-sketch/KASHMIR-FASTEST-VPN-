package com.example.vpn.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.vpn.data.VpnPreferences
import com.example.vpn.model.LogLevel
import com.example.vpn.model.VpnServer
import com.example.vpn.model.formatSpeed
import com.example.vpn.network.IpLookupClient
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Manages the real WireGuard [GoBackend] encrypted tunnel, polls live RX/TX
 * statistics, keeps a persistent status notification with Disconnect action,
 * and verifies the real exit IP once the tunnel comes up.
 */
class WireGuardMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var backend: GoBackend? = null
    private var activeTunnel: ManagedTunnel? = null
    private var statsJob: Job? = null
    private var lastNotificationUpdateMs = 0L

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        backend = GoBackend(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopWireGuard("Disconnected by user.")
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val server = extractServer(intent)
                if (server == null || !server.isConfigured) {
                    VpnStateHolder.setError("Server is not configured with real WireGuard keys and endpoint.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startWireGuard(server)
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun startWireGuard(server: VpnServer) {
        val prefs = VpnPreferences(applicationContext)
        val settings = prefs.loadSettings()
        val dnsIp = settings.dnsProvider.ip

        VpnStateHolder.setConnecting(server, dnsIp)
        startForegroundSafe(
            buildNotification(
                title = getString(R.string.vpn_notification_connecting, server.name),
                content = "WireGuard · ${server.endpoint}"
            )
        )

        statsJob?.cancel()
        scope.launch {
            try {
                // Bring down any previously active tunnel cleanly
                val currentBackend = backend ?: GoBackend(applicationContext).also { backend = it }
                activeTunnel?.let { prev ->
                    runCatching { currentBackend.setState(prev, Tunnel.State.DOWN, null) }
                }

                val configText = server.toWireGuardConfigText(
                    dnsOverride = dnsIp,
                    mtuOverride = settings.mtu,
                    excludedPackages = settings.bypassedPackages
                )
                val parsedConfig = Config.parse(
                    ByteArrayInputStream(configText.toByteArray(StandardCharsets.UTF_8))
                )

                val tunnelName = sanitizeTunnelName(server.id)
                val tunnel = ManagedTunnel(tunnelName) { state ->
                    if (state == Tunnel.State.DOWN && activeTunnel?.name == tunnelName) {
                        statsJob?.cancel()
                    }
                }
                activeTunnel = tunnel

                val newState = currentBackend.setState(tunnel, Tunnel.State.UP, parsedConfig)
                if (newState != Tunnel.State.UP) {
                    VpnStateHolder.setError("WireGuard backend did not transition to UP.")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@launch
                }

                VpnStateHolder.setConnected(server, dnsIp)
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        title = getString(R.string.vpn_notification_connected, server.name),
                        content = "WireGuard encrypted · All traffic protected"
                    )
                )

                startStatsPolling(currentBackend, tunnel, server)

                // Verify real exit IP through the encrypted WireGuard tunnel
                if (settings.autoVerifyIp) {
                    delay(1400L)
                    VpnStateHolder.setCheckingIp(true)
                    val exitIp = IpLookupClient.fetchCurrentIp()
                    if (exitIp != null) {
                        VpnStateHolder.setTunnelIp(exitIp)
                        VpnStateHolder.addLog(
                            LogLevel.OK,
                            "Verified exit IP: ${exitIp.ip} (${exitIp.locationLabel})"
                        )
                    } else {
                        VpnStateHolder.addLog(
                            LogLevel.WARN,
                            "Exit IP check timed out. Confirm your server keys & handshake."
                        )
                    }
                    VpnStateHolder.setCheckingIp(false)
                }
            } catch (e: Exception) {
                VpnStateHolder.setError("WireGuard error: ${e.message ?: "failed to start tunnel"}")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startStatsPolling(backend: GoBackend, tunnel: ManagedTunnel, server: VpnServer) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var prevRx = 0L
            var prevTx = 0L
            while (isActive) {
                delay(1000L)
                runCatching {
                    val stats = backend.getStatistics(tunnel)
                    val rx = stats.totalRx()
                    val tx = stats.totalTx()
                    val downBps = (rx - prevRx).coerceAtLeast(0L)
                    val upBps = (tx - prevTx).coerceAtLeast(0L)
                    prevRx = rx
                    prevTx = tx

                    var latestHandshake = 0L
                    stats.peers().forEach { peerKey ->
                        val peerStats = stats.peer(peerKey)
                        val hs = peerStats?.latestHandshakeEpochMillis ?: 0L
                        if (hs > latestHandshake) latestHandshake = hs
                    }

                    VpnStateHolder.updateStats(rx, tx, downBps, upBps, latestHandshake)

                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs >= 2000L) {
                        lastNotificationUpdateMs = now
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                title = getString(R.string.vpn_notification_connected, server.name),
                                content = "↓ ${formatSpeed(downBps)} · ↑ ${formatSpeed(upBps)}"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun stopWireGuard(reason: String) {
        statsJob?.cancel()
        statsJob = null
        val t = activeTunnel
        val b = backend
        activeTunnel = null
        scope.launch {
            if (t != null && b != null) {
                runCatching { b.setState(t, Tunnel.State.DOWN, null) }
            }
        }
        VpnStateHolder.setDisconnected(reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        statsJob?.cancel()
        val t = activeTunnel
        val b = backend
        activeTunnel = null
        if (t != null && b != null) {
            runCatching { b.setState(t, Tunnel.State.DOWN, null) }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun sanitizeTunnelName(id: String): String {
        val cleaned = id.lowercase().replace(Regex("[^a-z0-9_=-]"), "_")
        return cleaned.take(15).ifBlank { "wg0" }
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, WireGuardMonitorService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this, 1, disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_check)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(
                R.drawable.ic_power,
                getString(R.string.vpn_notification_disconnect),
                disconnectPending
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun extractServer(intent: Intent): VpnServer? {
        val endpoint = intent.getStringExtra(EXTRA_ENDPOINT) ?: return null
        val privateKey = intent.getStringExtra(EXTRA_PRIVATE_KEY) ?: return null
        val serverPublicKey = intent.getStringExtra(EXTRA_SERVER_PUBLIC_KEY) ?: return null
        return VpnServer(
            id = intent.getStringExtra(EXTRA_ID) ?: "wg0",
            name = intent.getStringExtra(EXTRA_NAME) ?: endpoint,
            countryCode = intent.getStringExtra(EXTRA_COUNTRY_CODE) ?: "",
            countryName = intent.getStringExtra(EXTRA_COUNTRY_NAME) ?: "",
            city = intent.getStringExtra(EXTRA_CITY) ?: "",
            endpoint = endpoint,
            privateKey = privateKey,
            serverPublicKey = serverPublicKey,
            presharedKey = intent.getStringExtra(EXTRA_PRESHARED_KEY) ?: "",
            clientAddress = intent.getStringExtra(EXTRA_CLIENT_ADDRESS) ?: "10.0.0.2/32",
            dns = intent.getStringExtra(EXTRA_DNS) ?: "1.1.1.1, 8.8.8.8",
            allowedIps = intent.getStringExtra(EXTRA_ALLOWED_IPS) ?: "0.0.0.0/0, ::/0",
            mtu = intent.getIntExtra(EXTRA_MTU, 1420),
            persistentKeepalive = intent.getIntExtra(EXTRA_KEEPALIVE, 25),
            isCustom = intent.getBooleanExtra(EXTRA_IS_CUSTOM, false)
        )
    }

    private class ManagedTunnel(
        private val tunnelName: String,
        private val onChanged: (Tunnel.State) -> Unit
    ) : Tunnel {
        override fun getName(): String = tunnelName
        override fun onStateChange(newState: Tunnel.State) = onChanged(newState)
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.WG_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.WG_DISCONNECT"

        private const val EXTRA_ID = "extra_id"
        private const val EXTRA_NAME = "extra_name"
        private const val EXTRA_COUNTRY_CODE = "extra_country_code"
        private const val EXTRA_COUNTRY_NAME = "extra_country_name"
        private const val EXTRA_CITY = "extra_city"
        private const val EXTRA_ENDPOINT = "extra_endpoint"
        private const val EXTRA_PRIVATE_KEY = "extra_private_key"
        private const val EXTRA_SERVER_PUBLIC_KEY = "extra_server_public_key"
        private const val EXTRA_PRESHARED_KEY = "extra_preshared_key"
        private const val EXTRA_CLIENT_ADDRESS = "extra_client_address"
        private const val EXTRA_DNS = "extra_dns"
        private const val EXTRA_ALLOWED_IPS = "extra_allowed_ips"
        private const val EXTRA_MTU = "extra_mtu"
        private const val EXTRA_KEEPALIVE = "extra_keepalive"
        private const val EXTRA_IS_CUSTOM = "extra_is_custom"

        private const val CHANNEL_ID = "kaladam_wg_status"
        private const val NOTIFICATION_ID = 7702

        fun startConnect(context: Context, server: VpnServer) {
            val intent = Intent(context, WireGuardMonitorService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_ID, server.id)
                putExtra(EXTRA_NAME, server.name)
                putExtra(EXTRA_COUNTRY_CODE, server.countryCode)
                putExtra(EXTRA_COUNTRY_NAME, server.countryName)
                putExtra(EXTRA_CITY, server.city)
                putExtra(EXTRA_ENDPOINT, server.endpoint)
                putExtra(EXTRA_PRIVATE_KEY, server.privateKey)
                putExtra(EXTRA_SERVER_PUBLIC_KEY, server.serverPublicKey)
                putExtra(EXTRA_PRESHARED_KEY, server.presharedKey)
                putExtra(EXTRA_CLIENT_ADDRESS, server.clientAddress)
                putExtra(EXTRA_DNS, server.dns)
                putExtra(EXTRA_ALLOWED_IPS, server.allowedIps)
                putExtra(EXTRA_MTU, server.mtu)
                putExtra(EXTRA_KEEPALIVE, server.persistentKeepalive)
                putExtra(EXTRA_IS_CUSTOM, server.isCustom)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startDisconnect(context: Context) {
            val intent = Intent(context, WireGuardMonitorService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }
}
