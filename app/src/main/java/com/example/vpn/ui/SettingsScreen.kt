package com.example.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AeroColors
import com.example.vpn.model.DnsProvider
import com.example.vpn.model.LogLevel
import com.example.vpn.model.VpnRuntimeStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: AppUiState,
    status: VpnRuntimeStatus,
    onSelectDns: (DnsProvider) -> Unit,
    onSelectMtu: (Int) -> Unit,
    onToggleAutoVerifyIp: (Boolean) -> Unit,
    onToggleBypassApp: (String) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.settings
    var showAllApps by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    PremiumVpnBackdrop(
        accentColor = AeroColors.Cyan,
        showWorldMesh = false,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Tunnel Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = AeroColors.TextPrimary
            )
            Text(
                text = "DNS, MTU tuning, split tunneling & WireGuard/OpenVPN diagnostics",
                style = MaterialTheme.typography.bodySmall,
                color = AeroColors.TextSecondary
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Section 1: DNS Resolver (routed via TCP over proxy to prevent DNS leaks)
            SectionHeader(iconRes = R.drawable.ic_dns, title = "Anti-Leak DNS Resolver")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = AeroColors.SurfaceOverlay,
                border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Cyan)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    DnsProvider.entries.forEachIndexed { idx, provider ->
                        val selected = settings.dnsProvider == provider
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectDns(provider) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${provider.label} (${provider.ip})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) AeroColors.Cyan else AeroColors.TextPrimary
                                )
                                Text(
                                    text = provider.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AeroColors.TextSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = AeroColors.Cyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (idx < DnsProvider.entries.lastIndex) {
                            HorizontalDivider(color = AeroColors.RimBorder.copy(alpha = 0.6f))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Section 2: Engine tuning
            SectionHeader(iconRes = R.drawable.ic_tune, title = "Tunnel Engine")
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = AeroColors.SurfaceOverlay,
                border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Cyan)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Verify Exit IP",
                                style = MaterialTheme.typography.titleSmall,
                                color = AeroColors.TextPrimary
                            )
                            Text(
                                text = "Query real public IP through the proxy after connect",
                                style = MaterialTheme.typography.bodySmall,
                                color = AeroColors.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.autoVerifyIp,
                            onCheckedChange = onToggleAutoVerifyIp,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AeroColors.TextOnAccent,
                                checkedTrackColor = AeroColors.Cyan
                            ),
                            modifier = Modifier.testTag("auto_verify_ip_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = AeroColors.RimBorder.copy(alpha = 0.6f))
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "TUN MTU Size",
                        style = MaterialTheme.typography.titleSmall,
                        color = AeroColors.TextPrimary
                    )
                    Text(
                        text = "Lower MTU helps on mobile data and Telegram media",
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1280, 1380, 1420).forEach { mtuValue ->
                            val selected = settings.mtu == mtuValue
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectMtu(mtuValue) },
                                label = { Text("$mtuValue B") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AeroColors.Cyan.copy(alpha = 0.2f),
                                    selectedLabelColor = AeroColors.Cyan
                                )
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Section 3: Split Tunneling (real launchable apps)
            SectionHeader(
                iconRes = R.drawable.ic_apps,
                title = "Split Tunneling (${settings.bypassedPackages.size} bypassed)"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = AeroColors.SurfaceOverlay,
                border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Cyan)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "Apps toggled ON use the VPN tunnel (websites, Telegram, etc.). Toggle OFF to bypass directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    val displayedApps = if (showAllApps) {
                        uiState.installedApps
                    } else {
                        uiState.installedApps.take(8)
                    }
                    if (displayedApps.isEmpty()) {
                        Text(
                            text = if (uiState.isLoadingApps) "Scanning installed apps…" else "No launchable user apps found.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AeroColors.TextMuted,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    } else {
                        displayedApps.forEachIndexed { idx, appInfo ->
                            val routedThroughVpn = appInfo.packageName !in settings.bypassedPackages
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleBypassApp(appInfo.packageName) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (appInfo.isMessagingOrBrowser) AeroColors.Cyan.copy(alpha = 0.16f)
                                            else AeroColors.SurfaceCardHigh
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = appInfo.appName.take(1).uppercase(Locale.US),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (appInfo.isMessagingOrBrowser) AeroColors.Cyan else AeroColors.TextSecondary
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = appInfo.appName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = AeroColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (routedThroughVpn) "Via VPN" else "Direct bypass",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (routedThroughVpn) AeroColors.Emerald else AeroColors.Amber
                                    )
                                }
                                Switch(
                                    checked = routedThroughVpn,
                                    onCheckedChange = { onToggleBypassApp(appInfo.packageName) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = AeroColors.TextOnAccent,
                                        checkedTrackColor = AeroColors.Emerald
                                    )
                                )
                            }
                            if (idx < displayedApps.lastIndex) {
                                HorizontalDivider(color = AeroColors.RimBorder.copy(alpha = 0.45f))
                            }
                        }
                        if (uiState.installedApps.size > 8) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(onClick = { showAllApps = !showAllApps }) {
                                    Text(
                                        text = if (showAllApps) "Show fewer apps"
                                        else "Show all ${uiState.installedApps.size} apps",
                                        color = AeroColors.Cyan
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Section 4: Live Tunnel Diagnostics Log
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(iconRes = R.drawable.ic_terminal, title = "Tunnel Diagnostics")
                if (status.logs.isNotEmpty()) {
                    TextButton(onClick = onClearLogs) {
                        Text("Clear", color = AeroColors.TextSecondary)
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = AeroColors.SurfaceOverlay,
                border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Cyan)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "DNS: ${status.activeDnsIp}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AeroColors.Cyan
                        )
                        Text(
                            text = if (status.stats.latestHandshakeMs > 0L) "Connected OK" else "WG / OpenVPN ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = AeroColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (status.logs.isEmpty()) {
                        Text(
                            text = "Engine events will appear here when you connect.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AeroColors.TextMuted
                        )
                    } else {
                        status.logs.take(12).forEach { entry ->
                            val c = when (entry.level) {
                                LogLevel.OK -> AeroColors.EmeraldSoft
                                LogLevel.WARN -> AeroColors.Amber
                                LogLevel.ERROR -> AeroColors.Coral
                                LogLevel.INFO -> AeroColors.TextSecondary
                            }
                            val ts = timeFormatter.format(Date(entry.timestampMillis))
                            Text(
                                text = "[$ts] ${entry.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Honest architecture info card with exact Kashmir flag emblem
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = AeroColors.SurfaceOverlay,
                border = BorderStroke(1.dp, premiumGlassBorderBrush(AeroColors.Emerald, emphasized = false)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, AeroColors.GoldAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_kashmir_flag_badge),
                                contentDescription = stringResource(R.string.cd_kashmir_flag),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "KALADAM FAST KASHMIR VPN",
                                style = MaterialTheme.typography.titleSmall,
                                color = AeroColors.TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.watermark_action_committee),
                                style = MaterialTheme.typography.labelSmall,
                                color = AeroColors.GoldAccent
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Supports both real WireGuard (GoBackend) and OpenVPN 3 (libovpn3) encrypted TCP & UDP tunnels for websites, apps, calls, and Telegram using servers configured in VpnConfig.kt or imported via .conf/.ovpn files. Offline servers are hidden automatically and online nodes sort by lowest real ping.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AeroColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = AeroColors.RimBorder.copy(alpha = 0.6f))
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Developer",
                            style = MaterialTheme.typography.bodySmall,
                            color = AeroColors.TextMuted
                        )
                        Text(
                            text = "MATEEN KHAN",
                            style = MaterialTheme.typography.labelMedium,
                            color = AeroColors.Cyan
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
    }
}

@Composable
private fun SectionHeader(iconRes: Int, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = AeroColors.Cyan,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = AeroColors.TextPrimary
        )
    }
}
