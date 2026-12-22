package com.toyobaru.btdoor.iap2

import android.os.Handler
import android.os.Looper
import com.toyobaru.btdoor.bt.RfcommLink
import java.io.ByteArrayOutputStream

/**
 * Máquina de estados de link iAP2 sobre el pipe RFCOMM:
 * DETECT → NEGOTIATE → NORMAL (→ DEAD).
 *
 * Reglas del skill (verificadas contra capturas):
 *  - El device NO inicia: se espera el DETECT (FF 55 02 00 EE 10) del host y se
 *    hace UN eco (nunca re-ecoar el eco del eco).
 *  - En SYN se ESPEJA la tabla de sesiones + timings del peer (counter_propose).
 *  - DATA viaja con control 0x40 puro (el bit 0x08 es SLP, no "hay sesión");
 *    el session id va en el byte 7 de la cabecera.
 *  - Bare-ACK lleva el seq del ÚLTIMO DATA enviado (no consume secuencia).
 * Simplificación sobre wiomoc: sin retransmisión propia de link (RFCOMM ya es
 * confiable sobre BT) y EAK solo logged.
 */
class Iap2Session(private val link: RfcommLink, private val log: (String) -> Unit) {
    enum class State { IDLE, DETECT, NEGOTIATE, NORMAL, DEAD }

    @Volatile var state = State.IDLE
        private set
    @Volatile var lsp = Iap2Link.Lsp.canonical()
        private set

    /** -1 = deducir de la tabla LSP del peer (tipo 1 = FileTransfer); fallback configurable. */
    @Volatile var ftSessionId = -1
    var ftSessionIdFallback = 0x01 // iap2-rs FILE_TRANSFER_SESSION_ID por defecto

    var initiateDetect = false // por defecto esperas el DETECT de la HU
    var echoDetect = true
    var synAckMirror = true

