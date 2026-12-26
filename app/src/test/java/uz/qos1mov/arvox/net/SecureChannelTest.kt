package uz.qos1mov.arvox.net

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureChannelTest {
    private val id = "0123456789abcdef"

    private fun connect(guestKey: ByteArray, keyFor: (String) -> ByteArray?): Pair<SecureChannel, SecureChannel> {
        val pool = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                val host = pool.submit(Callable { SecureChannel.host(server.accept(), keyFor) })
                val guest = SecureChannel.guest(Socket(server.inetAddress, server.localPort), id, guestKey)
                return host.get(5, TimeUnit.SECONDS) to guest
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun carriesMessagesBothWays() {
        val key = Pairing.newKey()
        val (host, guest) = connect(key) { if (it == id) key else null }
        host.use {
            guest.use {
                assertEquals(id, host.guestId)
                val big = ByteArray(1000) { it.toByte() }
                guest.send(Msg.HELLO, big)
                guest.send(Msg.PING)
                val first = host.receive()
                assertEquals(Msg.HELLO, first.type)
                assertArrayEquals(big, first.bytes())
                assertEquals(Msg.PING, host.receive().type)
                host.send(Msg.TEXT, "salom o'zbek")
                assertEquals("salom o'zbek", guest.receive().text())
            }
        }
    }

    @Test
    fun wrongKeyIsRejected() {
        val (host, guest) = connect(Pairing.newKey()) { Pairing.newKey() }
        host.use {
            guest.use {
                guest.send(Msg.HELLO)
                assertThrows(IOException::class.java) { host.receive() }
            }
        }
    }

    @Test
    fun unknownGuestIsRejected() {
        val error = assertThrows(ExecutionException::class.java) { connect(Pairing.newKey()) { null } }
        assertTrue(error.cause is IOException)
    }

    @Test
    fun oversizedMessageIsRejected() {
        val key = Pairing.newKey()
        val (host, guest) = connect(key) { key }
        host.use {
            guest.use {
                guest.send(Msg.HELLO, ByteArray(5000))
                assertThrows(IOException::class.java) { host.receive() }
            }
        }
    }
}
