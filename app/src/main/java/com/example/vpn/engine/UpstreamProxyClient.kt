package com.example.vpn.engine

import android.util.Base64
import com.example.vpn.model.ProxyProtocol
import com.example.vpn.model.VpnServer
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin upstream proxy tunnel client supporting RFC 1928/1929 SOCKS5
 * and HTTP/1.1 CONNECT with optional authentication.
 */
object UpstreamProxyClient {

    /**
     * Opens a TCP socket to the configured proxy server, protects it from VPN routing loops,
     * and establishes a tunnel to [dstIpBytes]:[dstPort] (or hostname if [dstHost] is provided).
     */
    fun connectTcp(
        server: VpnServer,
        dstHost: String? = null,
        dstIpBytes: ByteArray? = null,
        dstPort: Int,
        connectTimeoutMs: Int = 6000,
        readTimeoutMs: Int = 30000,
        protectSocket: ((Socket) -> Boolean)? = null
    ): Socket {
        val socket = Socket()
        try {
            protectSocket?.invoke(socket)
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = connectTimeoutMs
            socket.connect(InetSocketAddress(server.host, server.port), connectTimeoutMs)

            when (server.protocol) {
                ProxyProtocol.SOCKS5 -> performSocks5Connect(
                    socket = socket,
                    server = server,
                    dstHost = dstHost,
                    dstIpBytes = dstIpBytes,
                    dstPort = dstPort
                )

                ProxyProtocol.HTTP_CONNECT -> performHttpConnect(
                    socket = socket,
                    server = server,
                    dstHost = dstHost,
                    dstIpBytes = dstIpBytes,
                    dstPort = dstPort
                )
            }
            socket.soTimeout = readTimeoutMs
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    /**
     * Measures real end-to-end handshake latency by opening a tunnel through [server]
     * to Cloudflare's TCP endpoint (1.1.1.1:443 or DNS 1.1.1.1:53).
     * Returns latency in ms, or null if unreachable/refused.
     */
    fun probeServer(
        server: VpnServer,
        timeoutMs: Int = 4000,
        protectSocket: ((Socket) -> Boolean)? = null
    ): Int? {
        val start = System.nanoTime()
        return try {
            val targetIp = byteArrayOf(1, 1, 1, 1)
            val socket = connectTcp(
                server = server,
                dstHost = "1.1.1.1",
                dstIpBytes = targetIp,
                dstPort = 443,
                connectTimeoutMs = timeoutMs,
                readTimeoutMs = timeoutMs,
                protectSocket = protectSocket
            )
            socket.close()
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        }
    }

    private fun performSocks5Connect(
        socket: Socket,
        server: VpnServer,
        dstHost: String?,
        dstIpBytes: ByteArray?,
        dstPort: Int
    ) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val useAuth = server.username.isNotEmpty()
        if (useAuth) {
            output.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            output.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        output.flush()

        val version = input.readByteOrThrow()
        val method = input.readByteOrThrow()
        if (version != 0x05) throw IOException("Proxy is not SOCKS5 (version=$version)")

        when (method) {
            0x00 -> Unit // No auth
            0x02 -> {
                if (!useAuth) throw IOException("SOCKS5 server requires username/password")
                val userBytes = server.username.toByteArray(StandardCharsets.UTF_8)
                val passBytes = server.password.toByteArray(StandardCharsets.UTF_8)
                if (userBytes.size > 255 || passBytes.size > 255) {
                    throw IOException("SOCKS5 credentials too long")
                }
                val authReq = ByteArray(3 + userBytes.size + passBytes.size)
                authReq[0] = 0x01
                authReq[1] = userBytes.size.toByte()
                System.arraycopy(userBytes, 0, authReq, 2, userBytes.size)
                authReq[2 + userBytes.size] = passBytes.size.toByte()
                System.arraycopy(passBytes, 0, authReq, 3 + userBytes.size, passBytes.size)
                output.write(authReq)
                output.flush()

                val authVer = input.readByteOrThrow()
                val authStatus = input.readByteOrThrow()
                if (authVer != 0x01 || authStatus != 0x00) {
                    throw IOException("SOCKS5 authentication rejected")
                }
            }

            else -> throw IOException("SOCKS5 auth method unsupported (0x${method.toString(16)})")
        }

        // Send CONNECT request
        val addrBytes: ByteArray
        val atyp: Byte
        if (dstIpBytes != null && dstIpBytes.size == 4) {
            atyp = 0x01
            addrBytes = dstIpBytes
        } else if (!dstHost.isNullOrBlank()) {
            val hostBytes = dstHost.toByteArray(StandardCharsets.UTF_8)
            atyp = 0x03
            addrBytes = ByteArray(1 + hostBytes.size).also {
                it[0] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, it, 1, hostBytes.size)
            }
        } else {
            throw IOException("Missing destination address")
        }

        val req = ByteArray(4 + addrBytes.size + 2)
        req[0] = 0x05 // VER
        req[1] = 0x01 // CMD = CONNECT
        req[2] = 0x00 // RSV
        req[3] = atyp
        System.arraycopy(addrBytes, 0, req, 4, addrBytes.size)
        req[4 + addrBytes.size] = ((dstPort ushr 8) and 0xFF).toByte()
        req[5 + addrBytes.size] = (dstPort and 0xFF).toByte()
        output.write(req)
        output.flush()

        val repVer = input.readByteOrThrow()
        val rep = input.readByteOrThrow()
        input.readByteOrThrow() // RSV
        val repAtyp = input.readByteOrThrow()

        if (repVer != 0x05) throw IOException("Invalid SOCKS5 reply version")
        if (rep != 0x00) throw IOException("SOCKS5 CONNECT failed (code=$rep)")

        when (repAtyp) {
            0x01 -> input.skipExact(4 + 2) // IPv4 + port
            0x04 -> input.skipExact(16 + 2) // IPv6 + port
            0x03 -> {
                val len = input.readByteOrThrow()
                input.skipExact(len + 2)
            }

            else -> throw IOException("Unknown SOCKS5 reply address type: $repAtyp")
        }
    }

    private fun performHttpConnect(
        socket: Socket,
        server: VpnServer,
        dstHost: String?,
        dstIpBytes: ByteArray?,
        dstPort: Int
    ) {
        val targetHost = dstHost ?: dstIpBytes?.let {
            InetAddress.getByAddress(it).hostAddress
        } ?: throw IOException("Missing destination host")

        val output: OutputStream = socket.getOutputStream()
        val sb = StringBuilder()
        sb.append("CONNECT ").append(targetHost).append(':').append(dstPort).append(" HTTP/1.1\r\n")
        sb.append("Host: ").append(targetHost).append(':').append(dstPort).append("\r\n")
        if (server.username.isNotEmpty()) {
            val raw = "${server.username}:${server.password}".toByteArray(StandardCharsets.UTF_8)
            val encoded = Base64.encodeToString(raw, Base64.NO_WRAP)
            sb.append("Proxy-Authorization: Basic ").append(encoded).append("\r\n")
        }
        sb.append("Proxy-Connection: keep-alive\r\n\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()

        val input = socket.getInputStream()
        val header = readHttpHeader(input)
        val statusLine = header.lineSequence().firstOrNull() ?: throw IOException("Empty HTTP proxy response")
        val parts = statusLine.split(' ')
        val statusCode = parts.getOrNull(1)?.toIntOrNull()
        if (statusCode == null || statusCode !in 200..299) {
            throw IOException("HTTP CONNECT failed: $statusLine")
        }
    }

    private fun readHttpHeader(input: InputStream): String {
        val out = StringBuilder(256)
        var state = 0
        while (out.length < 8192) {
            val b = input.read()
            if (b == -1) throw EOFException("Unexpected EOF reading HTTP CONNECT response")
            out.append(b.toChar())
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return out.toString()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        throw IOException("HTTP proxy header too large")
    }

    private fun InputStream.readByteOrThrow(): Int {
        val b = read()
        if (b == -1) throw EOFException("Unexpected EOF from proxy")
        return b and 0xFF
    }

    private fun InputStream.skipExact(count: Int) {
        val tmp = ByteArray(count)
        var readTotal = 0
        while (readTotal < count) {
            val n = read(tmp, readTotal, count - readTotal)
            if (n == -1) throw EOFException("Unexpected EOF skipping $count bytes")
            readTotal += n
        }
    }
}
