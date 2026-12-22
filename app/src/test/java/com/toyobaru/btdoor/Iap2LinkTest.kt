import com.toyobaru.btdoor.iap2.Iap2Link
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iap2LinkTest {
    @Test
    fun detectMarker() {
        assertArrayEquals(
            byteArrayOf(0xFF.toByte(), 0x55, 0x02, 0x00, 0xEE.toByte(), 0x10),
            Iap2Link.DETECT_MARKER
        )
    }

    @Test
    fun checksumComplement() {
        // suma = 6 → (0x100 - 6) & 0xFF = 0xFA
        assertEquals(0xFA, Iap2Link.checksum(byteArrayOf(0x01, 0x02, 0x03)))
        assertEquals(0x00, Iap2Link.checksum(byteArrayOf(0x00)))
    }

    @Test
    fun headerRoundtripWithData() {
        val p = Iap2Link.encode(0x40, 5, 3, 0x0A, ByteArray(10) { 0x41 })
        assertEquals(20, p.size) // 9 cabecera + 10 payload + 1 trailer
        // los 9 primeros bytes (checksum incluido) deben sumar 0
        var s = 0
        for (i in 0 until 9) s = (s + (p[i].toInt() and 0xFF)) and 0xFF
        assertEquals(0, s)
        val h = Iap2Link.decodeHeader(p.copyOf(9))
        assertNotNull(h)
        assertEquals(20, h!!.length)
        assertEquals(0x40, h.control)
        assertEquals(5, h.seq)
        assertEquals(3, h.ack)
        assertEquals(0x0A, h.sessionId)
        assertTrue(h.hasPayload)
        val payload = Iap2Link.decodePayload(p, h)
        assertArrayEquals(ByteArray(10) { 0x41 }, payload)
    }

    @Test
    fun encodeBareAckNoPayload() {
        val p = Iap2Link.encode(0x40, 7, 2, 0, null)
        assertEquals(9, p.size)
        assertEquals(0xFF, p[0].toInt() and 0xFF)
        assertEquals(0x5A, p[1].toInt() and 0xFF)
        val h = Iap2Link.decodeHeader(p)
        assertNotNull(h)
        assertEquals(9, h!!.length)
        assertFalse(h.hasPayload)
        assertEquals(0, Iap2Link.decodePayload(p, h)!!.size)
    }

    @Test
    fun decodeRejectsBadChecksum() {
        val p = Iap2Link.encode(0x40, 1, 0, 0, null)
        p[4] = (p[4].toInt() xor 0xFF).toByte() // corrompe control → suma ≠ 0
        assertNull(Iap2Link.decodeHeader(p))
    }

    @Test
    fun decodeRejectsBadSop() {
        val p = Iap2Link.encode(0x40, 1, 0, 0, null)
        p[1] = 0x5B
        assertNull(Iap2Link.decodeHeader(p))
    }

    @Test
    fun lspRoundtripCanonical() {
        val lsp = Iap2Link.Lsp.canonical()
        val enc = Iap2Link.encodeLsp(lsp)
        assertEquals(10 + 3 * 3, enc.size)
        // payload canónico orangecar/iap2-rs: 01 05 10 00 04 0B 00 17 03 03 + sesiones
        assertEquals(0x01, enc[0].toInt() and 0xFF)
        assertEquals(0x05, enc[1].toInt() and 0xFF)
        assertEquals(0x10, enc[2].toInt() and 0xFF)
        assertEquals(0x00, enc[3].toInt() and 0xFF)
        assertEquals(0x04, enc[4].toInt() and 0xFF)
        assertEquals(0x0B, enc[5].toInt() and 0xFF)
        assertEquals(0x00, enc[6].toInt() and 0xFF)
        assertEquals(0x17, enc[7].toInt() and 0xFF)
        assertEquals(0x03, enc[8].toInt() and 0xFF)
        assertEquals(0x03, enc[9].toInt() and 0xFF)
        val dec = Iap2Link.decodeLsp(enc)
        assertNotNull(dec)
        assertEquals(5, dec!!.maxOutgoing)
        assertEquals(0x1000, dec.maxLen)
        assertEquals(0x040B, dec.retxTimeout)
        assertEquals(0x17, dec.ackTimeout)
        assertEquals(3, dec.maxRetx)
        assertEquals(3, dec.maxAck)
        assertEquals(3, dec.sessions.size)
        assertEquals(0x0A, dec.sessions[1].id)
        assertEquals(0, dec.sessions[1].type)
        assertEquals(0x0B, dec.sessions[2].id)
        assertEquals(2, dec.sessions[2].type)
    }

    @Test
    fun signedAddAndDistanceWrap() {
        assertEquals(0, Iap2Link.signedAdd(255, 1))
        assertEquals(5, Iap2Link.signedAdd(250, 11))
        assertEquals(2, Iap2Link.distance(2, 0))
        assertEquals(254, Iap2Link.distance(1, 3))
        assertEquals(0, Iap2Link.distance(7, 7))
    }

    @Test
    fun describeRawSmoke() {
        val p = Iap2Link.encode(0x40, 5, 3, 0x0A, ByteArray(4) { 0x42 })
        val d = Iap2Link.describeRaw(p)
        assertTrue(d.contains("sop=ok"))
        assertTrue(d.contains("seq=0x05"))
        assertTrue(d.contains("hdr_ck=ok"))
        assertTrue(d.contains("pay_ck=ok"))
        assertTrue(d.contains("pay_len=4"))
    }
}
