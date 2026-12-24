package com.toyobaru.btdoor.post

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Servidor HTTP mínimo (puro JVM, sin dependencias) para el canal de vuelta
 * post-exploit: la HU (unida al hotspot del móvil) baja /setup.sh o /wifi.sh.
 * El log de peticiones es el ORÁCULO: cada GET de la HU prueba que la cadena
 * exploit→WiFi→HTTP funciona end-to-end sin necesidad de SSH.
 */
class HttpScriptServer(private val log: (String) -> Unit) {
    @Volatile var boundPort = -1
        private set
    var setupScript: () -> String = { "#!/bin/sh\n# (sin generar)\n" }
    var wifiScript: () -> String = { "#!/bin/sh\n# (sin generar)\n" }
    var onRequest: ((String) -> Unit)? = null
    val requests = CopyOnWriteArrayList<String>()

    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null
    private val ts = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun start(port: Int): Boolean {
        if (running) return true
        return try {
            val srv = ServerSocket(port)
            srv.reuseAddress = true
            serverSocket = srv
            boundPort = srv.localPort
            running = true
            Thread {
                while (running) {
                    try {
                        val s = srv.accept()
                        handle(s)
                    } catch (t: Throwable) {
                        if (running) log("HttpServer accept: ${t.javaClass.simpleName}")
                    }
                }
            }.apply { isDaemon = true; start() }
            log("HTTP server on :$boundPort — oracle: each GET from the HU = live return channel")
            true
        } catch (t: Throwable) {
            log("HttpServer start failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    private fun handle(s: Socket) {
        Thread {
            try {
                s.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return@Thread
                val parts = requestLine.split(" ")
                val path = if (parts.size >= 2) parts[1] else "/"
                val remote = try {
                    s.inetAddress?.hostAddress ?: "?"
                } catch (_: Throwable) { "?" }
                val entry = "${ts.format(Date())} $remote \"$requestLine\""
                requests.add(entry)
                log("HTTP RX: $entry")
                onRequest?.invoke(entry)
                // drenar headers hasta línea vacía
                while (true) {
                    val l = reader.readLine()
                    if (l == null || l.isEmpty()) break
                }
                val body: ByteArray
                val status: String
                val ctype: String
                when {
                    path == "/setup.sh" -> {
                        body = setupScript().toByteArray(Charsets.UTF_8)
                        status = "200 OK"; ctype = "text/x-sh"
                    }
                    path == "/wifi.sh" -> {
                        body = wifiScript().toByteArray(Charsets.UTF_8)
                        status = "200 OK"; ctype = "text/x-sh"
                    }
                    path == "/" -> {
                        body = "BT Door HTTP server\nrutas: /setup.sh /wifi.sh\n".toByteArray()
                        status = "200 OK"; ctype = "text/plain"
                    }
                    else -> {
                        body = "404\n".toByteArray()
                        status = "404 Not Found"; ctype = "text/plain"
                    }
                }
                val out = s.getOutputStream()
                out.write(("HTTP/1.0 $status\r\nContent-Length: ${body.size}\r\n" +
                    "Content-Type: $ctype\r\nConnection: close\r\n\r\n").toByteArray())
                out.write(body)
                out.flush()
            } catch (t: Throwable) {
                log("HTTP handler: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                try { s.close() } catch (_: Throwable) {}
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        boundPort = -1
        log("HTTP server parado")
    }
}
