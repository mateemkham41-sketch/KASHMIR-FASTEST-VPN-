package com.example.vpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.AeroColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.vpn.model.ConnectionState
import com.example.vpn.model.VpnRuntimeStatus
import com.example.vpn.model.VpnServer
import com.example.vpn.model.formatBytes
import com.example.vpn.model.formatDuration
import com.example.vpn.model.formatSpeed

@Composable
fun TunnelScreen(
    status: VpnRuntimeStatus,
    uiState: AppUiState,
    onToggleConnection: () -> Unit,
    onOpenServers: () -> Unit,
    onVerifyIp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = when (status.state) {
            ConnectionState.CONNECTED -> AeroColors.Emerald
            ConnectionState.CONNECTING -> AeroColors.Cyan
            ConnectionState.ERROR -> AeroColors.Coral
            ConnectionState.DISCONNECTED -> AeroColors.Cyan
        },
        animationSpec = tween(350),
        label = "tunnel_accent"
    )

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_world_mesh_1798122068066)
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AeroColors.Bg)
    ) {
        // Atmospheric world network backdrop
        AsyncImage(
            model = R.drawable.img_world_mesh_1798122068066,
            contentDescription = stringResource(R.string.cd_world_backdrop),
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (status.state == ConnectionState.CONNECTED) 0.55f else 0.38f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to AeroColors.Bg.copy(alpha = 0.55f),
                        0.45f to AeroColors.Bg.copy(alpha = 0.35f),
                        0.85f to AeroColors.Bg.copy(alpha = 0.90f),
                        1f to AeroColors.Bg
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                // Top brand bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AeroColors.SurfaceCardHigh)
                                    .border(1.dp, AeroColors.RimBorder, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_shield_check),
                                    contentDescription = stringResource(R.string.cd_shield_logo),
                                    tint = accentColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.2.sp
                                    ),
                                    color = AeroColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when (status.state) {
                                        ConnectionState.CONNECTED -> "TUN · ${status.activeDnsIp}"
                                        ConnectionState.CONNECTING -> "HANDSHAKE IN PROGRESS"
                                        ConnectionState.ERROR -> "TUNNEL INTERRUPTED"
                                        ConnectionState.DISCONNECTED -> "BY MATEEN KHAN"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))

                    // Active protocol pill
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = AeroColors.SurfaceOverlay,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = uiState.selectedServer?.protocol?.displayName ?: "SOCKS5",
                                style = MaterialTheme.typography.labelSmall,
                                color = AeroColors.TextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(26.dp))

                // Status headline & live timer
                Text(
                    text = when (status.state) {
                        ConnectionState.CONNECTED -> stringResource(R.string.status_connected)
                        ConnectionState.CONNECTING -> stringResource(R.string.status_connecting)
                        ConnectionState.ERROR -> stringResource(R.string.status_error)
                        ConnectionState.DISCONNECTED -> stringResource(R.string.status_disconnected)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = AeroColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (status.state == ConnectionState.CONNECTED) {
                        formatDuration(uiState.elapsedMillis)
                    } else if (status.state == ConnectionState.ERROR) {
                        status.errorMessage ?: "Unable to connect to selected node"
                    } else {
                        "Tap shield to route web & Telegram traffic"
                    },
                    style = if (status.state == ConnectionState.CONNECTED) {
                        MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 20.sp,
                            letterSpacing = 1.5.sp
                        )
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    color = when (status.state) {
                        ConnectionState.CONNECTED -> AeroColors.EmeraldSoft
                        ConnectionState.ERROR -> AeroColors.Coral
                        else -> AeroColors.TextSecondary
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(26.dp))

                // Hero Power Shield Orb
                PowerShieldOrb(
                    state = status.state,
                    accentColor = accentColor,
                    onClick = onToggleConnection
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Readiness pills when connected
                if (status.state == ConnectionState.CONNECTED) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusChip(
                            iconRes = R.drawable.ic_globe,
                            label = "Websites",
                            tint = AeroColors.Emerald
                        )
                        StatusChip(
                            iconRes = R.drawable.ic_send,
                            label = "Telegram TCP",
                            tint = AeroColors.Cyan
                        )
                        StatusChip(
                            iconRes = R.drawable.ic_dns,
                            label = "${status.stats.dnsQueriesRelayed} DNS",
                            tint = AeroColors.EmeraldSoft
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Selected server quick-switcher card
                SelectedServerCard(
                    server = uiState.selectedServer,
                    accentColor = accentColor,
                    isFetching = uiState.isFetchingServers,
                    onClick = onOpenServers
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Real Public IP Card
                IpVerificationCard(
                    status = status,
                    accentColor = accentColor,
                    onVerifyIp = onVerifyIp
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Live Telemetry & Sparkline Card
                TrafficTelemetryCard(
                    status = status,
                    accentColor = accentColor
                )

                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.developer_credit),
                    style = MaterialTheme.typography.labelSmall,
                    color = AeroColors.TextMuted
                )
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PowerShieldOrb(
    state: ConnectionState,
    accentColor: Color,
    onClick: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "orb_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (state == ConnectionState.CONNECTING) 1100 else 2400,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_ring"
    )
    val sweep by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep_arc"
    )
    val orbScale by animateFloatAsState(
        targetValue = when (state) {
            ConnectionState.CONNECTED -> 1.04f
            ConnectionState.CONNECTING -> 0.98f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "orb_scale"
    )

    Box(
        modifier = Modifier
            .size(220.dp)
            .scale(orbScale),
        contentAlignment = Alignment.Center
    ) {
        // Animated radar/pulse rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.34f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (state == ConnectionState.CONNECTED) 0.28f else 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = center
            )

            // Outer breathing wave when connected or connecting
            if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
                val r = baseRadius + (size.minDimension * 0.16f * pulse)
                val a = (1f - pulse) * 0.55f
                drawCircle(
                    color = accentColor.copy(alpha = a),
                    radius = r,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Crisp outer bezel ring
            drawCircle(
                color = AeroColors.RimBorder,
                radius = baseRadius + 16.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            if (state == ConnectionState.CONNECTING) {
                drawArc(
                    color = accentColor,
                    startAngle = sweep,
                    sweepAngle = 95f,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    topLeft = Offset(
                        center.x - (baseRadius + 16.dp.toPx()),
                        center.y - (baseRadius + 16.dp.toPx())
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        (baseRadius + 16.dp.toPx()) * 2f,
                        (baseRadius + 16.dp.toPx()) * 2f
                    )
                )
            } else if (state == ConnectionState.CONNECTED) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.85f),
                    radius = baseRadius + 16.dp.toPx(),
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        // Clickable core button
        Surface(
            modifier = Modifier
                .size(144.dp)
                .clip(CircleShape)
                .testTag("power_toggle_button")
                .clickable(onClick = onClick),
            shape = CircleShape,
            color = AeroColors.SurfaceCardHigh,
            border = BorderStroke(
                width = 2.dp,
                color = accentColor.copy(alpha = if (state == ConnectionState.DISCONNECTED) 0.45f else 0.95f)
            ),
            shadowElevation = 12.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (state == ConnectionState.CONNECTED) 0.24f else 0.10f),
                                AeroColors.SurfaceCard
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state == ConnectionState.CONNECTING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(44.dp),
                            color = accentColor,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            painter = painterResource(
                                if (state == ConnectionState.CONNECTED) R.drawable.ic_shield_check
                                else R.drawable.ic_power
                            ),
                            contentDescription = stringResource(R.string.cd_power_button),
                            tint = accentColor,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when (state) {
                            ConnectionState.CONNECTED -> "STOP"
                            ConnectionState.CONNECTING -> "CANCEL"
                            else -> "CONNECT"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        ),
                        color = AeroColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    iconRes: Int,
    label: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint
            )
        }
    }
}

@Composable
private fun SelectedServerCard(
    server: VpnServer?,
    accentColor: Color,
    isFetching: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("selected_server_card")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = AeroColors.SurfaceOverlay,
        border = BorderStroke(1.dp, AeroColors.RimBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AeroColors.SurfaceCardHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = server?.flagEmoji ?: "🌐",
                    fontSize = 22.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server?.name ?: if (isFetching) "Discovering live servers…" else "No server selected",
                    style = MaterialTheme.typography.titleSmall,
                    color = AeroColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = server?.let {
                        "${it.protocol.displayName} · ${it.endpoint}"
                    } ?: "Tap to choose or add a SOCKS5/HTTP server",
                    style = MaterialTheme.typography.labelSmall,
                    color = AeroColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (server?.latencyMs != null) {
                val pingColor = when {
                    server.latencyMs < 250 -> AeroColors.Emerald
                    server.latencyMs < 700 -> AeroColors.Amber
                    else -> AeroColors.Coral
                }
                Text(
                    text = "${server.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = pingColor,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = stringResource(R.string.cd_server_chevron),
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun IpVerificationCard(
    status: VpnRuntimeStatus,
    accentColor: Color,
    onVerifyIp: () -> Unit
) {
    val activeIp = if (status.state == ConnectionState.CONNECTED && status.tunnelIp != null) {
        status.tunnelIp
    } else {
        status.directIp
    }
    val ipChanged = status.state == ConnectionState.CONNECTED &&
        status.tunnelIp != null &&
        status.directIp != null &&
        status.tunnelIp.ip != status.directIp.ip

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = AeroColors.SurfaceOverlay,
        border = BorderStroke(
            1.dp,
            if (ipChanged) AeroColors.Emerald.copy(alpha = 0.55f) else AeroColors.RimBorder
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_globe),
                        contentDescription = null,
                        tint = if (ipChanged) AeroColors.Emerald else accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            ipChanged -> "REAL EXIT IP VERIFIED"
                            status.state == ConnectionState.CONNECTED -> "TUNNEL EXIT IP"
                            else -> "YOUR REAL PUBLIC IP"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ipChanged) AeroColors.Emerald else AeroColors.TextSecondary
                    )
                }

                IconButton(
                    onClick = onVerifyIp,
                    modifier = Modifier.testTag("verify_ip_button")
                ) {
                    if (status.isCheckingIp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = accentColor,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.cd_verify_ip),
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Text(
                text = activeIp?.ip ?: if (status.isCheckingIp) "Checking…" else "—",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 21.sp
                ),
                color = AeroColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = buildString {
                    if (activeIp != null) {
                        append(activeIp.flagEmoji).append(" ").append(activeIp.locationLabel)
                        if (activeIp.isp.isNotBlank()) append(" · ").append(activeIp.isp)
                    } else {
                        append("Tap refresh to query live IP endpoint")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = AeroColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (ipChanged && status.directIp != null && status.tunnelIp != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AeroColors.Emerald.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${status.directIp.ip}  →  ${status.tunnelIp.ip}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AeroColors.EmeraldSoft
                    )
                }
            }
        }
    }
}

@Composable
private fun TrafficTelemetryCard(
    status: VpnRuntimeStatus,
    accentColor: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = AeroColors.SurfaceOverlay,
        border = BorderStroke(1.dp, AeroColors.RimBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryMetric(
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_download,
                    label = "DOWNLOAD",
                    speed = formatSpeed(status.stats.downloadBps),
                    total = formatBytes(status.stats.bytesIn),
                    tint = AeroColors.Emerald
                )
                TelemetryMetric(
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_upload,
                    label = "UPLOAD",
                    speed = formatSpeed(status.stats.uploadBps),
                    total = formatBytes(status.stats.bytesOut),
                    tint = AeroColors.Cyan
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Real-time dual sparkline Canvas
            SpeedSparkline(
                downloadHistory = status.stats.downloadHistory,
                uploadHistory = status.stats.uploadHistory,
                downColor = AeroColors.Emerald,
                upColor = AeroColors.Cyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Active TCP flows: ${status.stats.activeTcpSessions}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AeroColors.TextMuted
                )
                Text(
                    text = "DNS relayed: ${status.stats.dnsQueriesRelayed}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (status.stats.dnsQueriesRelayed > 0) accentColor else AeroColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun TelemetryMetric(
    iconRes: Int,
    label: String,
    speed: String,
    total: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(AeroColors.SurfaceCardHigh.copy(alpha = 0.7f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = AeroColors.TextSecondary
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = speed,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 15.sp
            ),
            color = AeroColors.TextPrimary,
            maxLines = 1
        )
        Text(
            text = "Total $total",
            style = MaterialTheme.typography.labelSmall,
            color = AeroColors.TextMuted
        )
    }
}

@Composable
private fun SpeedSparkline(
    downloadHistory: List<Long>,
    uploadHistory: List<Long>,
    downColor: Color,
    upColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxVal = maxOf(
            downloadHistory.maxOrNull() ?: 0L,
            uploadHistory.maxOrNull() ?: 0L,
            1024L
        ).toFloat()

        // Subtle baseline grid lines
        drawLine(
            color = AeroColors.RimBorder.copy(alpha = 0.5f),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 1.dp.toPx()
        )
        drawLine(
            color = AeroColors.RimBorder.copy(alpha = 0.7f),
            start = Offset(0f, size.height - 1.dp.toPx()),
            end = Offset(size.width, size.height - 1.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )

        fun drawSeries(values: List<Long>, color: Color, fillAlpha: Float) {
            if (values.size < 2) return
            val stepX = size.width / (values.size - 1).coerceAtLeast(1)
            val linePath = Path()
            val fillPath = Path()
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                val ratio = (v.toFloat() / maxVal).coerceIn(0f, 1f)
                val y = size.height - (ratio * (size.height - 6.dp.toPx())) - 3.dp.toPx()
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, size.height)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(size.width, size.height)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = fillAlpha), Color.Transparent)
                )
            )
            drawPath(
                path = linePath,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        drawSeries(uploadHistory, upColor, 0.14f)
        drawSeries(downloadHistory, downColor, 0.22f)
    }
}
