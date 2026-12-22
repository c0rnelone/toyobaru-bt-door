import com.toyobaru.btdoor.post.ScriptGen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ScriptGenTest {
    private val cfg = ScriptGen.WifiConfig(
        ssid = "MiRed", psk = "Clave1234", iface = "mlan0", phoneIp = "192.168.43.1"
    )

    @Test
    fun roundsFitIn55() {
        val rounds = ScriptGen.wifiJoinRounds(cfg)
        assertEquals(5, rounds.size)
        rounds.forEach { r ->
            assertTrue("round excede 55 chars (${r.length}): '$r'", r.length <= ScriptGen.CMD_MAX)
        }
        assertNull(ScriptGen.validateRounds(rounds))
    }

    @Test
    fun roundsContent() {
        val rounds = ScriptGen.wifiJoinRounds(cfg)
        assertTrue(rounds[0].contains("MiRed"))
        assertTrue(rounds[0].contains("Clave1234"))
        assertTrue(rounds[0].contains("/tmp/w"))
        assertTrue(rounds[0].startsWith("echo 'network={"))
        assertTrue(rounds[1].contains("wpa_supplicant"))
        assertTrue(rounds[1].contains("mlan0"))
        assertTrue(rounds[2].contains("udhcpc"))
        assertTrue(rounds[3].contains("192.168.43.1"))
        assertTrue(rounds[3].contains(":8000"))
        assertTrue(rounds[3].contains("/setup.sh"))
        assertEquals("/bin/sh /tmp/s", rounds[4])
    }

    @Test
    fun longCredentialsRejected() {
        val big = ScriptGen.WifiConfig(
            ssid = "S".repeat(40), psk = "P".repeat(40), phoneIp = "1.2.3.4"
        )
        val rounds = ScriptGen.wifiJoinRounds(big)
        assertNotNull(ScriptGen.validateRounds(rounds)) // R1 excede 55
    }

    @Test
    fun wlan0Variant() {
        val c2 = cfg.copy(iface = "wlan0")
        val r = ScriptGen.wifiJoinRounds(c2)
        assertTrue(r[1].contains("wlan0"))
        assertTrue(r[1].length <= ScriptGen.CMD_MAX)
        assertNull(ScriptGen.validateRounds(r))
    }

    @Test
    fun setupShContent() {
        val pk = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKeyIan@test"
        val sh = ScriptGen.setupSh(cfg, pk)
        assertTrue(sh.contains(pk))
        assertTrue(sh.contains("authorized_keys"))
        assertTrue(sh.contains("systemctl enable sshd.socket"))
        assertTrue(sh.contains("5657"))
        assertTrue(sh.contains("/data/wifi.conf"))
        assertTrue(sh.contains("wifi-join.service"))
        assertTrue(sh.contains("iptables"))
        assertTrue(sh.startsWith("#!/bin/sh"))
        // wo-2 (22-dic): home real /home/root + firewall re-insert ~15 s (blob libiptc)
        assertTrue(sh.contains("/home/root/.ssh"))
        assertTrue(sh.contains("toyobaru-ssh-firewall"))
        assertTrue(sh.contains("sleep 15"))
        assertTrue(sh.contains("iptables -I INPUT 1 -p tcp --dport 5657 -j ACCEPT"))
        assertTrue(sh.contains("Restart=always"))
        assertTrue(sh.contains("tcf_network_manager"))
        assertTrue(sh.contains("busybox"))
    }

    @Test
    fun setupShRejectsBadPubkey() {
        try {
            ScriptGen.setupSh(cfg, "malformed key")
            fail("debía rechazar pubkey sin prefijo ssh-/ecdsa-")
        } catch (e: IllegalArgumentException) {
        }
        try {
            ScriptGen.setupSh(cfg, "ssh-rsa AAAA'inject")
            fail("debía rechazar pubkey con comilla simple")
        } catch (e: IllegalArgumentException) {
        }
    }

    @Test
    fun pubkeyValidation() {
        assertNull(ScriptGen.validatePubkey("ssh-ed25519 AAAA x@y"))
        assertNull(ScriptGen.validatePubkey("ecdsa-sha2-nistp256 AAAA x@y"))
        assertNotNull(ScriptGen.validatePubkey(""))
        assertNotNull(ScriptGen.validatePubkey("ssh-ed25519 AAAA'x"))
        assertNotNull(ScriptGen.validatePubkey("ssh-ed25519\nAAAA"))
        assertNotNull(ScriptGen.validatePubkey("ssh-ed25519solo")) // sin separación tipo+clave
    }

    @Test
    fun wifiScriptAnnotatesLengths() {
        val s = ScriptGen.wifiScript(cfg)
        assertTrue(s.contains("#!/bin/sh"))
        assertTrue(s.contains("R1 ("))
        assertTrue(s.contains("R5 ("))
    }
}
