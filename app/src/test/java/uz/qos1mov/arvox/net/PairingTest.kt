package uz.qos1mov.arvox.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingTest {
    @Test
    fun roundTrip() {
        val pairing = Pairing(listOf("192.168.1.7", "10.0.0.2"), 40123, Pairing.newKey())
        val parsed = Pairing.parse(pairing.toUri())!!
        assertEquals(pairing.hosts, parsed.hosts)
        assertEquals(pairing.port, parsed.port)
        assertArrayEquals(pairing.key, parsed.key)
    }

    @Test
    fun rejectsForeignOrBrokenCodes() {
        val key = "00".repeat(16)
        listOf(
            "",
            "https://example.com",
            "arvox://pair",
            "arvox://pair?h=192.168.1.7&p=0&k=$key",
            "arvox://pair?h=192.168.1.7&p=99999&k=$key",
            "arvox://pair?h=evil.example&p=4000&k=$key",
            "arvox://pair?h=192.168.1.7&p=4000&k=abc",
        ).forEach { assertNull(it, Pairing.parse(it)) }
    }
}