    /** Control byte de los DATA salientes. 0x40 = ACK|data (skill: «DATA=0x40 puro»);
     *  0x00 = data pura (orangecar packet.rs Data=0x00 + ESP32 rmroller).
     *  Arbitraje fino PENDIENTE (banco fase C, A/B vía UI) — el wire de esta HU nunca
     *  se validó: el harness VM probó solo la capa FT in-process. */
    @Volatile var dataControl = Iap2Link.CTRL_ACK
    var onSessionData: ((Int, ByteArray) -> Unit)? = null
    var onStateChanged: ((State) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val sendLock = Any()
    private val inBuf = ByteArrayOutputStream()
    private val controlBuffer = ByteArrayOutputStream()
    private val eaStreams = HashMap<Int, ByteArrayOutputStream>()
    private var sentPsn = 0
    private var lastReceivedPsn = 0
    private var echoedDetect = false
    private var synSent = false
    private var cumAckCount = 0
    private var detectRetry: Runnable? = null
    private var synRetry: Runnable? = null

    fun start() {
        synchronized(inBuf) { inBuf.reset() }
        controlBuffer.reset()
        eaStreams.clear()
        sentPsn = 0
        lastReceivedPsn = 0
        echoedDetect = false
        synSent = false
        cumAckCount = 0
        lsp = Iap2Link.Lsp.canonical()
        setState(State.DETECT)
        if (initiateDetect) scheduleDetectRetry()
        log("iAP2 session: DETECT (initiateDetect=$initiateDetect echoDetect=$echoDetect " +
            "synAckMirror=$synAckMirror ftSessionId=$ftSessionId dataControl=0x${Iap2Link.hex2(dataControl)})")
    }

    fun stop() {
        detectRetry?.let { handler.removeCallbacks(it) }
        detectRetry = null
        synRetry?.let { handler.removeCallbacks(it) }
        synRetry = null
        setState(State.IDLE)
        log("iAP2 session: IDLE")
    }

    private fun setState(s: State) {
        state = s
        handler.post { onStateChanged?.invoke(s) }
    }

    private fun scheduleDetectRetry() {
        val r = object : Runnable {
            override fun run() {
                if (state != State.DETECT) return
                sendRaw(Iap2Link.DETECT_MARKER)
                log("TX detect marker FF 55 02 00 EE 10")
                handler.postDelayed(this, 1000)
            }
        }
        detectRetry = r
        handler.postDelayed(r, 100)
    }

    private fun scheduleSynRetry() {
        val r = object : Runnable {
            override fun run() {
                if (state != State.NEGOTIATE) return
                if (!synSent) sendSyn()
                handler.postDelayed(this, 500)
            }
        }
        synRetry = r
        handler.postDelayed(r, 100)
    }

    private fun sendRaw(bytes: ByteArray): Boolean = synchronized(sendLock) { link.send(bytes) }

    private fun sendSyn() {
        val p = Iap2Link.encode(Iap2Link.CTRL_SYN, sentPsn, lastReceivedPsn, 0, Iap2Link.encodeLsp(lsp))
        sendRaw(p)
        sentPsn = Iap2Link.signedAdd(sentPsn, 1)
        synSent = true
        log("TX SYN (maxOut=${lsp.maxOutgoing} maxLen=${lsp.maxLen} sesiones=${lsp.sessions.size})")
    }

    private fun sendBareAck(ackNum: Int) {
        // bare-ACK lleva el seq del ÚLTIMO DATA enviado — NO consume secuencia
        val p = Iap2Link.encode(Iap2Link.CTRL_ACK, sentPsn, ackNum, 0, null)
        sendRaw(p)
        log("TX ACK seq=${Iap2Link.hex2(sentPsn)} ack=${Iap2Link.hex2(ackNum)}")
    }

    fun feed(b: ByteArray) {
        synchronized(inBuf) {
            inBuf.write(b)
            processBuffer()
        }
    }

    private fun processBuffer() {
        val data = inBuf.toByteArray()
        var i = 0
        while (i < data.size) {
            if (state == State.DETECT) {
                if (data.size - i >= 6 && matchesMarker(data, i)) {
                    i += 6
                    log("RX detect marker del peer")
                    detectRetry?.let { handler.removeCallbacks(it) }
                    if (echoDetect && !echoedDetect) {
                        echoedDetect = true
                        sendRaw(Iap2Link.DETECT_MARKER)
                        log("TX eco del marker (una sola vez)")
                    }
                    setState(State.NEGOTIATE)
                    scheduleSynRetry()
                    continue
                }
                i += 1 // basura antes del marker: descartar
                continue
            }
            // NEGOTIATE / NORMAL: alinear al SOP FF 5A
            if (data.size - i < 2 || (data[i].toInt() and 0xFF) != Iap2Link.SYNC ||
                (data[i + 1].toInt() and 0xFF) != Iap2Link.SOP
            ) {
                i += 1
                continue
            }
            if (data.size - i < Iap2Link.HEADER_SIZE) break // esperar más bytes
            val hdr = Iap2Link.decodeHeader(data.copyOfRange(i, i + Iap2Link.HEADER_SIZE))
            if (hdr == null) {
                log("RX header inválido (checksum/SOP) en offset $i — se descarta 1 byte")
                i += 1
                continue
            }
            if (data.size - i < hdr.length) break // paquete incompleto
            val pkt = data.copyOfRange(i, i + hdr.length)
            i += hdr.length
            val payload = Iap2Link.decodePayload(pkt, hdr)
            if (payload == null) {
                log("RX payload checksum BAD (len=${hdr.length})")
                continue
            }
            handlePacket(hdr, payload)
        }
        val rest = if (i < data.size) data.copyOfRange(i, data.size) else ByteArray(0)
        inBuf.reset()
        if (rest.isNotEmpty()) inBuf.write(rest)
    }

    private fun matchesMarker(d: ByteArray, off: Int): Boolean {
        for (k in Iap2Link.DETECT_MARKER.indices) {
            if ((d[off + k].toInt() and 0xFF) != (Iap2Link.DETECT_MARKER[k].toInt() and 0xFF)) {
                return false
            }
        }
        return true
    }

    private fun handlePacket(hdr: Iap2Link.Header, payload: ByteArray) {
        val ctrl = hdr.control
        if ((ctrl and Iap2Link.CTRL_RST) != 0) {
            log("RX RST — link muerto")
            setState(State.DEAD)
            return
        }
        if ((ctrl and Iap2Link.CTRL_SYN) != 0) {
            val peer = Iap2Link.decodeLsp(payload)
            if (peer == null) {
                log("RX SYN payload inválido")
                return
            }
            log("RX SYN peer: maxOut=${peer.maxOutgoing} maxLen=${peer.maxLen} " +
                "retx=${peer.retxTimeout} ackTO=${peer.ackTimeout} maxRetx=${peer.maxRetx} " +
                "maxAck=${peer.maxAck} sesiones=" +
                peer.sessions.joinToString { "0x${Iap2Link.hex2(it.id)}/t${it.type}/v${it.version}" })
            lsp = peer // ESPEJO: gana la tabla del peer
            lastReceivedPsn = hdr.seq
            synRetry?.let { handler.removeCallbacks(it) }
            if (synAckMirror && !synSent) {
                val p = Iap2Link.encode(
                    Iap2Link.CTRL_SYN or Iap2Link.CTRL_ACK, sentPsn, hdr.seq, 0,
                    Iap2Link.encodeLsp(peer)
                )
                sendRaw(p)
                sentPsn = Iap2Link.signedAdd(sentPsn, 1)
                synSent = true
                log("TX SYN|ACK espejo (tabla del peer)")
                pickFtSession()
            } else {
                sendBareAck(hdr.seq)
            }
            return
        }
        if ((ctrl and Iap2Link.CTRL_ACK) != 0) {
            cumAckCount += 1
            handleAck(hdr.ack)
        }
        if ((ctrl and Iap2Link.CTRL_EAK) != 0 && payload.isNotEmpty()) {
            val nums = payload.joinToString(",") { Iap2Link.hex2(it.toInt()) }
            log("RX EAK nums=[$nums] (retransmisión simplificada: RFCOMM ya es confiable)")
        }
        // DATA: cualquier paquete con payload que no sea EAK (SYN/RST ya retornaron arriba).
        // Acepta control 0x00 (data pura: orangecar/ESP32) y 0x40 (ACK|data: skill);
        // el byte exacto que usa la HU es [GAP wire — banco fase C].
        if ((ctrl and Iap2Link.CTRL_EAK) == 0 && payload.isNotEmpty()) {
            handleData(hdr, payload)
        }
        if (cumAckCount >= lsp.maxAck) {
            cumAckCount = 0
            sendBareAck(sentPsn)
        }
    }

    private fun handleAck(num: Int) {
        if (state == State.NEGOTIATE) {
            setState(State.NORMAL)
            log("RX ACK en NEGOTIATE → estado NORMAL")
            pickFtSession()
        }
        // wiomoc: _last_sent_acknowledged_psn = num + limpieza de unack
        // (simplificado: sobre RFCOMM no hay pérdidas → sin retransmisión propia)
    }

    private fun handleData(hdr: Iap2Link.Header, payload: ByteArray) {
        val d = Iap2Link.distance(hdr.seq, lastReceivedPsn)
        if (d == 0) {
            sendBareAck(lastReceivedPsn) // duplicado
            return
        }
        if (d > lsp.maxOutgoing + 10) {
            log("RX DATA fuera de ventana (d=$d)")
            sendBareAck(lastReceivedPsn)
            return
        }
        if (d > 1) {
            log("RX DATA fuera de secuencia (seq=${Iap2Link.hex2(hdr.seq)}, " +
                "último rcv=${Iap2Link.hex2(lastReceivedPsn)}) — EAK simplificado no enviado")
            return
        }
        lastReceivedPsn = hdr.seq
        log("RX DATA ses=0x${Iap2Link.hex2(hdr.sessionId)} len=${payload.size}")
        dispatchSession(hdr.sessionId, payload)
    }

    private fun dispatchSession(sessionId: Int, payload: ByteArray) {
        onSessionData?.invoke(sessionId, payload)
        when (sessionId) {
            Iap2Link.SESSION_CONTROL -> controlBuffer.write(payload)
            Iap2Link.SESSION_EA -> if (payload.size >= 2) {
                val streamId = ((payload[0].toInt() and 0xFF) shl 8) or
                    (payload[1].toInt() and 0xFF)
                eaStreams.getOrPut(streamId) { ByteArrayOutputStream() }
                    .write(payload, 2, payload.size - 2)
            }
        }
    }

    private fun pickFtSession() {
        if (ftSessionId >= 0) {
            log("ftSessionId forzado = 0x${Iap2Link.hex2(ftSessionId)}")
            return
        }
        // tipo 1 = FileTransfer (skill: "FileTransfer id=2 tipo 1"); si la tabla
        // del peer no trae tipo 1 → fallback configurable (iap2-rs usa 0x01).
        val ft = lsp.sessions.firstOrNull { it.type == 1 }
        ftSessionId = if (ft != null) ft.id else ftSessionIdFallback
        log("ftSessionId deducido de la tabla LSP peer = 0x${Iap2Link.hex2(ftSessionId)}" +
            if (ft == null) " (fallback; tabla peer: " +
                lsp.sessions.joinToString { "0x${Iap2Link.hex2(it.id)}/t${it.type}" } + ")"
            else "")
    }

    /** Envía payload como DATA de la sesión dada, troceado por lsp.maxLen. */
    fun sendSessionData(sessionId: Int, payload: ByteArray): Boolean {
        if (state != State.NORMAL) {
            log("sendSessionData: estado $state ≠ NORMAL — aborta")
            return false
        }
        if (payload.isEmpty()) return false
        var off = 0
        var chunks = 0
        while (off < payload.size) {
            val end = minOf(off + lsp.maxLen, payload.size)
            val chunk = payload.copyOfRange(off, end)
            val newSeq = Iap2Link.signedAdd(sentPsn, 1)
            val p = Iap2Link.encode(dataControl, newSeq, lastReceivedPsn, sessionId, chunk)
            val ok = synchronized(sendLock) { link.send(p) }
            if (!ok) return false
            sentPsn = newSeq
            chunks++
            off = end
            try { Thread.sleep(2) } catch (_: InterruptedException) {}
        }
        log("TX DATA ses=0x${Iap2Link.hex2(sessionId)} len=${payload.size} " +
            "chunks=$chunks seq=${Iap2Link.hex2(sentPsn)}")
        return true
    }

    fun controlData(): ByteArray = controlBuffer.toByteArray()
}
