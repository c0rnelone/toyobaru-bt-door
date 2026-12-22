import com.toyobaru.btdoor.post.HttpScriptServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

class HttpScriptServerTest {
    @Test
    fun servesSetupScriptAndLogsRequest() {
        val logs = mutableListOf<String>()
        val srv = HttpScriptServer { logs.add(it) }
        srv.setupScript = { "#!/bin/sh\necho hola\n" }
        assertTrue(srv.start(0))
        val port = srv.boundPort
        assertTrue(port > 0)
        val s = Socket("127.0.0.1", port)
        s.getOutputStream().write("GET /setup.sh HTTP/1.0\r\n\r\n".toByteArray())
        s.getOutputStream().flush()
        val resp = s.getInputStream().readBytes().toString(Charsets.UTF_8)
        s.close()
        assertTrue(resp.contains("200"))
        assertTrue(resp.contains("echo hola"))
        assertEquals(1, srv.requests.size)
        assertTrue(srv.requests[0].contains("/setup.sh"))
        srv.stop()
    }

    @Test
    fun notFoundForUnknownPath() {
        val srv = HttpScriptServer { }
        assertTrue(srv.start(0))
        val s = Socket("127.0.0.1", srv.boundPort)
        s.getOutputStream().write("GET /nope HTTP/1.0\r\n\r\n".toByteArray())
        s.getOutputStream().flush()
        val resp = s.getInputStream().readBytes().toString(Charsets.UTF_8)
        s.close()
        assertTrue(resp.contains("404"))
        srv.stop()
    }

    @Test
    fun onRequestCallbackFires() {
        val hits = mutableListOf<String>()
        val srv = HttpScriptServer { }
        srv.onRequest = { hits.add(it) }
        srv.wifiScript = { "#!/bin/sh\n# wifi\n" }
        assertTrue(srv.start(0))
        val s = Socket("127.0.0.1", srv.boundPort)
        s.getOutputStream().write("GET /wifi.sh HTTP/1.0\r\n\r\n".toByteArray())
        s.getOutputStream().flush()
        val resp = s.getInputStream().readBytes().toString(Charsets.UTF_8)
        s.close()
        assertTrue(resp.contains("# wifi"))
        assertEquals(1, hits.size)
        srv.stop()
    }
}
