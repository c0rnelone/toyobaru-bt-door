package com.toyobaru.btdoor.iap2

/**
 * Codec de link iAP2 — puro JVM (testeable).
 *
 * Fuentes (regla viva: gana la captura real; esto es lo verificado en corpus):
 *  - skill gr86-radio-firmware references/iap2-protocolo.md (verificado contra
 *    capturas orangecar/catplay): DETECT FF 55 02 00 EE 10, bits de control,
 *    DATA = 0x40 puro, bare-ACK con el seq del último DATA, checksum.
 *  - usenocturne/iap2-rs src/packet.rs (GPL-3; orangecar lo porteó): cabecera
 *    FF 5A + len BE16 + control + seq + ack + session + checksum (9 B),
 *    trailer de checksum de payload, validación suma==0.
 *  - wiomoc/iap2 link_layer.py: LSP '>BBHHHBB' + sesiones de 3 B, máquina
 *    SYN/ACK/EAK, sesiones Control 0x0A / EA 0x0B.
 * Distribuido bajo GPL-3 (ver LICENSE en la raíz).
 */
object Iap2Link {
    /** Marker de detección oficial iAP2 (único con FF 55; el resto FF 5A). */
    val DETECT_MARKER = byteArrayOf(0xFF.toByte(), 0x55, 0x02, 0x00, 0xEE.toByte(), 0x10)

    const val SYNC = 0xFF
    const val SOP = 0x5A
    const val CTRL_SYN = 0x80
    const val CTRL_ACK = 0x40
    const val CTRL_EAK = 0x20
    const val CTRL_RST = 0x10
    const val CTRL_SLP = 0x08
    const val HEADER_SIZE = 9

    // ids de sesión por defecto (la tabla real la negotiated via LSP del peer)
    const val SESSION_CONTROL = 0x0A
    const val SESSION_EA = 0x0B

    /** Checksum de complemento a dos: (0x100 - suma) & 0xFF. */
    fun checksum(bytes: ByteArray, offset: Int = 0, len: Int = bytes.size - offset): Int {
        var sum = 0
        for (i in offset until offset + len) sum = (sum + (bytes[i].toInt() and 0xFF)) and 0xFF
        return (-sum) and 0xFF
    }

    fun signedAdd(a: Int, b: Int): Int = (a + b) and 0xFF

    fun distance(a: Int, b: Int): Int = if (a >= b) a - b else a + 256 - b

    fun hex2(v: Int): String = String.format("%02X", v and 0xFF)

    /**
     * Codifica un paquete de link. payload == null/empty → paquete sin payload
     * (len=9). Con payload: len = 9 + payload + 1 (trailer de checksum).
     * El checksum de cabecera cubre los bytes 0..7; la validación suma los 9
     * (incluido el checksum) y debe dar 0.
     */
    fun encode(control: Int, seq: Int, ack: Int, sessionId: Int, payload: ByteArray?): ByteArray {
        val hasPayload = payload != null && payload.isNotEmpty()
        val len = HEADER_SIZE + (payload?.size ?: 0) + (if (hasPayload) 1 else 0)
        require(len <= 0xFFFF) { "paquete demasiado largo: $len" }
        val out = ByteArray(len)
        out[0] = SYNC.toByte()
        out[1] = SOP.toByte()
        out[2] = ((len shr 8) and 0xFF).toByte()
        out[3] = (len and 0xFF).toByte()
        out[4] = (control and 0xFF).toByte()
        out[5] = (seq and 0xFF).toByte()
        out[6] = (ack and 0xFF).toByte()
        out[7] = (sessionId and 0xFF).toByte()
        out[8] = checksum(out, 0, 8).toByte()
        if (hasPayload) {
            payload!!.copyInto(out, HEADER_SIZE)
            out[len - 1] = checksum(payload!!, 0, payload!!.size).toByte()
        }
        return out
    }

    data class Header(
        val length: Int,
        val control: Int,
        val seq: Int,
        val ack: Int,
        val sessionId: Int,
    ) {
        val hasPayload: Boolean get() = length > HEADER_SIZE
    }

    /** Decodifica la cabecera (9 B). null si SOP/checksum inválidos. */
    fun decodeHeader(b: ByteArray): Header? {
        if (b.size < HEADER_SIZE) return null
        if ((b[0].toInt() and 0xFF) != SYNC || (b[1].toInt() and 0xFF) != SOP) return null
        val length = ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
        if (length < HEADER_SIZE || length > 0xFFFF) return null
        var sum = 0
        for (i in 0 until HEADER_SIZE) sum = (sum + (b[i].toInt() and 0xFF)) and 0xFF
        if (sum != 0) return null // los 9 bytes (checksum incluido) deben sumar 0
        return Header(length, b[4].toInt() and 0xFF, b[5].toInt() and 0xFF,
            b[6].toInt() and 0xFF, b[7].toInt() and 0xFF)
    }

    /** Extrae el payload validando el checksum del trailer. null si es inválido. */
    fun decodePayload(b: ByteArray, header: Header): ByteArray? {
        if (!header.hasPayload) return ByteArray(0)
        if (b.size < header.length) return null
        val region = b.copyOfRange(HEADER_SIZE, header.length) // payload + trailer
        var sum = 0
        for (x in region) sum = (sum + (x.toInt() and 0xFF)) and 0xFF
        if (sum != 0) return null
        return region.copyOfRange(0, region.size - 1)
    }

