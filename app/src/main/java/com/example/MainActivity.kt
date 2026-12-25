package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.AeroColors
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.model.ConnectionState
import com.example.vpn.ui.MainViewModel
import com.example.vpn.ui.ServersScreen
import com.example.vpn.ui.SettingsScreen
import com.example.vpn.ui.TunnelScreen

private enum class AeroTab(val labelRes: Int, val tag: String) {
    TUNNEL(R.string.nav_tunnel, "nav_tab_tunnel"),
    SERVERS(R.string.nav_servers, "nav_tab_servers"),
    SETTINGS(R.string.nav_settings, "nav_tab_settings")
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                AeroTunnelApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun AeroTunnelApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val status by viewModel.vpnStatus.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AeroTab.TUNNEL) }
    val snackbarHostState = remember { SnackbarHostState() }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connectSelectedServer()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Proceed to VPN prepare regardless of notification grant so user is never blocked
        val prepareIntent = viewModel.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.connectSelectedServer()
        }
    }

    val requestStartVpn: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val prepareIntent = viewModel.prepareVpnIntent()
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                viewModel.connectSelectedServer()
            }
        }
    }

    val toggleConnection: () -> Unit = {
        when (status.state) {
            ConnectionState.CONNECTED, ConnectionState.CONNECTING -> viewModel.disconnect()
            ConnectionState.DISCONNECTED, ConnectionState.ERROR -> requestStartVpn()
        }
    }

    // Back gesture from secondary tabs returns to Tunnel home
    BackHandler(enabled = currentTab != AeroTab.TUNNEL) {
        currentTab = AeroTab.TUNNEL
    }

    // Show user feedback messages
    LaunchedEffect(uiState.infoMessage) {
        val msg = uiState.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearInfoMessage()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroColors.Bg)
    ) {
        val useRail = maxWidth >= 600.dp

        val activeContent: @Composable (Modifier) -> Unit = { contentModifier ->
            when (currentTab) {
                AeroTab.TUNNEL -> TunnelScreen(
                    status = status,
                    uiState = uiState,
                    onToggleConnection = toggleConnection,
                    onOpenServers = { currentTab = AeroTab.SERVERS },
                    onVerifyIp = viewModel::refreshIpStatus,
                    modifier = contentModifier
                )

                AeroTab.SERVERS -> ServersScreen(
                    uiState = uiState,
                    activeServerId = if (status.state == ConnectionState.CONNECTED) {
                        status.activeServer?.id
                    } else null,
                    onSelectAndConnect = { server ->
                        viewModel.selectServer(server)
                        currentTab = AeroTab.TUNNEL
                        if (status.state == ConnectionState.CONNECTED ||
                            status.state == ConnectionState.CONNECTING
                        ) {
                            requestStartVpn()
                        }
                    },
                    onPingAll = viewModel::pingAllServers,
                    onDeleteCustom = viewModel::deleteCustomServer,
                    onSearchChange = viewModel::updateSearchQuery,
                    onFilterChange = viewModel::updateProtocolFilter,
                    onOpenAddDialog = { viewModel.setAddServerDialogVisible(true) },
                    onDismissAddDialog = { viewModel.setAddServerDialogVisible(false) },
                    onImportConfig = viewModel::importServerConfig,
                    modifier = contentModifier
                )

                AeroTab.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    status = status,
                    onSelectDns = viewModel::updateDnsProvider,
                    onSelectMtu = viewModel::updateMtu,
                    onToggleAutoVerifyIp = viewModel::updateAutoVerifyIp,
                    onToggleBypassApp = viewModel::toggleAppBypass,
                    onClearLogs = viewModel::clearLogs,
                    modifier = contentModifier
                )
            }
        }

        if (useRail) {
            Scaffold(
                containerColor = AeroColors.Bg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(containerColor = AeroColors.SurfaceCard) {
                        AeroTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { TabIcon(tab = tab) },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = AeroColors.Cyan,
                                    selectedTextColor = AeroColors.Cyan,
                                    unselectedIconColor = AeroColors.TextMuted,
                                    unselectedTextColor = AeroColors.TextMuted,
                                    indicatorColor = AeroColors.Cyan.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                    activeContent(Modifier.weight(1f))
                }
            }
        } else {
            Scaffold(
                containerColor = AeroColors.Bg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.HorizontalDivider(
                            color = AeroColors.RimBorder.copy(alpha = 0.7f),
                            thickness = 0.75.dp
                        )
                        NavigationBar(
                            containerColor = AeroColors.SurfaceCard,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            AeroTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = { TabIcon(tab = tab) },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = AeroColors.Cyan,
                                        selectedTextColor = AeroColors.Cyan,
                                        unselectedIconColor = AeroColors.TextMuted,
                                        unselectedTextColor = AeroColors.TextMuted,
                                        indicatorColor = AeroColors.Cyan.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    activeContent(Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: AeroTab) {
    when (tab) {
        AeroTab.TUNNEL -> Icon(
            painter = painterResource(R.drawable.ic_shield),
            contentDescription = stringResource(tab.labelRes),
            modifier = Modifier.size(22.dp)
        )

        AeroTab.SERVERS -> Icon(
            painter = painterResource(R.drawable.ic_globe),
            contentDescription = stringResource(tab.labelRes),
            modifier = Modifier.size(22.dp)
        )

        AeroTab.SETTINGS -> Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = stringResource(tab.labelRes),
            modifier = Modifier.size(22.dp)
        )
    }
}
