package com.example.vpn.engine

import java.util.concurrent.atomic.AtomicInteger

object TcpFlags {
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10
}

data class ParsedIpv4Packet(
    val headerLength: Int,
    val totalLength: Int,
    val protocol: Int,
    val srcIp: Int,
    val dstIp: Int,
    val raw: ByteArray
) {
    val srcIpString: String get() = ipIntToString(srcIp)
    val dstIpString: String get() = ipIntToString(dstIp)
}

data class ParsedTcpSegment(
    val srcPort: Int,
    val dstPort: Int,
    val seqNum: Long,
    val ackNum: Long,
    val dataOffset: Int,
    val flags: Int,
    val window: Int,
    val payloadOffset: Int,
    val payloadLength: Int
)

data class ParsedUdpDatagram(
    val srcPort: Int,
    val dstPort: Int,
    val length: Int,
    val payloadOffset: Int,
    val payloadLength: Int
)

object PacketCodec {
    private val ipIdCounter = AtomicInteger(1)

    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    fun parseIpv4(data: ByteArray, length: Int): ParsedIpv4Packet? {
        if (length < 20) return null
        val version = (data[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (data[0].toInt() and 0x0F) * 4
        if (ihl < 20 || ihl > length) return null
        val totalLen = readU16(data, 2)
        if (totalLen < ihl || totalLen > length) return null
        val protocol = data[9].toInt() and 0xFF
        val srcIp = readI32(data, 12)
        val dstIp = readI32(data, 16)
        return ParsedIpv4Packet(
            headerLength = ihl,
            totalLength = totalLen,
            protocol = protocol,
            srcIp = srcIp,
            dstIp = dstIp,
            raw = data
        )
    }

    fun parseTcp(ip: ParsedIpv4Packet): ParsedTcpSegment? {
        val off = ip.headerLength
        if (ip.totalLength < off + 20) return null
        val d = ip.raw
        val srcPort = readU16(d, off)
        val dstPort = readU16(d, off + 2)
        val seqNum = readU32(d, off + 4)
        val ackNum = readU32(d, off + 8)
        val dataOffset = ((d[off + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || off + dataOffset > ip.totalLength) return null
        val flags = d[off + 13].toInt() and 0xFF
        val window = readU16(d, off + 14)
        val payloadOffset = off + dataOffset
        val payloadLength = ip.totalLength - payloadOffset
        return ParsedTcpSegment(
            srcPort = srcPort,
            dstPort = dstPort,
            seqNum = seqNum,
            ackNum = ackNum,
            dataOffset = dataOffset,
            flags = flags,
            window = window,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength
        )
    }

    fun parseUdp(ip: ParsedIpv4Packet): ParsedUdpDatagram? {
        val off = ip.headerLength
        if (ip.totalLength < off + 8) return null
        val d = ip.raw
        val srcPort = readU16(d, off)
        val dstPort = readU16(d, off + 2)
        val udpLen = readU16(d, off + 4)
        if (udpLen < 8 || off + udpLen > ip.totalLength) return null
        return ParsedUdpDatagram(
            srcPort = srcPort,
            dstPort = dstPort,
            length = udpLen,
            payloadOffset = off + 8,
            payloadLength = udpLen - 8
        )
    }

    fun buildTcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray? = null,
        payloadOffset: Int = 0,
        payloadLength: Int = 0,
        mssOption: Int? = null
    ): ByteArray {
        val optionsLen = if (mssOption != null) 4 else 0
        val tcpHeaderLen = 20 + optionsLen
        val totalLen = 20 + tcpHeaderLen + payloadLength
        val packet = ByteArray(totalLen)

        // IPv4 header
        packet[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        packet[1] = 0x00.toByte()
        writeU16(packet, 2, totalLen)
        writeU16(packet, 4, ipIdCounter.getAndIncrement() and 0xFFFF)
        writeU16(packet, 6, 0x4000) // Don't Fragment
        packet[8] = 64.toByte() // TTL
        packet[9] = PROTO_TCP.toByte()
        writeI32(packet, 12, srcIp)
        writeI32(packet, 16, dstIp)
        writeU16(packet, 10, internetChecksum(packet, 0, 20))

        // TCP header
        val tOff = 20
        writeU16(packet, tOff, srcPort)
        writeU16(packet, tOff + 2, dstPort)
        writeU32(packet, tOff + 4, seqNum)
        writeU32(packet, tOff + 8, ackNum)
        packet[tOff + 12] = ((tcpHeaderLen / 4) shl 4).toByte()
        packet[tOff + 13] = (flags and 0xFF).toByte()
        writeU16(packet, tOff + 14, window and 0xFFFF)
        // checksum at tOff + 16, urgent ptr at tOff + 18 = 0

        if (mssOption != null) {
            packet[tOff + 20] = 0x02 // MSS kind
            packet[tOff + 21] = 0x04 // Length 4
            writeU16(packet, tOff + 22, mssOption)
        }

        if (payload != null && payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, packet, tOff + tcpHeaderLen, payloadLength)
        }

        val tcpLen = tcpHeaderLen + payloadLength
        val checksum = transportChecksum(srcIp, dstIp, PROTO_TCP, packet, tOff, tcpLen)
        writeU16(packet, tOff + 16, checksum)
        return packet
    }

    fun buildUdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size
    ): ByteArray {
        val udpLen = 8 + payloadLength
        val totalLen = 20 + udpLen
        val packet = ByteArray(totalLen)

        // IPv4 header
        packet[0] = 0x45.toByte()
        writeU16(packet, 2, totalLen)
        writeU16(packet, 4, ipIdCounter.getAndIncrement() and 0xFFFF)
        writeU16(packet, 6, 0x4000)
        packet[8] = 64.toByte()
        packet[9] = PROTO_UDP.toByte()
        writeI32(packet, 12, srcIp)
        writeI32(packet, 16, dstIp)
        writeU16(packet, 10, internetChecksum(packet, 0, 20))

        // UDP header
        val uOff = 20
        writeU16(packet, uOff, srcPort)
        writeU16(packet, uOff + 2, dstPort)
        writeU16(packet, uOff + 4, udpLen)
        System.arraycopy(payload, payloadOffset, packet, uOff + 8, payloadLength)
        val checksum = transportChecksum(srcIp, dstIp, PROTO_UDP, packet, uOff, udpLen)
        writeU16(packet, uOff + 6, if (checksum == 0) 0xFFFF else checksum)
        return packet
    }

    private fun transportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        buf: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        var sum = 0L
        sum += (srcIp ushr 16) and 0xFFFF
        sum += srcIp and 0xFFFF
        sum += (dstIp ushr 16) and 0xFFFF
        sum += dstIp and 0xFFFF
        sum += protocol and 0xFF
        sum += length and 0xFFFF

        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }

    private fun internetChecksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }

    private fun readU16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun readI32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readU32(b: ByteArray, off: Int): Long = readI32(b, off).toLong() and 0xFFFFFFFFL

    private fun writeU16(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 8) and 0xFF).toByte()
        b[off + 1] = (value and 0xFF).toByte()
    }

    private fun writeI32(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 24) and 0xFF).toByte()
        b[off + 1] = ((value ushr 16) and 0xFF).toByte()
        b[off + 2] = ((value ushr 8) and 0xFF).toByte()
        b[off + 3] = (value and 0xFF).toByte()
    }

    private fun writeU32(b: ByteArray, off: Int, value: Long) {
        writeI32(b, off, value.toInt())
    }
}

fun ipIntToString(ip: Int): String =
    "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

fun ipIntToBytes(ip: Int): ByteArray = byteArrayOf(
    ((ip ushr 24) and 0xFF).toByte(),
    ((ip ushr 16) and 0xFF).toByte(),
    ((ip ushr 8) and 0xFF).toByte(),
    (ip and 0xFF).toByte()
)
