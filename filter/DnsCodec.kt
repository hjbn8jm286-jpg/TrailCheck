package com.xyj19.ydsjxy.adblock

import java.net.Inet4Address

/**
 * 最小 DNS 编解码器。
 *
 * 只实现去广告需要的那部分：解析 question 里的域名与类型，
 * 以及把响应包回成一条合法的 IPv4/UDP 报文塞回 tun。
 */
object DnsCodec {

    const val TYPE_A = 1
    const val TYPE_AAAA = 28

    data class Question(
        val id: Int,
        val host: String,
        val type: Int,
        val qclass: Int,
        /** question 段结束位置（相对 query 起点），用于原样回写 */
        val questionEnd: Int,
    )

    /** 解析 DNS 查询的 question 段；不是合法 query 时返回 null。 */
    fun parseQuestion(msg: ByteArray, len: Int): Question? {
        if (len < 12) return null
        val id = ((msg[0].toInt() and 0xFF) shl 8) or (msg[1].toInt() and 0xFF)
        val qdCount = ((msg[4].toInt() and 0xFF) shl 8) or (msg[5].toInt() and 0xFF)
        if (qdCount < 1) return null

        var off = 12
        val sb = StringBuilder()
        var terminated = false
        while (off < len) {
            val labelLen = msg[off].toInt() and 0xFF
            off++
            if (labelLen == 0) {
                terminated = true
                break
            }
            // 查询段里不该出现压缩指针
            if ((labelLen and 0xC0) != 0) return null
            if (off + labelLen > len) return null
            for (i in 0 until labelLen) {
                val b = msg[off + i].toInt() and 0xFF
                sb.append(if (b in 33..126) b.toChar() else '.')
            }
            sb.append('.')
            off += labelLen
        }
        if (!terminated) return null
        if (off + 4 > len) return null

        val type = ((msg[off].toInt() and 0xFF) shl 8) or (msg[off + 1].toInt() and 0xFF)
        val qclass = ((msg[off + 2].toInt() and 0xFF) shl 8) or (msg[off + 3].toInt() and 0xFF)
        val host = sb.toString().trimEnd('.').lowercase()
        if (host.isEmpty()) return null
        return Question(id, host, type, qclass, off + 4)
    }

    /**
     * 构造「被拦截」的响应。
     *
     * A 查询回 0.0.0.0，让连接立刻失败而不是等超时；
     * AAAA 回空记录，防止 App 拿到 IPv6 地址后绕过 DNS 层的拦截。
     */
    fun buildBlockedResponse(q: Question, query: ByteArray): ByteArray {
        val questionLen = q.questionEnd - 12
        val answerCount = if (q.type == TYPE_A) 1 else 0
        val out = ByteArray(12 + questionLen + answerCount * 16)

        val queryFlags = ((query[2].toInt() and 0xFF) shl 8) or (query[3].toInt() and 0xFF)
        val rd = queryFlags and 0x0100
        // QR=1(响应) AA=1(权威应答) RA=1(递归可用) RCODE=0(无错误)
        val flags = 0x8000 or 0x0400 or 0x0080 or rd

        out[0] = (q.id shr 8).toByte()
        out[1] = (q.id and 0xFF).toByte()
        out[2] = (flags shr 8).toByte()
        out[3] = (flags and 0xFF).toByte()
        out[4] = 0
        out[5] = 1                       // QDCOUNT
        out[6] = 0
        out[7] = answerCount.toByte()    // ANCOUNT
        System.arraycopy(query, 12, out, 12, questionLen)

        if (answerCount == 1) {
            var o = 12 + questionLen
            out[o] = 0xC0.toByte()        // 指向 question 名的指针
            out[o + 1] = 0x0C.toByte()
            out[o + 2] = 0
            out[o + 3] = TYPE_A.toByte()
            out[o + 4] = 0
            out[o + 5] = 1                // class IN
            out[o + 6] = 0
            out[o + 7] = 60               // TTL 60s：规则撤掉后很快恢复
            out[o + 8] = 0
            out[o + 9] = 4                // RDLENGTH
            // RDATA = 0.0.0.0
        }
        return out
    }

    /** 把 DNS 响应包回一条 IPv4/UDP 报文，源地址换成 tun 地址。 */
    fun buildUdpReply(
        srcIp: Inet4Address,
        dstIp: Inet4Address,
        dstPort: Int,
        payload: ByteArray,
        ipId: Int,
    ): ByteArray {
        val total = 20 + 8 + payload.size
        val buf = ByteArray(total)

        buf[0] = 0x45
        buf[1] = 0
        buf[2] = (total shr 8).toByte()
        buf[3] = (total and 0xFF).toByte()
        buf[4] = (ipId shr 8).toByte()
        buf[5] = (ipId and 0xFF).toByte()
        buf[6] = 0
        buf[7] = 0
        buf[8] = 64
        buf[9] = 17                        // UDP
        buf[10] = 0
        buf[11] = 0                        // 校验和稍后填
        System.arraycopy(srcIp.address, 0, buf, 12, 4)
        System.arraycopy(dstIp.address, 0, buf, 16, 4)

        val udpLen = 8 + payload.size
        buf[20] = 0
        buf[21] = 53                       // 源端口 53
        buf[22] = (dstPort shr 8).toByte()
        buf[23] = (dstPort and 0xFF).toByte()
        buf[24] = (udpLen shr 8).toByte()
        buf[25] = (udpLen and 0xFF).toByte()
        buf[26] = 0
        buf[27] = 0                        // UDP 校验和稍后填
        System.arraycopy(payload, 0, buf, 28, payload.size)

        val ipSum = checksum(buf, 0, 20)
        buf[10] = (ipSum shr 8).toByte()
        buf[11] = (ipSum and 0xFF).toByte()

        val udpSum = udpChecksum(srcIp, dstIp, buf, 20, udpLen)
        buf[26] = (udpSum shr 8).toByte()
        buf[27] = (udpSum and 0xFF).toByte()
        return buf
    }

    /** RFC 1071 互联网校验和。 */
    fun checksum(data: ByteArray, off: Int, len: Int): Int {
        var sum = 0
        var i = 0
        while (i + 1 < len) {
            sum += ((data[off + i].toInt() and 0xFF) shl 8) or (data[off + i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < len) sum += (data[off + i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }

    /** UDP 校验和含伪首部。 */
    fun udpChecksum(src: Inet4Address, dst: Inet4Address, buf: ByteArray, off: Int, udpLen: Int): Int {
        var sum = 0
        fun add16(v: Int) { sum += v }
        add16(((src.address[0].toInt() and 0xFF) shl 8) or (src.address[1].toInt() and 0xFF))
        add16(((src.address[2].toInt() and 0xFF) shl 8) or (src.address[3].toInt() and 0xFF))
        add16(((dst.address[0].toInt() and 0xFF) shl 8) or (dst.address[1].toInt() and 0xFF))
        add16(((dst.address[2].toInt() and 0xFF) shl 8) or (dst.address[3].toInt() and 0xFF))
        add16(17)
        add16(udpLen)

        var i = 0
        while (i + 1 < udpLen) {
            add16(((buf[off + i].toInt() and 0xFF) shl 8) or (buf[off + i + 1].toInt() and 0xFF))
            i += 2
        }
        if (i < udpLen) add16((buf[off + i].toInt() and 0xFF) shl 8)

        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val c = sum.inv() and 0xFFFF
        return if (c == 0) 0xFFFF else c
    }
}
