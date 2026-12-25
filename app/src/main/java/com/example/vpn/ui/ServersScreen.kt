package com.example.vpn.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.AeroColors
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import java.io.BufferedReader
import java.io.InputStreamReader

@Composable
fun ServersScreen(
    uiState: AppUiState,
    activeServerId: String?,
    onSelectAndConnect: (VpnServer) -> Unit,
    onPingAll: () -> Unit,
    onDeleteCustom: (VpnServer) -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (ProtocolFilter) -> Unit,
    onOpenAddDialog: () -> Unit,
    onDismissAddDialog: () -> Unit,
    onImportConfig: (VpnProtocol, String, String, String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val onlineServers = uiState.filteredOnlineServers

    PremiumVpnBackdrop(
        accentColor = AeroColors.Cyan,
        showWorldMesh = false,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "VPN Servers",
                        style = MaterialTheme.typography.headlineSmall,
                        color = AeroColors.TextPrimary
                    )
                    Text(
                        text = when {
                            uiState.isPingingServers -> "Measuring real ICMP ping…"
                            onlineServers.isNotEmpty() -> {
                                val hidden = uiState.offlineHiddenCount
                                if (hidden > 0) "${onlineServers.size} online · $hidden offline hidden"
                                else "${onlineServers.size} online · sorted by lowest ping"
                            }
                            uiState.configuredCount == 0 -> "WireGuard & OpenVPN ready in VpnConfig.kt"
                            else -> "0 online · ${uiState.offlineHiddenCount} offline hidden"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextSecondary
                    )
                }

                IconButton(
                    onClick = onPingAll,
                    enabled = !uiState.isPingingServers,
                    modifier = Modifier.testTag("refresh_servers_button")
                ) {
                    if (uiState.isPingingServers) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = AeroColors.Cyan,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_servers),
                            tint = AeroColors.Cyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Search box
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_search_input"),
                placeholder = {
                    Text(
                        text = "Search country, city, protocol, or host",
                        color = AeroColors.TextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = AeroColors.TextMuted
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = AeroColors.TextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = AeroColors.SurfaceOverlay,
                    unfocusedContainerColor = AeroColors.SurfaceOverlay,
                    focusedBorderColor = AeroColors.Cyan,
                    unfocusedBorderColor = AeroColors.RimBorder,
                    focusedTextColor = AeroColors.TextPrimary,
                    unfocusedTextColor = AeroColors.TextPrimary
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Protocol filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProtocolFilter.entries.forEach { filter ->
                    val selected = uiState.protocolFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { onFilterChange(filter) },
                        label = { Text(filter.label, style = MaterialTheme.typography.bodySmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AeroColors.Cyan.copy(alpha = 0.2f),
                            selectedLabelColor = AeroColors.Cyan,
                            containerColor = AeroColors.SurfaceCard,
                            labelColor = AeroColors.TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = AeroColors.RimBorder,
                            selectedBorderColor = AeroColors.Cyan.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Strictly online servers sorted by lowest ping first
            if (onlineServers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = AeroColors.SurfaceOverlay,
                        border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Cyan)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(AeroColors.SurfaceCardHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = "🇩🇪", fontSize = 28.sp)
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = when {
                                    uiState.isPingingServers -> "Pinging VPN servers…"
                                    uiState.configuredCount == 0 -> "Germany · Frankfurt Ready"
                                    else -> "No Online Servers Found"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = AeroColors.TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = when {
                                    uiState.configuredCount == 0 ->
                                        "Offline and unconfigured servers are hidden automatically. Add your real WireGuard keys or OpenVPN .ovpn profile in VpnConfig.kt, or tap + to pick/paste a .conf or .ovpn file."
                                    else ->
                                        "All configured servers matching this filter are offline or unreachable and hidden."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = AeroColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = onPingAll) {
                                    Text("Re-Ping")
                                }
                                Button(
                                    onClick = onOpenAddDialog,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AeroColors.Cyan,
                                        contentColor = AeroColors.TextOnAccent
                                    )
                                ) {
                                    Text("Import Profile")
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp)
                ) {
                    items(onlineServers, key = { it.id }) { server ->
                        VpnServerRow(
                            server = server,
                            isSelected = server.id == uiState.selectedServer?.id,
                            isActiveConnected = server.id == activeServerId,
                            onSelect = { onSelectAndConnect(server) },
                            onDelete = if (server.isCustom) ({ onDeleteCustom(server) }) else null
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onOpenAddDialog,
            containerColor = AeroColors.Cyan,
            contentColor = AeroColors.TextOnAccent,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("add_server_fab")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.cd_add_server)
            )
        }
    }

    if (uiState.showAddServerDialog) {
        ImportVpnProfileDialog(
            errorMessage = uiState.addServerError,
            onDismiss = onDismissAddDialog,
            onImport = onImportConfig
        )
    }
}

@Composable
private fun VpnServerRow(
    server: VpnServer,
    isSelected: Boolean,
    isActiveConnected: Boolean,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val pingMs = server.latencyMs ?: 0
    val pingColor = when {
        pingMs < 90 -> AeroColors.Emerald
        pingMs < 200 -> AeroColors.Amber
        else -> AeroColors.Coral
    }
    val protoColor = if (server.protocol == VpnProtocol.OPENVPN) AeroColors.Amber else AeroColors.Cyan

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(20.dp),
        color = AeroColors.SurfaceOverlay,
        border = BorderStroke(
            if (isSelected || isActiveConnected) 1.5.dp else 1.dp,
            premiumGlassBorderBrush(
                accent = if (isActiveConnected) AeroColors.Emerald else if (isSelected) AeroColors.Cyan else AeroColors.RimBorder,
                emphasized = isSelected || isActiveConnected
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AeroColors.SurfaceCardHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(text = server.flagEmoji, fontSize = 20.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = AeroColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = protoColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = server.protocol.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = protoColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (server.protocol == VpnProtocol.OPENVPN) {
                        "${server.ovpnTransport} · ${server.endpoint}"
                    } else {
                        server.endpoint
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = AeroColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Real ping pill
            Surface(
                shape = RoundedCornerShape(50),
                color = pingColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, pingColor.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(pingColor)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "$pingMs ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = pingColor
                    )
                }
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.cd_delete_server),
                        tint = AeroColors.Coral,
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else if (isSelected) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (isActiveConnected) AeroColors.Emerald else AeroColors.Cyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportVpnProfileDialog(
    errorMessage: String?,
    onDismiss: () -> Unit,
    onImport: (VpnProtocol, String, String, String) -> Boolean
) {
    val context = LocalContext.current
    var selectedProtocol by remember { mutableStateOf(VpnProtocol.OPENVPN) }
    var name by remember { mutableStateOf("Germany · Frankfurt") }
    var countryCode by remember { mutableStateOf("DE") }
    var configText by remember { mutableStateOf("") }

    // Zero-permission Android Storage Access Framework file picker for .ovpn / .conf
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val content = BufferedReader(InputStreamReader(stream)).readText()
                    configText = content
                    if (content.contains("[Interface]", ignoreCase = true)) {
                        selectedProtocol = VpnProtocol.WIREGUARD
                    } else if (content.contains("remote ", ignoreCase = true)) {
                        selectedProtocol = VpnProtocol.OPENVPN
                    }
                }
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AeroColors.Cyan,
        unfocusedBorderColor = AeroColors.RimBorder,
        focusedTextColor = AeroColors.TextPrimary,
        unfocusedTextColor = AeroColors.TextPrimary,
        focusedLabelColor = AeroColors.Cyan,
        unfocusedLabelColor = AeroColors.TextSecondary
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(24.dp),
            color = AeroColors.SurfaceCard,
            border = BorderStroke(1.dp, AeroColors.RimBorder)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Text(
                    text = "Import VPN Profile",
                    style = MaterialTheme.typography.titleLarge,
                    color = AeroColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Pick a .ovpn or .conf file from your device, or paste the profile contents below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AeroColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VpnProtocol.entries.forEach { proto ->
                        val sel = selectedProtocol == proto
                        FilterChip(
                            selected = sel,
                            onClick = { selectedProtocol = proto },
                            label = {
                                Text(
                                    if (proto == VpnProtocol.OPENVPN) "OpenVPN (.ovpn)" else "WireGuard (.conf)"
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AeroColors.Cyan.copy(alpha = 0.2f),
                                selectedLabelColor = AeroColors.Cyan
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_profile_file_button")
                ) {
                    Text(
                        if (selectedProtocol == VpnProtocol.OPENVPN) "Pick .ovpn File from Device"
                        else "Pick .conf File from Device"
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Server name") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1.8f)
                    )
                    OutlinedTextField(
                        value = countryCode,
                        onValueChange = { countryCode = it.uppercase().filter { c -> c in 'A'..'Z' }.take(2) },
                        label = { Text("CC") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(0.7f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    label = {
                        Text(
                            if (selectedProtocol == VpnProtocol.OPENVPN) "OpenVPN .ovpn contents"
                            else "WireGuard .conf contents"
                        )
                    },
                    placeholder = {
                        Text(
                            text = if (selectedProtocol == VpnProtocol.OPENVPN) {
                                "client\ndev tun\nproto udp\nremote ip 1194\n<ca>\n-----BEGIN CERTIFICATE-----\n..."
                            } else {
                                "[Interface]\nPrivateKey = ...\nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = ...\nEndpoint = ip:51820"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AeroColors.TextMuted
                        )
                    },
                    minLines = 6,
                    maxLines = 10,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vpn_config_input")
                )

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.Coral
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel), color = AeroColors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onImport(selectedProtocol, name, countryCode, configText) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AeroColors.Cyan,
                            contentColor = AeroColors.TextOnAccent
                        ),
                        modifier = Modifier.testTag("save_vpn_config_button")
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}
