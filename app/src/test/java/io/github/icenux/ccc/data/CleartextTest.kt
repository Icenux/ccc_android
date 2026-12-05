package io.github.icenux.ccc.data

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain http is allowed in the whole app (the network security config), so this gate is all there is. */
class CleartextTest {
    @Test
    fun `plain http may go to the computer itself, a private network and the tailnet`() {
        listOf(
            "localhost", "LOCALHOST", "127.0.0.1", "127.255.255.254", "10.0.0.1", "10.255.255.255",
            "172.16.0.1", "172.31.255.255", "192.168.0.1", "192.168.255.255",
            "100.64.0.1", "100.127.255.255", "::1", "fd7a:115c:a1e0::1", "fc00::1",
            "git.example.ts.net", "git.example.ts.net.", "Git.Example.TS.net",
        ).forEach { assertTrue(it, Cleartext.allowed(it)) }
    }

    @Test
    fun `plain http is refused anywhere else, also where a name only looks private`() {
        listOf(
            "8.8.8.8", "1.1.1.1", "9.255.255.255", "11.0.0.1", "172.15.255.255", "172.32.0.1", "192.167.1.1", "192.169.1.1",
            "100.63.255.255", "100.128.0.1", "169.254.1.1", "0.0.0.0", "224.0.0.1", "255.255.255.255",
            "2001:4860:4860::8888", "fe80::1", "::", "ff02::1",
            "example.com", "git.example.com", "ts.net", "evil-ts.net", "ts.net.example.com", "git.example.ts.net.example.com",
            "localhost.example.com", "10.0.0.1.example.com", "192.168.1", "10.0.0.256", "1e1.0.0.1", "", "pc",
        ).forEach { assertFalse(it, Cleartext.allowed(it)) }
    }

    @Test
    fun `the address a connection reached is judged the same way`() {
        fun at(vararg bytes: Int) = InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })
        assertTrue(Cleartext.allowed(at(127, 0, 0, 1)))
        assertTrue(Cleartext.allowed(at(100, 100, 1, 2)))
        assertTrue(Cleartext.allowed(at(192, 168, 1, 20)))
        // A MagicDNS name answered by somebody else's DNS leads here: not into the tailnet.
        assertFalse(Cleartext.allowed(at(203, 0, 113, 5)))
        assertFalse(Cleartext.allowed(at(100, 128, 0, 1)))
        // An IPv4 address written as IPv6 is the IPv4 one.
        assertTrue(Cleartext.allowed(InetAddress.getByName("::ffff:10.0.0.1")))
        assertFalse(Cleartext.allowed(InetAddress.getByName("::ffff:8.8.8.8")))
    }
}
