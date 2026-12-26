package uz.qos1mov.arvox.net

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SecureChannelTest {
    private fun connect(hostKey: ByteArray, guestKey: ByteArray): Pair<SecureChannel, SecureChannel> {
        val pool = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                val host = pool.submit(Callable { SecureChannel.host(server.accept(), hostKey) })
                val guest = SecureChannel.guest(Socket(server.inetAddress, server.localPort), guestKey)
                return host.get(5, TimeUnit.SECONDS) to guest
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun Message.bytes() = ByteArray(body.remaining()).also { body.get(it) }

    @Test
    fun carriesMessagesBothWays() {
        val key = Pairing.newKey()
        val (host, guest) = connect(key, key)
        host.use {
            guest.use {
                val big = ByteArray(1000) { it.toByte() }
                guest.send(Msg.HELLO, big)
                guest.send(Msg.PING)
                val first = host.receive()
                assertEquals(Msg.HELLO, first.type)
                assertArrayEquals(big, first.bytes())
                assertEquals(Msg.PING, host.receive().type)
                host.send(Msg.PONG, byteArrayOf(1))
                assertArrayEquals(byteArrayOf(1), guest.receive().bytes())
            }
        }
    }

    @Test
    fun wrongKeyIsRejected() {
        val (host, guest) = connect(Pairing.newKey(), Pairing.newKey())
        host.use {
            guest.use {
                guest.send(Msg.HELLO)
                assertThrows(IOException::class.java) { host.receive() }
            }
        }
    }

    @Test
    fun oversizedMessageIsRejected() {
        val key = Pairing.newKey()
        val (host, guest) = connect(key, key)
        host.use {
            guest.use {
                guest.send(Msg.HELLO, ByteArray(5000))
                assertThrows(IOException::class.java) { host.receive() }
            }
        }
    }
}
