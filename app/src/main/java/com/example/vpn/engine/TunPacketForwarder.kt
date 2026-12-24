package com.example.vpn.engine

import android.util.Log
import com.example.vpn.model.LogLevel
import com.example.vpn.model.VpnServer
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private data class TcpKey(
    val clientIp: Int,
    val clientPort: Int,
    val remoteIp: Int,
    val remotePort: Int
)

private enum class SessionState {
    CONNECTING,
    ESTABLISHED,
    FIN_WAIT,
    CLOSED
}

private class DnsCacheEntry(val response: ByteArray, val expiresAtMs: Long)

/**
 * Pure-Kotlin IPv4 TUN packet forwarder that bridges Android VpnService's TUN interface
 * to any real SOCKS5 or HTTP CONNECT proxy server.
 *
 * - TCP flows (websites, HTTPS, Telegram MTProto) are translated in user-space into
 *   real tunneled TCP streams via [UpstreamProxyClient].
 * - UDP DNS queries (port 53) are relayed as TCP DNS (RFC 1035 framing) through the
 *   same upstream proxy to prevent DNS leaks even on TCP-only proxies.
 * - Non-DNS UDP (e.g. QUIC/UDP 443) is dropped so browsers/apps fall back cleanly to TCP.
 */
class TunPacketForwarder(
    private val tunFd: FileDescriptor,
    private val server: VpnServer,
    private val dnsServerIpBytes: ByteArray,
    private val dnsServerIpString: String,
    private val mtu: Int,
    private val blockNonDnsUdp: Boolean,
    private val protectSocket: (Socket) -> Boolean,
    private val onStatsUpdate: (
        bytesIn: Long,
        bytesOut: Long,
        downBps: Long,
        upBps: Long,
        activeSessions: Int,
        dnsRelayed: Long
    ) -> Unit,
    private val onLog: (LogLevel, String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val tunWriteLock = Any()
    private val random = SecureRandom()

    private val sessions = ConcurrentHashMap<TcpKey, TcpSession>()
    private val dnsCache = ConcurrentHashMap<String, DnsCacheEntry>()

    private val bytesIn = AtomicLong(0L)
    private val bytesOut = AtomicLong(0L)
    private val dnsRelayed = AtomicLong(0L)

    private var prevBytesIn = 0L
    private var prevBytesOut = 0L

    private val workerPool: ExecutorService = Executors.newCachedThreadPool()
    private val dnsPool: ExecutorService = Executors.newFixedThreadPool(8)
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    private var readerThread: Thread? = null
    private lateinit var tunOutput: FileOutputStream
    private lateinit var tunInput: FileInputStream

    private val maxTcpSegmentPayload = (mtu - 60).coerceIn(536, 1360)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        tunInput = FileInputStream(tunFd)
        tunOutput = FileOutputStream(tunFd)

        scheduler.scheduleAtFixedRate({
            if (!running.get()) return@scheduleAtFixedRate
            try {
                val curIn = bytesIn.get()
                val curOut = bytesOut.get()
                val downBps = (curIn - prevBytesIn).coerceAtLeast(0L)
                val upBps = (curOut - prevBytesOut).coerceAtLeast(0L)
                prevBytesIn = curIn
                prevBytesOut = curOut

                // Reap stale sessions
                val now = System.currentTimeMillis()
                val staleKeys = sessions.entries.filter { (_, session) ->
                    session.isExpired(now)
                }.map { it.key }
                staleKeys.forEach { key ->
                    sessions.remove(key)?.close()
                }

                // Prune expired DNS cache entries
                if (dnsCache.size > 256) {
                    dnsCache.entries.removeIf { it.value.expiresAtMs < now }
                }

                onStatsUpdate(curIn, curOut, downBps, upBps, sessions.size, dnsRelayed.get())
            } catch (_: Exception) {
            }
        }, 1, 1, TimeUnit.SECONDS)

        readerThread = Thread({ runReadLoop() }, "AeroTunnel-TunReader").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { scheduler.shutdownNow() }
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
        runCatching { workerPool.shutdownNow() }
        runCatching { dnsPool.shutdownNow() }
        runCatching { readerThread?.interrupt() }
    }

    private fun runReadLoop() {
        val buf = ByteArray(maxOf(mtu, 1500) + 128)
        while (running.get()) {
            try {
                val read = tunInput.read(buf)
                if (read <= 0) {
                    if (!running.get()) break
                    Thread.sleep(5)
                    continue
                }
                val ip = PacketCodec.parseIpv4(buf, read) ?: continue
                when (ip.protocol) {
                    PacketCodec.PROTO_TCP -> {
                        val tcp = PacketCodec.parseTcp(ip) ?: continue
                        handleTcpPacket(ip, tcp)
                    }

                    PacketCodec.PROTO_UDP -> {
                        val udp = PacketCodec.parseUdp(ip) ?: continue
                        handleUdpPacket(ip, udp)
                    }
                }
            } catch (e: IOException) {
                if (running.get()) {
                    Log.w(TAG, "TUN read stopped: ${e.message}")
                }
                break
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "Packet dispatch error: ${e.message}")
            }
        }
    }

    private fun handleTcpPacket(ip: ParsedIpv4Packet, tcp: ParsedTcpSegment) {
        val key = TcpKey(ip.srcIp, tcp.srcPort, ip.dstIp, tcp.dstPort)
        val hasSyn = (tcp.flags and TcpFlags.SYN) != 0
        val hasAck = (tcp.flags and TcpFlags.ACK) != 0
        val hasRst = (tcp.flags and TcpFlags.RST) != 0
        val hasFin = (tcp.flags and TcpFlags.FIN) != 0

        if (hasRst) {
            sessions.remove(key)?.close()
            return
        }

        val existing = sessions[key]
        if (existing == null) {
            if (!hasSyn || hasAck) {
                // Unknown flow: politely reset
                writePacket(
                    PacketCodec.buildTcpPacket(
                        srcIp = ip.dstIp,
                        dstIp = ip.srcIp,
                        srcPort = tcp.dstPort,
                        dstPort = tcp.srcPort,
                        seqNum = tcp.ackNum,
                        ackNum = (tcp.seqNum + tcp.payloadLength.coerceAtLeast(1)) and 0xFFFFFFFFL,
                        flags = TcpFlags.RST or TcpFlags.ACK
                    )
                )
                return
            }
            if (sessions.size >= MAX_SESSIONS) {
                sendRst(key, 0L, (tcp.seqNum + 1) and 0xFFFFFFFFL)
                return
            }
            val initialServerSeq = (random.nextInt() and 0x7FFFFFFF).toLong()
            val session = TcpSession(
                key = key,
                clientNextSeq = (tcp.seqNum + 1) and 0xFFFFFFFFL,
                serverSeq = initialServerSeq
            )
            sessions[key] = session
            workerPool.execute { connectSessionUpstream(session) }
            return
        }

        existing.touch()

        // Duplicate SYN while connecting
        if (hasSyn && !hasAck) return

        // Handle payload if present
        if (tcp.payloadLength > 0 && existing.state == SessionState.ESTABLISHED) {
            val expected = existing.clientNextSeq
            if (tcp.seqNum == expected) {
                val out = existing.upstreamSocket?.getOutputStream()
                if (out != null) {
                    try {
                        out.write(ip.raw, tcp.payloadOffset, tcp.payloadLength)
                        out.flush()
                        bytesOut.addAndGet(tcp.payloadLength.toLong())
                        existing.clientNextSeq = (expected + tcp.payloadLength) and 0xFFFFFFFFL
                        sendAck(existing)
                    } catch (_: IOException) {
                        closeAndReset(existing)
                        return
                    }
                }
            } else {
                // Re-ACK last contiguous byte so kernel TCP retransmits cleanly
                sendAck(existing)
            }
        }

        if (hasFin && existing.state != SessionState.CLOSED) {
            existing.clientNextSeq = (existing.clientNextSeq + 1) and 0xFFFFFFFFL
            existing.state = SessionState.FIN_WAIT
            sendAck(existing)
            runCatching { existing.upstreamSocket?.shutdownOutput() }
            if (existing.serverFinSent) {
                sessions.remove(key)?.close()
            }
        }
    }

    private fun connectSessionUpstream(session: TcpSession) {
        val dstIpBytes = ipIntToBytes(session.key.remoteIp)
        try {
            val socket = UpstreamProxyClient.connectTcp(
                server = server,
                dstHost = null,
                dstIpBytes = dstIpBytes,
                dstPort = session.key.remotePort,
                connectTimeoutMs = 8000,
                readTimeoutMs = 60000,
                protectSocket = protectSocket
            )
            if (!running.get() || session.state == SessionState.CLOSED) {
                runCatching { socket.close() }
                return
            }
            session.upstreamSocket = socket
            session.state = SessionState.ESTABLISHED
            session.touch()

            // Send SYN-ACK with MSS clamping
            val synAck = PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = TcpFlags.SYN or TcpFlags.ACK,
                window = 65535,
                mssOption = maxTcpSegmentPayload
            )
            session.serverSeq = (session.serverSeq + 1) and 0xFFFFFFFFL
            writePacket(synAck)

            relayUpstreamToTun(session, socket)
        } catch (_: Exception) {
            closeAndReset(session)
        }
    }

    private fun relayUpstreamToTun(session: TcpSession, socket: Socket) {
        val buf = ByteArray(maxTcpSegmentPayload)
        try {
            val input = socket.getInputStream()
            while (running.get() && session.state != SessionState.CLOSED) {
                val n = input.read(buf)
                if (n == -1) break
                if (n == 0) continue
                session.touch()
                bytesIn.addAndGet(n.toLong())
                val pkt = PacketCodec.buildTcpPacket(
                    srcIp = session.key.remoteIp,
                    dstIp = session.key.clientIp,
                    srcPort = session.key.remotePort,
                    dstPort = session.key.clientPort,
                    seqNum = session.serverSeq,
                    ackNum = session.clientNextSeq,
                    flags = TcpFlags.PSH or TcpFlags.ACK,
                    window = 65535,
                    payload = buf,
                    payloadOffset = 0,
                    payloadLength = n
                )
                session.serverSeq = (session.serverSeq + n) and 0xFFFFFFFFL
                writePacket(pkt)
            }
            // Send FIN+ACK on clean upstream EOF
            if (running.get() && session.state != SessionState.CLOSED) {
                session.serverFinSent = true
                val finPkt = PacketCodec.buildTcpPacket(
                    srcIp = session.key.remoteIp,
                    dstIp = session.key.clientIp,
                    srcPort = session.key.remotePort,
                    dstPort = session.key.clientPort,
                    seqNum = session.serverSeq,
                    ackNum = session.clientNextSeq,
                    flags = TcpFlags.FIN or TcpFlags.ACK,
                    window = 65535
                )
                session.serverSeq = (session.serverSeq + 1) and 0xFFFFFFFFL
                writePacket(finPkt)
            }
        } catch (_: Exception) {
            // Stream aborted or timed out
        } finally {
            sessions.remove(session.key)?.close()
        }
    }

    private fun handleUdpPacket(ip: ParsedIpv4Packet, udp: ParsedUdpDatagram) {
        if (udp.dstPort == 53 && udp.payloadLength >= 12) {
            val queryCopy = ByteArray(udp.payloadLength)
            System.arraycopy(ip.raw, udp.payloadOffset, queryCopy, 0, udp.payloadLength)
            val srcIp = ip.srcIp
            val dstIp = ip.dstIp
            val srcPort = udp.srcPort
            val dstPort = udp.dstPort
            bytesOut.addAndGet(udp.payloadLength.toLong())

            dnsPool.execute {
                relayDnsOverTcp(srcIp, dstIp, srcPort, dstPort, queryCopy)
            }
            return
        }
        // Drop non-DNS UDP (e.g. QUIC/UDP 443) so websites & Telegram use TCP through the proxy
        if (!blockNonDnsUdp) {
            // Reserved for future UDP Associate support
        }
    }

    private fun relayDnsOverTcp(
        clientIp: Int,
        dnsDstIp: Int,
        clientPort: Int,
        dnsDstPort: Int,
        query: ByteArray
    ) {
        if (!running.get() || query.size < 12) return
        val txId0 = query[0]
        val txId1 = query[1]
        val cacheKey = buildDnsCacheKey(query)
        val now = System.currentTimeMillis()

        val cached = cacheKey?.let { dnsCache[it] }
        if (cached != null && cached.expiresAtMs > now) {
            val answer = cached.response.copyOf()
            answer[0] = txId0
            answer[1] = txId1
            writePacket(PacketCodec.buildUdpPacket(dnsDstIp, clientIp, dnsDstPort, clientPort, answer))
            bytesIn.addAndGet(answer.size.toLong())
            dnsRelayed.incrementAndGet()
            return
        }

        try {
            val socket = UpstreamProxyClient.connectTcp(
                server = server,
                dstHost = dnsServerIpString,
                dstIpBytes = dnsServerIpBytes,
                dstPort = 53,
                connectTimeoutMs = 5000,
                readTimeoutMs = 5000,
                protectSocket = protectSocket
            )
            socket.use { s ->
                val out = s.getOutputStream()
                // RFC 1035 TCP DNS framing: 2-byte big-endian length prefix
                out.write((query.size ushr 8) and 0xFF)
                out.write(query.size and 0xFF)
                out.write(query)
                out.flush()

                val input = s.getInputStream()
                val lenHi = input.read()
                val lenLo = input.read()
                if (lenHi < 0 || lenLo < 0) return
                val respLen = (lenHi shl 8) or lenLo
                if (respLen < 12 || respLen > 4096) return
                val resp = readExactBytes(input, respLen) ?: return

                if (cacheKey != null) {
                    dnsCache[cacheKey] = DnsCacheEntry(resp.copyOf(), System.currentTimeMillis() + 30_000L)
                }

                bytesIn.addAndGet(resp.size.toLong())
                val count = dnsRelayed.incrementAndGet()
                if (count == 1L) {
                    onLog(LogLevel.OK, "DNS relay active via $dnsServerIpString (TCP over proxy)")
                }
                writePacket(PacketCodec.buildUdpPacket(dnsDstIp, clientIp, dnsDstPort, clientPort, resp))
            }
        } catch (e: Exception) {
            if (dnsRelayed.get() == 0L) {
                onLog(LogLevel.WARN, "DNS query retry: ${e.message ?: "proxy DNS timeout"}")
            }
        }
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(out, offset, count - offset)
            if (n <= 0) return null
            offset += n
        }
        return out
    }

    private fun buildDnsCacheKey(query: ByteArray): String? {
        if (query.size < 14) return null
        val baos = ByteArrayOutputStream(query.size - 2)
        // Skip transaction ID (bytes 0..1) so matching queries hit cache
        baos.write(query, 2, query.size - 2)
        return baos.toByteArray().contentHashCode().toString() + ":" + query.size
    }

    private fun sendAck(session: TcpSession) {
        writePacket(
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = TcpFlags.ACK,
                window = 65535
            )
        )
    }

    private fun sendRst(key: TcpKey, seq: Long, ack: Long) {
        writePacket(
            PacketCodec.buildTcpPacket(
                srcIp = key.remoteIp,
                dstIp = key.clientIp,
                srcPort = key.remotePort,
                dstPort = key.clientPort,
                seqNum = seq,
                ackNum = ack,
                flags = TcpFlags.RST or TcpFlags.ACK
            )
        )
    }

    private fun closeAndReset(session: TcpSession) {
        val removed = sessions.remove(session.key)
        if (removed != null) {
            removed.close()
            sendRst(removed.key, removed.serverSeq, removed.clientNextSeq)
        }
    }

    private fun writePacket(packet: ByteArray) {
        if (!running.get()) return
        synchronized(tunWriteLock) {
            try {
                tunOutput.write(packet)
            } catch (_: IOException) {
            }
        }
    }

    private class TcpSession(
        val key: TcpKey,
        @Volatile var clientNextSeq: Long,
        @Volatile var serverSeq: Long
    ) {
        @Volatile var state: SessionState = SessionState.CONNECTING
        @Volatile var upstreamSocket: Socket? = null
        @Volatile var serverFinSent: Boolean = false
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()

        fun touch() {
            lastActiveMs = System.currentTimeMillis()
        }

        fun isExpired(now: Long): Boolean = when (state) {
            SessionState.CONNECTING -> now - lastActiveMs > 12_000L
            SessionState.FIN_WAIT -> now - lastActiveMs > 15_000L
            SessionState.ESTABLISHED -> now - lastActiveMs > 120_000L
            SessionState.CLOSED -> true
        }

        fun close() {
            state = SessionState.CLOSED
            runCatching { upstreamSocket?.close() }
            upstreamSocket = null
        }
    }

    companion object {
        private const val TAG = "TunPacketForwarder"
        private const val MAX_SESSIONS = 128
    }
}
