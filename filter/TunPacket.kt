package com.xyj19.ydsjxy.adblock

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * tun 里的一帧报文。
 *
 * 抽出来单独放，是为了能在 JVM 上直接喂字节做测试——
 * 真机/模拟器上跑不通的时候，这是唯一能验证「字节层面确实正确」的办法。
 */
object TunPacket {

    const val DNS_PORT = 53



    data class Query(
        /** 客户端 IP。 */
        val clientIp: InetAddress,
        /** 客户端当时查询的 DNS 服务器 IP。 */
        val serverIp: InetAddress,
        /** 客户端的源端口。 */
        val clientPort: Int,
        val question: DnsCodec.Question,
        /** DNS 报文本身（不含 IP/UDP 头）。 */
        val payload: ByteArray,
        /**
         * 传输层协议。UDP 走原来的路子；TCP 的 DNS 要先剥 2 字节长度前缀，
         * 回包也得把长度前缀加回去。
         */
        val isTcp: Boolean = false,
    )

    /**
     * 从 tun 的一帧里解析出 DNS 查询。
     *
     * 认 IPv4 + UDP/TCP + 目的端口 53，其余一律返回 null（直接忽略）。
     *
     * TCP 也要认：DNS 应答放不下时（EDNS0 大响应）客户端会回退到 TCP，
     * 不少解析库默认就用 TCP，漏了它等于漏掉一大半查询。
     */
    fun parseDnsQuery(buf: ByteArray, len: Int): Query? {
        if (len < 28) return null
        val version = (buf[0].toInt() and 0xF0) shr 4
        if (version == 6) return parseDnsQueryV6(buf, len)
        if (version != 4) return null
        val ihl = (buf[0].toInt() and 0x0F) * 4
        if (ihl < 20 || len < ihl + 8) return null
        val proto = buf[9].toInt() and 0xFF
        val isTcp = proto == 6
        if (proto != 17 && !isTcp) return null                        // 只处理 UDP/TCP

        val l4Off = ihl
        val dstPort = ((buf[l4Off + 2].toInt() and 0xFF) shl 8) or (buf[l4Off + 3].toInt() and 0xFF)
        if (dstPort != DNS_PORT) return null

        val srcPort = ((buf[l4Off].toInt() and 0xFF) shl 8) or (buf[l4Off + 1].toInt() and 0xFF)
        val totalLen = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)

        val payload: ByteArray
        if (isTcp) {
            // TCP 头长 = 数据偏移 * 4
            val tcpHeaderLen = ((buf[l4Off + 12].toInt() and 0xF0) shr 4) * 4
            if (tcpHeaderLen < 20 || l4Off + tcpHeaderLen + 2 > len) return null
            val dnsOff = l4Off + tcpHeaderLen
            // DNS over TCP：报文前面有 2 字节长度
            val msgLen = ((buf[dnsOff].toInt() and 0xFF) shl 8) or (buf[dnsOff + 1].toInt() and 0xFF)
            if (msgLen <= 0 || dnsOff + 2 + msgLen > len) return null
            payload = buf.copyOfRange(dnsOff + 2, dnsOff + 2 + msgLen)
        } else {
            val payloadLen = (if (totalLen > 0) totalLen else len) - l4Off - 8
            if (payloadLen <= 0 || l4Off + 8 + payloadLen > len) return null
            payload = buf.copyOfRange(l4Off + 8, l4Off + 8 + payloadLen)
        }

