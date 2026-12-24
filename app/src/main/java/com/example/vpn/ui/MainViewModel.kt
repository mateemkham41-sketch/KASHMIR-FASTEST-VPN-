package com.example.vpn.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.vpn.data.VpnPreferences
import com.example.vpn.engine.AeroVpnService
import com.example.vpn.engine.UpstreamProxyClient
import com.example.vpn.engine.VpnStateHolder
import com.example.vpn.model.ConnectionState
import com.example.vpn.model.DnsProvider
import com.example.vpn.model.InstalledAppInfo
import com.example.vpn.model.LogLevel
import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnRuntimeStatus
import com.example.vpn.model.VpnServer
import com.example.vpn.model.VpnSettings
import com.example.vpn.network.IpLookupClient
import com.example.vpn.network.PublicServerFetcher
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

enum class ServerFilter(val label: String) {
    ALL("All"),
    FASTEST("Online"),
    SOCKS5("SOCKS5"),
    HTTP("HTTP"),
    CUSTOM("Custom")
}

data class ProbeResult(
    val isTesting: Boolean = false,
    val latencyMs: Int? = null,
    val error: String? = null
)

data class AppUiState(
    val customServers: List<VpnServer> = emptyList(),
    val publicServers: List<VpnServer> = emptyList(),
    val selectedServerId: String? = null,
    val isFetchingServers: Boolean = false,
    val isTestingServers: Boolean = false,
    val serverError: String? = null,
    val lastFetchMillis: Long = 0L,
    val searchQuery: String = "",
    val activeFilter: ServerFilter = ServerFilter.ALL,
    val settings: VpnSettings = VpnSettings(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val showAddServerDialog: Boolean = false,
    val customProbeResult: ProbeResult = ProbeResult(),
    val elapsedMillis: Long = 0L,
    val infoMessage: String? = null
) {
    val allServers: List<VpnServer>
        get() = customServers + publicServers

    val selectedServer: VpnServer?
        get() {
            val all = allServers
            if (all.isEmpty()) return null
            return all.find { it.id == selectedServerId }
                ?: all.filter { it.isReachable == true }.minByOrNull { it.latencyMs ?: Int.MAX_VALUE }
                ?: all.first()
        }

    val filteredServers: List<VpnServer>
        get() {
            val q = searchQuery.trim().lowercase(Locale.US)
            return allServers
                .filter { server ->
                    when (activeFilter) {
                        ServerFilter.ALL -> true
                        ServerFilter.FASTEST -> server.isReachable == true
                        ServerFilter.SOCKS5 -> server.protocol == ProxyProtocol.SOCKS5
                        ServerFilter.HTTP -> server.protocol == ProxyProtocol.HTTP_CONNECT
                        ServerFilter.CUSTOM -> server.isCustom
                    }
                }
                .filter { server ->
                    if (q.isEmpty()) true
                    else server.name.lowercase(Locale.US).contains(q) ||
                        server.countryName.lowercase(Locale.US).contains(q) ||
                        server.host.lowercase(Locale.US).contains(q) ||
                        server.protocol.displayName.lowercase(Locale.US).contains(q)
                }
                .sortedWith(
                    compareByDescending<VpnServer> { it.isCustom }
                        .thenByDescending { it.isReachable == true }
                        .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                )
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = VpnPreferences(application)

    val vpnStatus: StateFlow<VpnRuntimeStatus> = VpnStateHolder.status
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnRuntimeStatus())

    private val _uiState = MutableStateFlow(
        AppUiState(
            customServers = prefs.loadCustomServers(),
            publicServers = prefs.loadCachedPublicServers(),
            selectedServerId = prefs.loadSelectedServerId(),
            lastFetchMillis = prefs.getLastPublicFetchMs(),
            settings = prefs.loadSettings()
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        startElapsedTicker()
        refreshDirectIp()
        loadInstalledApps()
        if (_uiState.value.publicServers.isEmpty()) {
            refreshLiveServers(autoProbe = true)
        }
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
        if (server == null) {
            _uiState.update {
                it.copy(infoMessage = "Refresh live servers or add a custom SOCKS5/HTTP server first.")
            }
            return
        }
        AeroVpnService.startConnect(getApplication(), server)
    }

    fun disconnect() {
        AeroVpnService.startDisconnect(getApplication())
    }

    fun selectServer(server: VpnServer) {
        prefs.saveSelectedServerId(server.id)
        _uiState.update { it.copy(selectedServerId = server.id) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateFilter(filter: ServerFilter) {
        _uiState.update { it.copy(activeFilter = filter) }
    }

    fun clearInfoMessage() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    fun refreshDirectIp() {
        viewModelScope.launch {
            VpnStateHolder.setCheckingIp(true)
            val direct = withContext(Dispatchers.IO) { IpLookupClient.fetchDirectIp() }
            if (direct != null) {
                VpnStateHolder.setDirectIp(direct)
            }
            val status = vpnStatus.value
            val active = status.activeServer
            if (status.state == ConnectionState.CONNECTED && active != null) {
                val tunnel = withContext(Dispatchers.IO) { IpLookupClient.fetchExitIpViaProxy(active) }
                if (tunnel != null) {
                    VpnStateHolder.setTunnelIp(tunnel)
                    VpnStateHolder.addLog(LogLevel.OK, "Exit IP verified: ${tunnel.ip} (${tunnel.locationLabel})")
                } else {
                    VpnStateHolder.addLog(LogLevel.WARN, "Exit IP check failed for ${active.endpoint}")
                }
            }
            VpnStateHolder.setCheckingIp(false)
        }
    }

    fun refreshLiveServers(autoProbe: Boolean = true) {
        if (_uiState.value.isFetchingServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingServers = true, serverError = null) }
            val result = withContext(Dispatchers.IO) { PublicServerFetcher.fetchLiveServers(maxCount = 32) }
            result.onSuccess { servers ->
                prefs.saveCachedPublicServers(servers)
                val now = System.currentTimeMillis()
                _uiState.update { current ->
                    val newSelectedId = current.selectedServerId
                        ?: current.customServers.firstOrNull()?.id
                        ?: servers.firstOrNull()?.id
                    current.copy(
                        publicServers = servers,
                        selectedServerId = newSelectedId,
                        isFetchingServers = false,
                        lastFetchMillis = now,
                        serverError = null
                    )
                }
                VpnStateHolder.addLog(LogLevel.INFO, "Fetched ${servers.size} live public proxy nodes.")
                if (autoProbe) {
                    probeAllServers()
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isFetchingServers = false,
                        serverError = err.message ?: "Unable to fetch live server list."
                    )
                }
                VpnStateHolder.addLog(LogLevel.WARN, err.message ?: "Public directory fetch failed.")
            }
        }
    }

    fun probeAllServers() {
        if (_uiState.value.isTestingServers) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingServers = true) }
            val snapshot = _uiState.value.allServers
            val semaphore = Semaphore(8)
            val results = withContext(Dispatchers.IO) {
                coroutineScope {
                    snapshot.map { server ->
                        async {
                            semaphore.withPermit {
                                val ms = UpstreamProxyClient.probeServer(server, timeoutMs = 3500)
                                server.id to ms
                            }
                        }
                    }.awaitAll().toMap()
                }
            }
            _uiState.update { current ->
                val updatedCustom = current.customServers.map { s ->
                    if (results.containsKey(s.id)) {
                        val ms = results[s.id]
                        s.copy(latencyMs = ms, isReachable = ms != null)
                    } else s
                }
                val updatedPublic = current.publicServers.map { s ->
                    if (results.containsKey(s.id)) {
                        val ms = results[s.id]
                        s.copy(latencyMs = ms, isReachable = ms != null)
                    } else s
                }
                prefs.saveCustomServers(updatedCustom)
                prefs.saveCachedPublicServers(updatedPublic)
                val bestOnline = (updatedCustom + updatedPublic)
                    .filter { it.isReachable == true }
                    .minByOrNull { it.latencyMs ?: Int.MAX_VALUE }
                val keepSelected = (updatedCustom + updatedPublic)
                    .find { it.id == current.selectedServerId }
                val nextSelectedId = when {
                    keepSelected?.isCustom == true -> keepSelected.id
                    keepSelected?.isReachable == true -> keepSelected.id
                    bestOnline != null -> bestOnline.id
                    else -> current.selectedServerId
                }
                if (nextSelectedId != current.selectedServerId) {
                    prefs.saveSelectedServerId(nextSelectedId)
                }
                current.copy(
                    customServers = updatedCustom,
                    publicServers = updatedPublic,
                    selectedServerId = nextSelectedId,
                    isTestingServers = false
                )
            }
            val onlineCount = results.values.count { it != null }
            VpnStateHolder.addLog(
                LogLevel.OK,
                "Server probe finished: $onlineCount / ${results.size} nodes reachable."
            )
        }
    }

    fun probeSingleServer(server: VpnServer) {
        viewModelScope.launch {
            val ms = withContext(Dispatchers.IO) {
                UpstreamProxyClient.probeServer(server, timeoutMs = 4500)
            }
            _uiState.update { current ->
                val updatedCustom = current.customServers.map {
                    if (it.id == server.id) it.copy(latencyMs = ms, isReachable = ms != null) else it
                }
                val updatedPublic = current.publicServers.map {
                    if (it.id == server.id) it.copy(latencyMs = ms, isReachable = ms != null) else it
                }
                prefs.saveCustomServers(updatedCustom)
                prefs.saveCachedPublicServers(updatedPublic)
                current.copy(
                    customServers = updatedCustom,
                    publicServers = updatedPublic,
                    infoMessage = if (ms != null) {
                        "${server.name} responded in ${ms} ms"
                    } else {
                        "${server.name} is unreachable right now"
                    }
                )
            }
        }
    }

    fun setAddServerDialogVisible(visible: Boolean) {
        _uiState.update {
            it.copy(
                showAddServerDialog = visible,
                customProbeResult = ProbeResult()
            )
        }
    }

    fun testCustomServerCandidate(
        host: String,
        portText: String,
        protocol: ProxyProtocol,
        username: String,
        password: String
    ) {
        val port = portText.trim().toIntOrNull()
        if (host.trim().isEmpty() || port == null || port !in 1..65535) {
            _uiState.update {
                it.copy(customProbeResult = ProbeResult(error = "Enter a valid host/IP and port (1–65535)."))
            }
            return
        }
        val candidate = VpnServer(
            id = "probe",
            name = host.trim(),
            host = host.trim(),
            port = port,
            protocol = protocol,
            countryCode = "",
            countryName = "",
            username = username.trim(),
            password = password
        )
        viewModelScope.launch {
            _uiState.update { it.copy(customProbeResult = ProbeResult(isTesting = true)) }
            val ms = withContext(Dispatchers.IO) {
                UpstreamProxyClient.probeServer(candidate, timeoutMs = 5000)
            }
            _uiState.update {
                it.copy(
                    customProbeResult = if (ms != null) {
                        ProbeResult(latencyMs = ms)
                    } else {
                        ProbeResult(error = "No ${protocol.displayName} handshake response.")
                    }
                )
            }
        }
    }

    fun addCustomServer(
        name: String,
        host: String,
        portText: String,
        protocol: ProxyProtocol,
        countryCode: String,
        username: String,
        password: String
    ): Boolean {
        val cleanHost = host.trim()
        val port = portText.trim().toIntOrNull() ?: return false
        if (cleanHost.isEmpty() || port !in 1..65535) return false
        val cc = countryCode.trim().uppercase(Locale.US).take(2)
        val countryName = if (cc.length == 2) {
            runCatching { Locale("", cc).getDisplayCountry(Locale.ENGLISH) }.getOrDefault(cc)
        } else "Custom"
        val server = VpnServer(
            id = "custom:${UUID.randomUUID()}",
            name = name.trim().ifEmpty { "$cleanHost:$port" },
            host = cleanHost,
            port = port,
            protocol = protocol,
            countryCode = cc,
            countryName = countryName,
            username = username.trim(),
            password = password,
            isCustom = true,
            source = "Custom"
        )
        _uiState.update { current ->
            val updated = listOf(server) + current.customServers
            prefs.saveCustomServers(updated)
            prefs.saveSelectedServerId(server.id)
            current.copy(
                customServers = updated,
                selectedServerId = server.id,
                showAddServerDialog = false,
                customProbeResult = ProbeResult(),
                infoMessage = "Added ${server.name}"
            )
        }
        probeSingleServer(server)
        return true
    }

    fun deleteCustomServer(server: VpnServer) {
        if (!server.isCustom) return
        _uiState.update { current ->
            val updated = current.customServers.filterNot { it.id == server.id }
            prefs.saveCustomServers(updated)
            val newSelected = if (current.selectedServerId == server.id) {
                (updated + current.publicServers).firstOrNull()?.id
            } else current.selectedServerId
            prefs.saveSelectedServerId(newSelected)
            current.copy(customServers = updated, selectedServerId = newSelected)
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
