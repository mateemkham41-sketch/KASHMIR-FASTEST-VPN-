package com.example.vpn.data

import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer

/**
 * Add your own real WireGuard or OpenVPN servers here.
 *
 * Offline or unconfigured servers are automatically hidden from the active list,
 * and reachable servers are sorted by lowest real ping (ms) first.
 */
object VpnConfig {

    val servers: List<VpnServer> = listOf(
        // 1. Germany · Frankfurt (WireGuard)
        VpnServer(
            id = "de-frankfurt",
            name = "Germany · Frankfurt",
            protocol = VpnProtocol.WIREGUARD,
            countryCode = "DE",
            countryName = "Germany",
            city = "Frankfurt",
            endpoint = "YOUR_GERMANY_SERVER_IP:51820",
            privateKey = "YOUR_CLIENT_PRIVATE_KEY",
            serverPublicKey = "YOUR_SERVER_PUBLIC_KEY",
            presharedKey = "",
            clientAddress = "10.0.0.2/32",
            dns = "1.1.1.1, 8.8.8.8",
            allowedIps = "0.0.0.0/0, ::/0",
            mtu = 1420,
            persistentKeepalive = 25,
            isCustom = false
        ),

        // 2. Germany · Frankfurt (OpenVPN)
        // Paste your full .ovpn file text (including <ca>, <cert>, <key> or <tls-crypt>)
        // into `ovpnConfig` and update `endpoint` to your real server host:port.
        VpnServer(
            id = "de-frankfurt-ovpn",
            name = "Germany · Frankfurt",
            protocol = VpnProtocol.OPENVPN,
            countryCode = "DE",
            countryName = "Germany",
            city = "Frankfurt",
            endpoint = "YOUR_GERMANY_SERVER_IP:1194",
            ovpnTransport = "UDP",
            ovpnConfig = """
                client
                dev tun
                proto udp
                remote YOUR_GERMANY_SERVER_IP 1194
                resolv-retry infinite
                nobind
                persist-key
                persist-tun
            """.trimIndent(),
            isCustom = false
        )
    )
}