        val clientIp = inet4(buf, 12) ?: return null
        val serverIp = inet4(buf, 16) ?: return null
        val q = DnsCodec.parseQuestion(payload, payload.size) ?: return null
        return Query(clientIp, serverIp, srcPort, q, payload, isTcp)
    }

    private fun parseDnsQueryV6(buf: ByteArray, len: Int): Query? {
        val payloadLen = ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
        var nextHeader = buf[6].toInt() and 0xFF
        var l4Off = 40

        // 跳过扩展头
        while (true) {
            when (nextHeader) {
                0, 43, 60 -> {   // Hop-by-Hop, Routing, Destination Options
                    if (l4Off + 2 > len) return null
                    val extLen = (buf[l4Off + 1].toInt() and 0xFF) + 1
                    nextHeader = buf[l4Off].toInt() and 0xFF
                    l4Off += extLen * 8
                }
                44 -> {          // Fragment
                    if (l4Off + 8 > len) return null
                    nextHeader = buf[l4Off].toInt() and 0xFF
                    l4Off += 8
                }
                else -> break
            }
            if (l4Off >= len) return null
        }

        if (nextHeader != 17 && nextHeader != 6) return null       // 只处理 UDP/TCP
        if (l4Off + 8 > len) return null

        val isTcp = nextHeader == 6
        val dstPort = ((buf[l4Off + 2].toInt() and 0xFF) shl 8) or (buf[l4Off + 3].toInt() and 0xFF)
        if (dstPort != DNS_PORT) return null
        val srcPort = ((buf[l4Off].toInt() and 0xFF) shl 8) or (buf[l4Off + 1].toInt() and 0xFF)

        val payload: ByteArray
        if (isTcp) {
            val tcpHeaderLen = ((buf[l4Off + 12].toInt() and 0xF0) shr 4) * 4
            if (tcpHeaderLen < 20 || l4Off + tcpHeaderLen + 2 > len) return null
            val dnsOff = l4Off + tcpHeaderLen
            val msgLen = ((buf[dnsOff].toInt() and 0xFF) shl 8) or (buf[dnsOff + 1].toInt() and 0xFF)
            if (msgLen <= 0 || dnsOff + 2 + msgLen > len) return null
            payload = buf.copyOfRange(dnsOff + 2, dnsOff + 2 + msgLen)
        } else {
            val udpLen = ((buf[l4Off + 4].toInt() and 0xFF) shl 8) or (buf[l4Off + 5].toInt() and 0xFF)
            var end = l4Off + 8 + udpLen
            if (udpLen <= 0 || end > len) end = len
            if (end <= l4Off + 8) return null
            payload = buf.copyOfRange(l4Off + 8, end)
        }

        val clientIp = inet6(buf, 8) ?: return null
        val serverIp = inet6(buf, 24) ?: return null
        val q = DnsCodec.parseQuestion(payload, payload.size) ?: return null
        return Query(clientIp, serverIp, srcPort, q, payload, isTcp)
    }

    /** 组装「被拦截」的响应帧，直接可以写回 tun。 */
    fun buildBlockedReply(query: Query): ByteArray {
        val dns = DnsCodec.buildBlockedResponse(query.question, query.payload)
        return if (query.isTcp) {
            buildTcpReply(query, dns)
        } else if (query.clientIp is Inet6Address) {
            buildUdpReplyV6(query, dns)
        } else {
            DnsCodec.buildUdpReply(
                query.serverIp as Inet4Address, query.clientIp as Inet4Address,
                query.clientPort, dns, 1
            )
        }
    }

    /** 组装「放行」的响应帧（上游的真实应答）。 */
    fun buildForwardedReply(query: Query, response: ByteArray): ByteArray =
        if (query.isTcp) {
            buildTcpReply(query, response)
        } else if (query.clientIp is Inet6Address) {
            buildUdpReplyV6(query, response)
        } else {
            DnsCodec.buildUdpReply(
                query.serverIp as Inet4Address, query.clientIp as Inet4Address,
                query.clientPort, response, 1
            )
        }

    /**
     * 组装 IPv6 的 UDP 回包。
     *
     * IPv6 头固定 40 字节：版本(4) + 流量类别(4) + 流标签(20) + 载荷长度(16)
     * + 下一头(8) + 跳数(8)，然后 16 字节源地址 + 16 字节目的地址。
     * IPv6 没有头校验和，UDP 校验和是可选的（填 0 表示不算）。
     */
    private fun buildUdpReplyV6(query: Query, dns: ByteArray): ByteArray {
        val src = query.serverIp as Inet6Address
        val dst = query.clientIp as Inet6Address
        val udpLen = 8 + dns.size
        val total = 40 + udpLen
        val buf = ByteArray(total)

        // ---- IPv6 头 ----
        buf[0] = 0x60                                   // 版本 6
        buf[1] = 0
        buf[2] = 0
        buf[3] = 0                                       // 流量类别 + 流标签
        buf[4] = ((udpLen shr 8) and 0xFF).toByte()
        buf[5] = (udpLen and 0xFF).toByte()               // 载荷长度
        buf[6] = 17                                      // 下一头 = UDP
        buf[7] = 64                                      // 跳数
        System.arraycopy(src.address, 0, buf, 8, 16)
        System.arraycopy(dst.address, 0, buf, 24, 16)

        // ---- UDP 头 ----
        val t = 40
        buf[t] = 0                                       // 源端口 53（大端）
        buf[t + 1] = 53
        buf[t + 2] = ((query.clientPort shr 8) and 0xFF).toByte()
        buf[t + 3] = (query.clientPort and 0xFF).toByte()
        buf[t + 4] = ((udpLen shr 8) and 0xFF).toByte()
        buf[t + 5] = (udpLen and 0xFF).toByte()
        buf[t + 6] = 0
        buf[t + 7] = 0                                   // 校验和：IPv6 里填 0 表示不算
        System.arraycopy(dns, 0, buf, 48, dns.size)
        return buf
    }

    /**
     * 组装 TCP 回包。
     *
     * TCP 比 UDP 多两样东西：DNS 报文前面有 2 字节长度前缀，
     * 回包要带 ACK 号让客户端认这个连接。
     */
    private fun buildTcpReply(query: Query, dns: ByteArray): ByteArray {
        val dnsWithLen = ByteArray(2 + dns.size)
        dnsWithLen[0] = ((dns.size shr 8) and 0xFF).toByte()
        dnsWithLen[1] = (dns.size and 0xFF).toByte()
        System.arraycopy(dns, 0, dnsWithLen, 2, dns.size)

        val ipHeaderLen = 20
        val tcpHeaderLen = 20
        val total = ipHeaderLen + tcpHeaderLen + dnsWithLen.size
        val buf = ByteArray(total)
        val srcV4 = query.serverIp as Inet4Address
        val dstV4 = query.clientIp as Inet4Address

        // ---- IP 头 ----
        buf[0] = 0x45
        buf[2] = ((total shr 8) and 0xFF).toByte()
        buf[3] = (total and 0xFF).toByte()
        buf[4] = 0
        buf[5] = 1
        buf[8] = 64
        buf[9] = 6                                   // TCP
        System.arraycopy(srcV4.address, 0, buf, 12, 4)
        System.arraycopy(dstV4.address, 0, buf, 16, 4)

        // ---- TCP 头 ----
        // 布局：0-1 源端口  2-3 目的端口  4-7 序列号  8-11 确认号
        //       12 数据偏移+保留  13 标志位  14-15 窗口  16-17 校验和  18-19 紧急指针
        val t = ipHeaderLen
        buf[t] = ((DNS_PORT shr 8) and 0xFF).toByte()          // 源端口 53
        buf[t + 1] = (DNS_PORT and 0xFF).toByte()
        buf[t + 2] = ((query.clientPort shr 8) and 0xFF).toByte()   // 目的端口
        buf[t + 3] = (query.clientPort and 0xFF).toByte()
        buf[t + 4] = 0                                         // 序列号
        buf[t + 5] = 0
        buf[t + 6] = 0
        buf[t + 7] = 0
        buf[t + 8] = 0                                         // 确认号
        buf[t + 9] = 0
        buf[t + 10] = 0
        buf[t + 11] = 0
        buf[t + 12] = 0x50.toByte()                            // 数据偏移 5 * 4 = 20
        buf[t + 13] = 0x18.toByte()                            // PSH|ACK
        buf[t + 14] = 0xFF.toByte()                            // 窗口
        buf[t + 15] = 0xFF.toByte()
        buf[t + 16] = 0                                        // 校验和，稍后填
        buf[t + 17] = 0
        buf[t + 18] = 0                                        // 紧急指针
        buf[t + 19] = 0
        System.arraycopy(dnsWithLen, 0, buf, ipHeaderLen + tcpHeaderLen, dnsWithLen.size)

        val ipSum = DnsCodec.checksum(buf, 0, ipHeaderLen)
        buf[10] = ((ipSum shr 8) and 0xFF).toByte()
        buf[11] = (ipSum and 0xFF).toByte()

        val tcpSum = tcpChecksum(
            srcV4, dstV4, buf, ipHeaderLen, tcpHeaderLen + dnsWithLen.size
        )
        buf[ipHeaderLen + 16] = ((tcpSum shr 8) and 0xFF).toByte()
        buf[ipHeaderLen + 17] = (tcpSum and 0xFF).toByte()
        return buf
    }

    /** TCP 校验和：伪首部 + TCP 头 + 数据。 */
    private fun tcpChecksum(
        src: Inet4Address,
        dst: Inet4Address,
        buf: ByteArray,
        off: Int,
        len: Int,
    ): Int {
        var sum = 0
        fun add16(v: Int) { sum += v }
        add16(((src.address[0].toInt() and 0xFF) shl 8) or (src.address[1].toInt() and 0xFF))
        add16(((src.address[2].toInt() and 0xFF) shl 8) or (src.address[3].toInt() and 0xFF))
        add16(((dst.address[0].toInt() and 0xFF) shl 8) or (dst.address[1].toInt() and 0xFF))
        add16(((dst.address[2].toInt() and 0xFF) shl 8) or (dst.address[3].toInt() and 0xFF))
        add16(6)                                               // 协议号 TCP
        add16(len)
        var i = 0
        while (i + 1 < len) {
            add16(((buf[off + i].toInt() and 0xFF) shl 8) or (buf[off + i + 1].toInt() and 0xFF))
            i += 2
        }
        if (i < len) add16((buf[off + i].toInt() and 0xFF) shl 8)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val c = sum.inv() and 0xFFFF
        return if (c == 0) 0xFFFF else c
    }

    private fun inet4(buf: ByteArray, off: Int): Inet4Address? = try {
        java.net.InetAddress.getByAddress(buf.copyOfRange(off, off + 4)) as? Inet4Address
    } catch (e: Exception) {
        null
    }

    private fun inet6(buf: ByteArray, off: Int): Inet6Address? = try {
        java.net.InetAddress.getByAddress(buf.copyOfRange(off, off + 16)) as? Inet6Address
    } catch (e: Exception) {
        null
    }
}
