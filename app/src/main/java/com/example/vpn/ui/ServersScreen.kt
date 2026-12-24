package com.example.vpn.ui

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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.AeroColors
import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnServer

@Composable
fun ServersScreen(
    uiState: AppUiState,
    activeServerId: String?,
    onSelectAndConnect: (VpnServer) -> Unit,
    onRefreshLive: () -> Unit,
    onProbeAll: () -> Unit,
    onProbeSingle: (VpnServer) -> Unit,
    onDeleteCustom: (VpnServer) -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (ServerFilter) -> Unit,
    onOpenAddDialog: () -> Unit,
    onDismissAddDialog: () -> Unit,
    onTestCandidate: (String, String, ProxyProtocol, String, String) -> Unit,
    onSaveCustom: (String, String, String, ProxyProtocol, String, String, String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val servers = uiState.filteredServers
    val onlineCount = uiState.allServers.count { it.isReachable == true }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AeroColors.Bg)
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
                        text = "Server Nodes",
                        style = MaterialTheme.typography.headlineSmall,
                        color = AeroColors.TextPrimary
                    )
                    Text(
                        text = when {
                            uiState.isFetchingServers -> "Fetching live SOCKS5 & HTTP directory…"
                            uiState.isTestingServers -> "Measuring real handshake latency…"
                            else -> "$onlineCount online · ${uiState.allServers.size} total nodes"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onProbeAll,
                        enabled = !uiState.isTestingServers && uiState.allServers.isNotEmpty(),
                        modifier = Modifier.testTag("probe_all_servers_button")
                    ) {
                        if (uiState.isTestingServers) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = AeroColors.Emerald,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_bolt),
                                contentDescription = "Test all servers",
                                tint = AeroColors.Emerald,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefreshLive,
                        enabled = !uiState.isFetchingServers,
                        modifier = Modifier.testTag("refresh_servers_button")
                    ) {
                        if (uiState.isFetchingServers) {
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
                        text = "Search country, city, IP, or protocol",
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
                    focusedContainerColor = AeroColors.SurfaceCard,
                    unfocusedContainerColor = AeroColors.SurfaceCard,
                    focusedBorderColor = AeroColors.Cyan,
                    unfocusedBorderColor = AeroColors.RimBorder,
                    focusedTextColor = AeroColors.TextPrimary,
                    unfocusedTextColor = AeroColors.TextPrimary
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Filter chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ServerFilter.entries.forEach { filter ->
                    val selected = uiState.activeFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { onFilterChange(filter) },
                        label = {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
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
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }

            // Helpful status banner for public nodes
            if (uiState.serverError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AeroColors.Coral.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AeroColors.Coral.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.serverError,
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextPrimary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Server list or empty state
            if (servers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_globe),
                            contentDescription = null,
                            tint = AeroColors.TextMuted,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (uiState.isFetchingServers) "Loading live servers…"
                            else "No matching servers yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = AeroColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap Refresh for live public nodes or add your own SOCKS5 / HTTP proxy for fastest speed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AeroColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onRefreshLive) {
                                Text("Refresh Live")
                            }
                            Button(
                                onClick = onOpenAddDialog,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AeroColors.Cyan,
                                    contentColor = AeroColors.TextOnAccent
                                )
                            ) {
                                Text("Add Custom")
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
                    item(key = "hint_card") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = AeroColors.SurfaceCardHigh.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, AeroColors.RimBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Free public nodes vary in speed. For guaranteed fast Telegram & browsing, tap + to add a private SOCKS5 or HTTP proxy.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AeroColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                    items(servers, key = { it.id }) { server ->
                        ServerListRow(
                            server = server,
                            isSelected = server.id == uiState.selectedServer?.id,
                            isActiveConnected = server.id == activeServerId,
                            onSelect = { onSelectAndConnect(server) },
                            onProbe = { onProbeSingle(server) },
                            onDelete = if (server.isCustom) ({ onDeleteCustom(server) }) else null
                        )
                    }
                }
            }
        }

        // FAB to add custom SOCKS5/HTTP server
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
        AddCustomServerDialog(
            probeResult = uiState.customProbeResult,
            onDismiss = onDismissAddDialog,
            onTest = onTestCandidate,
            onSave = onSaveCustom
        )
    }
}

