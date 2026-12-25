package com.example.vpn.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.vpn.data.VpnConfig
import com.example.vpn.data.VpnPreferences
import com.example.vpn.engine.OpenVpnController
import com.example.vpn.engine.VpnStateHolder
import com.example.vpn.engine.WireGuardMonitorService
import com.example.vpn.model.ConnectionState
import com.example.vpn.model.DnsProvider
import com.example.vpn.model.InstalledAppInfo
import com.example.vpn.model.LogLevel
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnRuntimeStatus
import com.example.vpn.model.VpnServer
import com.example.vpn.model.VpnSettings
import com.example.vpn.model.parseOpenVpnConfig
import com.example.vpn.model.parseWireGuardConfig
import com.example.vpn.network.IpLookupClient
import com.example.vpn.network.ServerPingProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

enum class ProtocolFilter(val label: String) {
    ALL("All Online"),
    WIREGUARD("WireGuard"),
    OPENVPN("OpenVPN")
}

data class AppUiState(
    val configServers: List<VpnServer> = emptyList(),
    val customServers: List<VpnServer> = emptyList(),
    val selectedServerId: String? = null,
    val isPingingServers: Boolean = false,
    val searchQuery: String = "",
    val protocolFilter: ProtocolFilter = ProtocolFilter.ALL,
    val settings: VpnSettings = VpnSettings(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val showAddServerDialog: Boolean = false,
    val addServerError: String? = null,
    val elapsedMillis: Long = 0L,
    val infoMessage: String? = null
) {
    val allServers: List<VpnServer>
        get() = configServers + customServers

    val configuredCount: Int
        get() = allServers.count { it.isConfigured }

    /**
     * Strictly hides offline and unconfigured servers, sorted by lowest real ping (ms) first.
     */
    val onlineServers: List<VpnServer>
        get() = allServers
            .filter { it.isConfigured && it.isOnline == true && it.latencyMs != null }
            .sortedBy { it.latencyMs ?: Int.MAX_VALUE }

    val offlineHiddenCount: Int
        get() = allServers.count { it.isConfigured && it.isOnline == false }

    val filteredOnlineServers: List<VpnServer>
        get() {
            val q = searchQuery.trim().lowercase(Locale.US)
            return onlineServers
                .filter { s ->
                    when (protocolFilter) {
                        ProtocolFilter.ALL -> true
                        ProtocolFilter.WIREGUARD -> s.protocol == VpnProtocol.WIREGUARD
                        ProtocolFilter.OPENVPN -> s.protocol == VpnProtocol.OPENVPN
                    }
                }
                .filter { s ->
                    if (q.isEmpty()) true
                    else s.name.lowercase(Locale.US).contains(q) ||
                        s.countryName.lowercase(Locale.US).contains(q) ||
                        s.city.lowercase(Locale.US).contains(q) ||
                        s.host.lowercase(Locale.US).contains(q) ||
                        s.protocol.displayName.lowercase(Locale.US).contains(q)
                }
        }

    val selectedServer: VpnServer?
        get() {
            val online = onlineServers
            if (online.isNotEmpty()) {
                return online.find { it.id == selectedServerId } ?: online.first()
            }
            return allServers.find { it.id == selectedServerId } ?: allServers.firstOrNull()
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = VpnPreferences(application)
    private val openVpnController = OpenVpnController(application)

    val vpnStatus: StateFlow<VpnRuntimeStatus> = VpnStateHolder.status
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnRuntimeStatus())

    private val _uiState = MutableStateFlow(
        AppUiState(
            configServers = VpnConfig.servers,
            customServers = prefs.loadCustomServers(),
            selectedServerId = prefs.loadSelectedServerId() ?: VpnConfig.servers.firstOrNull()?.id,
            settings = prefs.loadSettings()
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        startElapsedTicker()
        refreshIpStatus()
        loadInstalledApps()
        pingAllServers()
    }

    override fun onCleared() {
        openVpnController.release()
        super.onCleared()
    }

    private fun startElapsedTicker() {
        viewModelScope.launch {
            while (isActive) {
                val status = vpnStatus.value
                val elapsed = if (status.state == ConnectionState.CONNECTED && status.connectedSinceMillis > 0L) {
                    (System.currentTimeMillis() - status.connectedSinceMillis).coerceAtLeast(0L)
                } else 0L
                _uiState.update { it.copy(elapsedMillis = elapsed) }
                delay(1000L)
            }
        }
    }

    fun prepareVpnIntent(): Intent? = VpnService.prepare(getApplication())

    fun connectSelectedServer() {
        val server = _uiState.value.selectedServer
        if (server == null || !server.isConfigured) {
            _uiState.update {
                it.copy(
                    infoMessage = "Add your WireGuard keys or OpenVPN .ovpn in VpnConfig.kt (or tap + in Servers)."
                )
            }
            return
        }

        // Cleanly stop the opposite protocol if running
        val activeProtocol = vpnStatus.value.activeServer?.protocol
        if (vpnStatus.value.state == ConnectionState.CONNECTED || vpnStatus.value.state == ConnectionState.CONNECTING) {
            if (activeProtocol == VpnProtocol.WIREGUARD && server.protocol == VpnProtocol.OPENVPN) {
                WireGuardMonitorService.startDisconnect(getApplication())
            } else if (activeProtocol == VpnProtocol.OPENVPN && server.protocol == VpnProtocol.WIREGUARD) {
                openVpnController.disconnect()
            }
        }

        when (server.protocol) {
            VpnProtocol.WIREGUARD -> WireGuardMonitorService.startConnect(getApplication(), server)
            VpnProtocol.OPENVPN -> openVpnController.connect(server)
        }
    }

    fun disconnect() {
        when (vpnStatus.value.activeServer?.protocol) {
            VpnProtocol.OPENVPN -> openVpnController.disconnect()
            VpnProtocol.WIREGUARD -> WireGuardMonitorService.startDisconnect(getApplication())
            null -> {
                WireGuardMonitorService.startDisconnect(getApplication())
                openVpnController.disconnect()
            }
        }
    }

    fun selectServer(server: VpnServer) {
        prefs.saveSelectedServerId(server.id)
        _uiState.update { it.copy(selectedServerId = server.id) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateProtocolFilter(filter: ProtocolFilter) {
        _uiState.update { it.copy(protocolFilter = filter) }
    }

    fun clearInfoMessage() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    fun refreshIpStatus() {
        viewModelScope.launch {
            VpnStateHolder.setCheckingIp(true)
            val ip = withContext(Dispatchers.IO) { IpLookupClient.fetchCurrentIp() }
            if (ip != null) {
                if (vpnStatus.value.state == ConnectionState.CONNECTED) {
                    VpnStateHolder.setTunnelIp(ip)
                    VpnStateHolder.addLog(LogLevel.OK, "Exit IP verified: ${ip.ip} (${ip.locationLabel})")
                } else {
                    VpnStateHolder.setDirectIp(ip)
                }
            }
            VpnStateHolder.setCheckingIp(false)
        }
    }

    fun pingAllServers() {
        if (_uiState.value.isPingingServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPingingServers = true) }
            val snapshot = _uiState.value.allServers
            val semaphore = Semaphore(6)
            val results = withContext(Dispatchers.IO) {
                coroutineScope {
                    snapshot.map { server ->
                        async {
                            semaphore.withPermit {
                                val pingMs = ServerPingProbe.measurePingMs(server, timeoutSec = 2)
                                server.id to pingMs
                            }
                        }
                    }.awaitAll().toMap()
                }
            }

            _uiState.update { current ->
                val updatedConfig = current.configServers.map { s ->
                    if (!s.isConfigured) {
                        s.copy(latencyMs = null, isOnline = null)
                    } else {
                        val ms = results[s.id]
                        s.copy(latencyMs = ms, isOnline = ms != null)
                    }
                }
                val updatedCustom = current.customServers.map { s ->
                    if (!s.isConfigured) {
                        s.copy(latencyMs = null, isOnline = null)
                    } else {
                        val ms = results[s.id]
                        s.copy(latencyMs = ms, isOnline = ms != null)
                    }
                }

                val fastest = (updatedConfig + updatedCustom)
                    .filter { it.isConfigured && it.isOnline == true && it.latencyMs != null }
                    .minByOrNull { it.latencyMs ?: Int.MAX_VALUE }

                val currentSelection = (updatedConfig + updatedCustom).find { it.id == current.selectedServerId }
                val nextSelectedId = when {
                    currentSelection?.isOnline == true -> currentSelection.id
                    fastest != null -> fastest.id
                    else -> current.selectedServerId
                }
                if (nextSelectedId != current.selectedServerId) {
                    prefs.saveSelectedServerId(nextSelectedId)
                }

                current.copy(
                    configServers = updatedConfig,
                    customServers = updatedCustom,
                    selectedServerId = nextSelectedId,
                    isPingingServers = false
                )
            }

            val onlineCount = results.values.count { it != null }
            val configured = snapshot.count { it.isConfigured }
            if (configured > 0) {
                VpnStateHolder.addLog(
                    LogLevel.INFO,
                    "Ping check complete: $onlineCount / $configured servers online."
                )
            }
        }
    }

    fun setAddServerDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showAddServerDialog = visible, addServerError = null) }
    }

    fun importServerConfig(
        protocol: VpnProtocol,
        name: String,
        countryCode: String,
        rawText: String
    ): Boolean {
        val cc = countryCode.trim().uppercase(Locale.US).take(2)
        val countryName = if (cc.length == 2) {
            runCatching { Locale("", cc).getDisplayCountry(Locale.ENGLISH) }.getOrDefault(cc)
        } else "Custom"

        val parsed = when (protocol) {
            VpnProtocol.WIREGUARD -> parseWireGuardConfig(
                rawText = rawText,
                name = name,
                countryCode = cc,
                countryName = countryName,
                id = "wg_${UUID.randomUUID().toString().take(8)}"
            )

            VpnProtocol.OPENVPN -> parseOpenVpnConfig(
                rawText = rawText,
                name = name,
                countryCode = cc,
                countryName = countryName,
                id = "ovpn_${UUID.randomUUID().toString().take(8)}"
            )
        }
        return parsed.fold(
            onSuccess = { server ->
                _uiState.update { current ->
                    val updated = listOf(server) + current.customServers
                    prefs.saveCustomServers(updated)
                    prefs.saveSelectedServerId(server.id)
                    current.copy(
                        customServers = updated,
                        selectedServerId = server.id,
                        showAddServerDialog = false,
                        addServerError = null,
                        infoMessage = "Imported ${server.name} (${server.protocol.displayName})"
                    )
                }
                pingAllServers()
                true
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(addServerError = err.message ?: "Invalid ${protocol.displayName} config.")
                }
                false
            }
        )
    }

    fun deleteCustomServer(server: VpnServer) {
        if (!server.isCustom) return
        _uiState.update { current ->
            val updated = current.customServers.filterNot { it.id == server.id }
            prefs.saveCustomServers(updated)
            val nextSelected = if (current.selectedServerId == server.id) {
                (current.configServers + updated).firstOrNull()?.id
            } else current.selectedServerId
            prefs.saveSelectedServerId(nextSelected)
            current.copy(customServers = updated, selectedServerId = nextSelected)
        }
    }

    fun updateDnsProvider(provider: DnsProvider) {
        val updated = _uiState.value.settings.copy(dnsProvider = provider)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun updateMtu(mtu: Int) {
        val updated = _uiState.value.settings.copy(mtu = mtu)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun updateAutoVerifyIp(enabled: Boolean) {
        val updated = _uiState.value.settings.copy(autoVerifyIp = enabled)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun toggleAppBypass(packageName: String) {
        val currentSet = _uiState.value.settings.bypassedPackages
        val updatedSet = if (packageName in currentSet) currentSet - packageName else currentSet + packageName
        val updated = _uiState.value.settings.copy(bypassedPackages = updatedSet)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun clearLogs() {
        VpnStateHolder.clearLogs()
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true) }
            val apps = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val pm = app.packageManager
                val selfPkg = app.packageName
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = runCatching {
                    pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }.getOrDefault(emptyList())

                val highlights = setOf(
                    "org.telegram.messenger",
                    "org.telegram.plus",
                    "com.android.chrome",
                    "org.mozilla.firefox",
                    "com.brave.browser",
                    "com.opera.browser",
                    "com.whatsapp",
                    "com.instagram.android",
                    "com.twitter.android",
                    "com.discord"
                )
                resolved
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == selfPkg) return@mapNotNull null
                        val label = info.loadLabel(pm).toString().ifBlank { pkg }
                        InstalledAppInfo(
                            packageName = pkg,
                            appName = label,
                            isMessagingOrBrowser = pkg in highlights
                        )
                    }
                    .distinctBy { it.packageName }
                    .sortedWith(
                        compareByDescending<InstalledAppInfo> { it.isMessagingOrBrowser }
                            .thenBy { it.appName.lowercase(Locale.US) }
                    )
            }
            _uiState.update { it.copy(installedApps = apps, isLoadingApps = false) }
        }
    }
}
