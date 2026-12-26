package uz.qos1mov.arvox.net

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object Msg {
    const val HELLO = 1
    const val VIDEO_CONFIG = 2
    const val VIDEO = 3
    const val GESTURE = 4
    const val ACTION = 5
    const val PING = 6
    const val PONG = 7
    const val KEYFRAME = 8
    const val BYE = 9
}

class Message(val type: Int, val body: ByteBuffer)

/**
 * AES-GCM bilan shifrlangan TCP kanal. Kalit QR'dagi sir va ikkala tomonning tasodifiy sonidan olinadi,
 * shuning uchun QR'ni ko'rmagan odam ulana ham, tinglay ham olmaydi.
 */
class SecureChannel private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    private val sendKey: SecretKeySpec,
    private val receiveKey: SecretKeySpec,
) : Closeable {
    private val output = socket.getOutputStream()
    private val encrypt = Cipher.getInstance(TRANSFORM)
    private val decrypt = Cipher.getInstance(TRANSFORM)
    private var sent = 0L
    private var received = 0L

    /** Salomlashuv tugaguncha begona odam katta xotira so'ray olmasin. */
    var maxMessage = 1024

    val isClosed: Boolean get() = socket.isClosed

    var timeoutMs: Int
        get() = socket.soTimeout
        set(value) {
            socket.soTimeout = value
        }

    @Synchronized
    fun send(type: Int, body: ByteArray = EMPTY) {
        try {
            encrypt.init(Cipher.ENCRYPT_MODE, sendKey, nonce(sent++))
            val packet = ByteArray(4 + 1 + body.size + TAG_BYTES)
            var end = 4
            end += encrypt.update(byteArrayOf(type.toByte()), 0, 1, packet, end)
            end += encrypt.doFinal(body, 0, body.size, packet, end)
            ByteBuffer.wrap(packet).putInt(end - 4)
            output.write(packet, 0, end)
        } catch (e: GeneralSecurityException) {
            throw IOException(e)
        }
    }

    fun receive(): Message {
        val size = input.readInt()
        if (size < 1 + TAG_BYTES || size > maxMessage + 1 + TAG_BYTES) throw IOException("Bad message size $size")
        val data = ByteArray(size)
        input.readFully(data)
        try {
            decrypt.init(Cipher.DECRYPT_MODE, receiveKey, nonce(received++))
            val plain = decrypt.doFinal(data)
            return Message(plain[0].toInt(), ByteBuffer.wrap(plain, 1, plain.size - 1).slice())
        } catch (e: GeneralSecurityException) {
            throw IOException(e)
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    companion object {
        const val MAX_FRAME = 8 * 1024 * 1024
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val TAG_BYTES = 16
        private const val RANDOM_BYTES = 16
        private val EMPTY = ByteArray(0)

        fun host(socket: Socket, key: ByteArray): SecureChannel = open(socket, key, isHost = true)

        fun guest(socket: Socket, key: ByteArray): SecureChannel = open(socket, key, isHost = false)

        private fun open(socket: Socket, key: ByteArray, isHost: Boolean): SecureChannel {
            try {
                socket.tcpNoDelay = true
                socket.soTimeout = 5_000
                val mine = ByteArray(RANDOM_BYTES).also { SecureRandom().nextBytes(it) }
                socket.getOutputStream().write(mine)
                val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
                val theirs = ByteArray(RANDOM_BYTES).also { input.readFully(it) }
                val salt = if (isHost) mine + theirs else theirs + mine
                val hostKey = derive(key, "host", salt)
                val guestKey = derive(key, "guest", salt)
                return if (isHost) SecureChannel(socket, input, hostKey, guestKey) else SecureChannel(socket, input, guestKey, hostKey)
            } catch (e: Exception) {
                socket.close()
                throw if (e is IOException) e else IOException(e)
            }
        }

        private fun derive(key: ByteArray, label: String, salt: ByteArray): SecretKeySpec {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            mac.update(label.toByteArray())
            return SecretKeySpec(mac.doFinal(salt).copyOf(16), "AES")
        }

        private fun nonce(counter: Long) =
            GCMParameterSpec(TAG_BYTES * 8, ByteBuffer.allocate(12).putInt(0).putLong(counter).array())
    }
}