    data class LspSession(val id: Int, val type: Int, val version: Int)

    data class Lsp(
        val version: Int = 1,
        val maxOutgoing: Int = 5,
        val maxLen: Int = 4096,
        val retxTimeout: Int = 1035,
        val ackTimeout: Int = 23,
        val maxRetx: Int = 3,
        val maxAck: Int = 3,
        val sessions: List<LspSession> = listOf(
            LspSession(0x01, 1, 2), LspSession(0x0A, 0, 1), LspSession(0x0B, 2, 1)
        ),
    ) {
        companion object {
            /**
             * Payload canónico orangecar/iap2-rs syn():
             * 01 05 1000 040B 0017 03 03 + sesiones (01,01,02)(0A,00,01)(0B,02,01)
             */
            fun canonical(): Lsp = Lsp(
                maxOutgoing = 5, maxLen = 0x1000, retxTimeout = 0x040B,
                ackTimeout = 0x17, maxRetx = 3, maxAck = 3,
                sessions = listOf(
                    LspSession(0x01, 1, 2), LspSession(0x0A, 0, 1), LspSession(0x0B, 2, 1)
                ),
            )
        }
    }

    /** LSP: '>BBHHHBB' (10 B) + sesiones de 3 B (id, type, version). */
    fun encodeLsp(lsp: Lsp): ByteArray {
        val out = ByteArray(10 + lsp.sessions.size * 3)
        out[0] = (lsp.version and 0xFF).toByte()
        out[1] = (lsp.maxOutgoing and 0xFF).toByte()
        out[2] = ((lsp.maxLen shr 8) and 0xFF).toByte()
        out[3] = (lsp.maxLen and 0xFF).toByte()
        out[4] = ((lsp.retxTimeout shr 8) and 0xFF).toByte()
        out[5] = (lsp.retxTimeout and 0xFF).toByte()
        out[6] = ((lsp.ackTimeout shr 8) and 0xFF).toByte()
        out[7] = (lsp.ackTimeout and 0xFF).toByte()
        out[8] = (lsp.maxRetx and 0xFF).toByte()
        out[9] = (lsp.maxAck and 0xFF).toByte()
        lsp.sessions.forEachIndexed { i, s ->
            out[10 + i * 3] = (s.id and 0xFF).toByte()
            out[11 + i * 3] = (s.type and 0xFF).toByte()
            out[12 + i * 3] = (s.version and 0xFF).toByte()
        }
        return out
    }

    fun decodeLsp(p: ByteArray): Lsp? {
        if (p.size < 10) return null
        val version = p[0].toInt() and 0xFF
        if (version != 1) return null
        fun u16(i: Int) = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
        val sessions = ArrayList<LspSession>()
        var i = 10
        while (i + 2 < p.size) {
            sessions.add(LspSession(p[i].toInt() and 0xFF, p[i + 1].toInt() and 0xFF, p[i + 2].toInt() and 0xFF))
            i += 3
        }
        return Lsp(version, p[1].toInt() and 0xFF, u16(2), u16(4), u16(6),
            p[8].toInt() and 0xFF, p[9].toInt() and 0xFF, sessions)
    }

    /** Descripción legible de un paquete crudo para el log de banco (estilo orangecar describe_raw). */
    fun describeRaw(d: ByteArray): String {
        if (d.size < 6) return "<${d.size} B: demasiado corto>"
        val sopOk = (d[0].toInt() and 0xFF) == SYNC && (d[1].toInt() and 0xFF) == SOP
        val len = ((d[2].toInt() and 0xFF) shl 8) or (d[3].toInt() and 0xFF)
        val ctrl = d[4].toInt() and 0xFF
        val bits = StringBuilder()
        if (ctrl and CTRL_SYN != 0) bits.append("SYN|")
        if (ctrl and CTRL_ACK != 0) bits.append("ACK|")
        if (ctrl and CTRL_EAK != 0) bits.append("EAK|")
        if (ctrl and CTRL_RST != 0) bits.append("RST|")
        if (ctrl and CTRL_SLP != 0) bits.append("SLP|")
        val sb = StringBuilder()
        sb.append("sop=").append(if (sopOk) "ok" else "BAD").append(" len=").append(len)
            .append(" ctrl=0x").append(hex2(ctrl)).append(" [").append(bits).append("]")
        sb.append(" seq=0x").append(hex2(d[5].toInt()))
        if (d.size >= HEADER_SIZE) {
            sb.append(" ack=0x").append(hex2(d[6].toInt())).append(" ses=0x").append(hex2(d[7].toInt()))
            var s = 0
            for (i in 0 until HEADER_SIZE) s = (s + (d[i].toInt() and 0xFF)) and 0xFF
            sb.append(" hdr_ck=").append(if (s == 0) "ok" else "BAD")
            if (len > HEADER_SIZE && d.size >= len) {
                var ps = 0
                for (i in HEADER_SIZE until len) ps = (ps + (d[i].toInt() and 0xFF)) and 0xFF
                sb.append(" pay_len=").append(len - HEADER_SIZE - 1)
                    .append(" pay_ck=").append(if (ps == 0) "ok" else "BAD")
            }
        }
        return sb.toString()
    }
}