@Composable
private fun ServerListRow(
    server: VpnServer,
    isSelected: Boolean,
    isActiveConnected: Boolean,
    onSelect: () -> Unit,
    onProbe: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val borderColor = when {
        isActiveConnected -> AeroColors.Emerald.copy(alpha = 0.7f)
        isSelected -> AeroColors.Cyan.copy(alpha = 0.65f)
        else -> AeroColors.RimBorder
    }

    val pingColor = when {
        server.isReachable == false -> AeroColors.Coral
        server.latencyMs == null -> AeroColors.TextMuted
        server.latencyMs < 250 -> AeroColors.Emerald
        server.latencyMs < 700 -> AeroColors.Amber
        else -> AeroColors.Coral
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(18.dp),
        color = AeroColors.SurfaceCard,
        border = BorderStroke(if (isSelected || isActiveConnected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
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
                    if (server.isCustom) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = AeroColors.Cyan.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "CUSTOM",
                                style = MaterialTheme.typography.labelSmall,
                                color = AeroColors.Cyan,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(pingColor)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${server.protocol.displayName} · ${server.endpoint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AeroColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        isActiveConnected -> "Connected · ${server.latencyMs?.let { "$it ms" } ?: "active"}"
                        server.isReachable == false -> "Offline / timeout"
                        server.latencyMs != null -> "${server.latencyMs} ms · ${server.source}"
                        else -> "Not tested · ${server.source}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActiveConnected) AeroColors.Emerald else pingColor
                )
            }

            IconButton(onClick = onProbe) {
                Icon(
                    painter = painterResource(R.drawable.ic_bolt),
                    contentDescription = stringResource(R.string.cd_test_server),
                    tint = AeroColors.Cyan,
                    modifier = Modifier.size(19.dp)
                )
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
private fun AddCustomServerDialog(
    probeResult: ProbeResult,
    onDismiss: () -> Unit,
    onTest: (String, String, ProxyProtocol, String, String) -> Unit,
    onSave: (String, String, String, ProxyProtocol, String, String, String) -> Boolean
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("1080") }
    var countryCode by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf(ProxyProtocol.SOCKS5) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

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
                    text = "Add Proxy Server",
                    style = MaterialTheme.typography.titleLarge,
                    color = AeroColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Connect any real SOCKS5 or HTTP CONNECT server for dedicated speed and IP change.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AeroColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Protocol selector
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProxyProtocol.entries.forEach { p ->
                        val sel = protocol == p
                        FilterChip(
                            selected = sel,
                            onClick = {
                                protocol = p
                                if (port == "1080" && p == ProxyProtocol.HTTP_CONNECT) port = "8080"
                                if (port == "8080" && p == ProxyProtocol.SOCKS5) port = "1080"
                            },
                            label = { Text(p.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AeroColors.Cyan.copy(alpha = 0.2f),
                                selectedLabelColor = AeroColors.Cyan
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AeroColors.Cyan,
                    unfocusedBorderColor = AeroColors.RimBorder,
                    focusedTextColor = AeroColors.TextPrimary,
                    unfocusedTextColor = AeroColors.TextPrimary,
                    focusedLabelColor = AeroColors.Cyan,
                    unfocusedLabelColor = AeroColors.TextSecondary
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Label (e.g. Frankfurt Private)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it; formError = null },
                        label = { Text("Host / IP *") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.8f)
                            .testTag("custom_host_input")
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5); formError = null },
                        label = { Text("Port *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_port_input")
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = countryCode,
                    onValueChange = { countryCode = it.uppercase().filter { c -> c in 'A'..'Z' }.take(2) },
                    label = { Text("Country code (optional, e.g. US, DE, SG)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username (opt)") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (opt)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Inline test result
                if (probeResult.isTesting || probeResult.latencyMs != null || probeResult.error != null || formError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val text = when {
                        formError != null -> formError!!
                        probeResult.isTesting -> "Testing ${protocol.displayName} handshake…"
                        probeResult.latencyMs != null -> "Reachable! Handshake latency: ${probeResult.latencyMs} ms"
                        else -> probeResult.error ?: ""
                    }
                    val color = when {
                        probeResult.latencyMs != null -> AeroColors.Emerald
                        probeResult.isTesting -> AeroColors.Cyan
                        else -> AeroColors.Coral
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = color.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = color,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onTest(host, port, protocol, username, password) },
                        enabled = !probeResult.isTesting,
                        modifier = Modifier.testTag("test_custom_server_button")
                    ) {
                        Text(stringResource(R.string.action_test))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel), color = AeroColors.TextSecondary)
                        }
                        Button(
                            onClick = {
                                val ok = onSave(name, host, port, protocol, countryCode, username, password)
                                if (!ok) formError = "Enter a valid host/IP and port (1–65535)."
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AeroColors.Cyan,
                                contentColor = AeroColors.TextOnAccent
                            ),
                            modifier = Modifier.testTag("save_custom_server_button")
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}
