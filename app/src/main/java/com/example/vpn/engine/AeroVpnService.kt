package com.example.vpn.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.vpn.data.VpnPreferences
import com.example.vpn.model.LogLevel
import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.model.formatSpeed
import com.example.vpn.network.IpLookupClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.InetAddress

class AeroVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var forwarder: TunPacketForwarder? = null
    private var activeServer: VpnServer? = null
    private var lastNotificationUpdateMs = 0L

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel("Disconnected by user.")
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val server = extractServer(intent)
                if (server == null) {
                    VpnStateHolder.setError("No server selected.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startTunnel(server)
                return START_STICKY
            }

            else -> {
                return START_NOT_STICKY
            }
        }
    }

    private fun startTunnel(server: VpnServer) {
        val prefs = VpnPreferences(applicationContext)
        val settings = prefs.loadSettings()
        val dnsIp = settings.dnsProvider.ip

        // Tear down any existing tunnel before starting new one
        cleanupTunnelOnly()
        activeServer = server
        VpnStateHolder.setConnecting(server, dnsIp)

        // Immediately enter foreground to comply with Android 14+ foreground service rules
        val initialNotification = buildNotification(
            title = getString(R.string.vpn_notification_connecting, server.name),
            content = "${server.protocol.displayName} · ${server.endpoint}"
        )
        startForegroundSafe(initialNotification)

        scope.launch {
            try {
                // Step 1: Verify real proxy handshake BEFORE routing device traffic into TUN
                VpnStateHolder.addLog(LogLevel.INFO, "Probing ${server.endpoint} handshake…")
                val latency = UpstreamProxyClient.probeServer(
                    server = server,
                    timeoutMs = 7000,
                    protectSocket = { socket -> protect(socket) }
                )
                if (latency == null) {
                    VpnStateHolder.setError("Server ${server.endpoint} did not respond to ${server.protocol.displayName} handshake.")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@launch
                }
                VpnStateHolder.addLog(LogLevel.OK, "Proxy handshake succeeded in ${latency} ms")

                // Step 2: Establish real Android TUN interface
                val builder = Builder()
                    .setSession("KALADAM FAST KASHMIR VPN · ${server.name}")
                    .setMtu(settings.mtu)
                    .addAddress(TUN_CLIENT_IP, 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer(dnsIp)
                    .addDnsServer("8.8.8.8")
                    .setBlocking(true)

                // Always exclude ourselves so upstream proxy sockets & IP checks never loop
                runCatching { builder.addDisallowedApplication(packageName) }

                // Apply user-configured Split Tunneling exclusions
                settings.bypassedPackages.forEach { pkg ->
                    if (pkg != packageName) {
                        runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }

                val pfd = builder.establish()
                if (pfd == null) {
                    VpnStateHolder.setError("Android denied TUN interface creation. Please re-grant VPN permission.")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@launch
                }
                tunInterface = pfd

                val dnsBytes = InetAddress.getByName(dnsIp).address
                val engine = TunPacketForwarder(
                    tunFd = pfd.fileDescriptor,
                    server = server,
                    dnsServerIpBytes = dnsBytes,
                    dnsServerIpString = dnsIp,
                    mtu = settings.mtu,
                    blockNonDnsUdp = settings.blockNonDnsUdp,
                    protectSocket = { socket -> protect(socket) },
                    onStatsUpdate = { bytesIn, bytesOut, downBps, upBps, sessions, dnsRelayed ->
                        VpnStateHolder.updateStats(bytesIn, bytesOut, downBps, upBps, sessions, dnsRelayed)
                        val now = System.currentTimeMillis()
                        if (now - lastNotificationUpdateMs >= 1800L) {
                            lastNotificationUpdateMs = now
                            val nm = getSystemService(NotificationManager::class.java)
                            nm.notify(
                                NOTIFICATION_ID,
                                buildNotification(
                                    title = getString(R.string.vpn_notification_connected, server.name),
                                    content = "↓ ${formatSpeed(downBps)} · ↑ ${formatSpeed(upBps)} · $sessions active"
                                )
                            )
                        }
                    },
                    onLog = { level, msg -> VpnStateHolder.addLog(level, msg) }
                )
                forwarder = engine
                engine.start()

                VpnStateHolder.setConnected(server, dnsIp)
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        title = getString(R.string.vpn_notification_connected, server.name),
                        content = "${server.protocol.displayName} · Routing websites & Telegram"
                    )
                )

                // Step 3: Verify real exit IP through the active proxy
                if (settings.autoVerifyIp) {
                    VpnStateHolder.setCheckingIp(true)
                    val exitIp = IpLookupClient.fetchExitIpViaProxy(server)
                    if (exitIp != null) {
                        VpnStateHolder.setTunnelIp(exitIp)
                        VpnStateHolder.addLog(
                            LogLevel.OK,
                            "Verified exit IP: ${exitIp.ip} (${exitIp.locationLabel})"
                        )
                    } else {
                        VpnStateHolder.addLog(
                            LogLevel.WARN,
                            "Tunnel is up, but exit IP check timed out. Tap Verify IP to retry."
                        )
                    }
                    VpnStateHolder.setCheckingIp(false)
                }
            } catch (e: Exception) {
                VpnStateHolder.setError("Tunnel error: ${e.message ?: "unexpected failure"}")
                cleanupTunnelOnly()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun stopTunnel(reason: String) {
        cleanupTunnelOnly()
        VpnStateHolder.setDisconnected(reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun cleanupTunnelOnly() {
        runCatching { forwarder?.stop() }
        forwarder = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        activeServer = null
    }

    override fun onRevoke() {
        stopTunnel("VPN permission revoked by system.")
        super.onRevoke()
        stopSelf()
    }

    override fun onDestroy() {
        cleanupTunnelOnly()
        scope.cancel()
        super.onDestroy()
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
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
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

        val disconnectIntent = Intent(this, AeroVpnService::class.java).apply {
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
        val host = intent.getStringExtra(EXTRA_HOST) ?: return null
        val port = intent.getIntExtra(EXTRA_PORT, -1)
        if (port !in 1..65535) return null
        val protocolName = intent.getStringExtra(EXTRA_PROTOCOL) ?: ProxyProtocol.SOCKS5.name
        val protocol = runCatching { ProxyProtocol.valueOf(protocolName) }.getOrDefault(ProxyProtocol.SOCKS5)
        return VpnServer(
            id = intent.getStringExtra(EXTRA_ID) ?: "$protocol:$host:$port",
            name = intent.getStringExtra(EXTRA_NAME) ?: host,
            host = host,
            port = port,
            protocol = protocol,
            countryCode = intent.getStringExtra(EXTRA_COUNTRY_CODE) ?: "",
            countryName = intent.getStringExtra(EXTRA_COUNTRY_NAME) ?: "",
            city = intent.getStringExtra(EXTRA_CITY) ?: "",
            username = intent.getStringExtra(EXTRA_USERNAME) ?: "",
            password = intent.getStringExtra(EXTRA_PASSWORD) ?: "",
            isCustom = intent.getBooleanExtra(EXTRA_IS_CUSTOM, false)
        )
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"

        private const val EXTRA_ID = "extra_id"
        private const val EXTRA_NAME = "extra_name"
        private const val EXTRA_HOST = "extra_host"
        private const val EXTRA_PORT = "extra_port"
        private const val EXTRA_PROTOCOL = "extra_protocol"
        private const val EXTRA_COUNTRY_CODE = "extra_country_code"
        private const val EXTRA_COUNTRY_NAME = "extra_country_name"
        private const val EXTRA_CITY = "extra_city"
        private const val EXTRA_USERNAME = "extra_username"
        private const val EXTRA_PASSWORD = "extra_password"
        private const val EXTRA_IS_CUSTOM = "extra_is_custom"

        private const val TUN_CLIENT_IP = "10.88.0.2"
        private const val CHANNEL_ID = "aerotunnel_vpn_status"
        private const val NOTIFICATION_ID = 7701

        fun startConnect(context: Context, server: VpnServer) {
            val intent = Intent(context, AeroVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_ID, server.id)
                putExtra(EXTRA_NAME, server.name)
                putExtra(EXTRA_HOST, server.host)
                putExtra(EXTRA_PORT, server.port)
                putExtra(EXTRA_PROTOCOL, server.protocol.name)
                putExtra(EXTRA_COUNTRY_CODE, server.countryCode)
                putExtra(EXTRA_COUNTRY_NAME, server.countryName)
                putExtra(EXTRA_CITY, server.city)
                putExtra(EXTRA_USERNAME, server.username)
                putExtra(EXTRA_PASSWORD, server.password)
                putExtra(EXTRA_IS_CUSTOM, server.isCustom)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startDisconnect(context: Context) {
            val intent = Intent(context, AeroVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }
}
