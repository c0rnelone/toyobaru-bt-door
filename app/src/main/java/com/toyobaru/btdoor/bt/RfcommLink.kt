package com.toyobaru.btdoor.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import java.io.InputStream
import java.util.UUID

/**
 * Gestión de conexión RFCOMM: connect por UUID (API pública), modo escucha
 * (listenUsingRfcommWithServiceRecord), canal por hidden API (reflection,
 * requiere hidden_api_policy=1 en API>=28) y pipe hex con log.
 */
class RfcommLink(private val ctx: Context, private val log: (String) -> Unit) {
    @Volatile var socket: BluetoothSocket? = null
        private set
    @Volatile var serverSocket: BluetoothServerSocket? = null
        private set

    @Volatile var running = false
        private set
    var onBytes: ((ByteArray) -> Unit)? = null
    var onDisconnected: (() -> Unit)? = null
    /** Se invoca cuando cualquier vía (connect/listen/hidden) establece socket. */
    var onConnected: (() -> Unit)? = null
    private var readThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun connectUuid(device: BluetoothDevice, uuid: UUID, quiet: Boolean = false): Boolean {
        return try {
            close()
            try { BtHelpers.adapter(ctx)?.cancelDiscovery() } catch (_: Throwable) {}
            val s = device.createRfcommSocketToServiceRecord(uuid)
            s.connect()
            socket = s
            if (!quiet) log("RFCOMM conectado: ${device.address} uuid=$uuid")
            startReadLoop(s.inputStream)
            true
        } catch (t: Throwable) {
            if (!quiet) log("connectUuid($uuid) failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * createInsecureRfcommSocket(int) es @hide: en API>=28 la reflexión está
     * bloqueada salvo 'adb shell settings put global hidden_api_policy 1'
     * (teléfono de pruebas; nunca distribuir así).
     */
    @SuppressLint("MissingPermission")
    fun connectChannelHidden(device: BluetoothDevice, channel: Int): Boolean {
        return try {
            close()
            val m = device.javaClass.getMethod(
                "createInsecureRfcommSocket", Int::class.javaPrimitiveType
            )
            val s = m.invoke(device, channel) as BluetoothSocket
            s.connect()
            socket = s
            log("RFCOMM canal $channel conectado (hidden API)")
            startReadLoop(s.inputStream)
            true
        } catch (t: Throwable) {
            val extra = if (Build.VERSION.SDK_INT >= 28) {
                " — prueba: adb shell settings put global hidden_api_policy 1"
            } else ""
            log("connectChannel($channel) failed: ${t.javaClass.simpleName}: ${t.message}$extra")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun listen(uuid: UUID, name: String): Boolean {
        return try {
            close()
            val ad = BtHelpers.adapter(ctx) ?: throw IllegalStateException("sin adaptador BT")
            val srv = ad.listenUsingRfcommWithServiceRecord(name, uuid)
            serverSocket = srv
            log("Listening '$name' ($uuid)… (the HU would connect to this record)")
            Thread {
                try {
                    val s = srv.accept()
                    socket = s
                    log("Incoming connection accepted: ${s.remoteDevice.address}")
                    startReadLoop(s.inputStream)
                } catch (t: Throwable) {
                    log("accept failed: ${t.javaClass.simpleName}: ${t.message}")
                }
            }.apply { isDaemon = true; start() }
            true
        } catch (t: Throwable) {
            log("listen($uuid) failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /** Sonda de fase B: intenta cada UUID contra el dispositivo y registra ok/fail. */
    @SuppressLint("MissingPermission")
    fun probe(device: BluetoothDevice, uuids: List<UUID>): List<Pair<UUID, String>> {
        log("Sonda de UUIDs en ${device.address}: ${uuids.size} candidatos")
        val results = ArrayList<Pair<UUID, String>>()
        for (u in uuids) {
            val ok = connectUuid(device, u, quiet = true)
            results.add(u to if (ok) "OK" else "fail")
            log("  sonda $u -> ${if (ok) "OK" else "fail"}")
            if (ok) close() // cierra para probar el siguiente; reconectar tras la sonda
        }
        log("sonda terminada — estado: cerrado (reconecta con el UUID ganador)")
        return results
    }

    private fun startReadLoop(input: InputStream) {
        running = true
        onConnected?.invoke()
        readThread = Thread {
            val buf = ByteArray(4096)
            try {
                while (running) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) onBytes?.invoke(buf.copyOf(n))
                }
            } catch (t: Throwable) {
                if (running) log("lectura cerrada: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                running = false
                onDisconnected?.invoke()
            }
        }.apply { isDaemon = true; start() }
    }

    @SuppressLint("MissingPermission")
    fun send(bytes: ByteArray): Boolean {
        val s = socket
        if (s == null) {
            log("send: sin socket")
            return false
        }
        return try {
            s.outputStream.write(bytes)
            s.outputStream.flush()
            true
        } catch (t: Throwable) {
            log("send failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    fun close() {
        running = false
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
    }
}
