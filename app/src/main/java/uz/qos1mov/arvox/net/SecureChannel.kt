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
    const val WATCH = 9
    const val IMAGE = 10
    const val NO_VIDEO = 11
    const val TEXT = 12
    const val URL = 13
}

class Message(val type: Int, val body: ByteBuffer) {
    fun bytes(): ByteArray = ByteArray(body.remaining()).also { body.duplicate().get(it) }
    fun text(): String = String(bytes(), Charsets.UTF_8)
}

/**
 * AES-GCM bilan shifrlangan TCP kanal. Kalitlar umumiy sir va ikkala tomonning tasodifiy sonidan olinadi,
 * shuning uchun juftlashmagan odam ulana ham, tinglay ham olmaydi.
 */
class SecureChannel private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    /** Mehmonning id'si; QR bilan birinchi ulanishda [PAIR_ID]. */
    val guestId: String,
    private val sendKey: SecretKeySpec,
    private val receiveKey: SecretKeySpec,
) : Closeable {
    private val output = socket.getOutputStream()
    private val encrypt = Cipher.getInstance(TRANSFORM)
    private val decrypt = Cipher.getInstance(TRANSFORM)
    private var sent = 0L
    private var received = 0L

    /** Salomlashuv tugaguncha begona odam katta xotira so'ray olmasin. */
    @Volatile
    var maxMessage = 1024

    val isClosed: Boolean get() = socket.isClosed

    fun setTimeout(ms: Int) {
        socket.soTimeout = ms
    }

    @Synchronized
    fun send(type: Int, body: ByteArray = EMPTY) {
        try {
            encrypt.init(Cipher.ENCRYPT_MODE, sendKey, nonce(sent++))
            val plain = ByteArray(1 + body.size)
            plain[0] = type.toByte()
            body.copyInto(plain, 1)
            val packet = ByteArray(4 + plain.size + TAG_BYTES)
            val size = encrypt.doFinal(plain, 0, plain.size, packet, 4)
            ByteBuffer.wrap(packet).putInt(size)
            output.write(packet, 0, 4 + size)
        } catch (e: GeneralSecurityException) {
            throw IOException(e)
        }
    }

    fun send(type: Int, text: String) = send(type, text.toByteArray(Charsets.UTF_8))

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
        const val PAIR_ID = "0000000000000000"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val TAG_BYTES = 16
        private const val RANDOM_BYTES = 16
        private const val ID_BYTES = 8
        private const val HANDSHAKE_MS = 5_000
        private val EMPTY = ByteArray(0)

        /** [keyFor] notanish id uchun null qaytaradi, shunda ulanish yopiladi. */
        fun host(socket: Socket, keyFor: (String) -> ByteArray?): SecureChannel = guarded(socket) {
            val mine = random()
            socket.getOutputStream().write(mine)
            val input = reader(socket)
            val id = ByteArray(ID_BYTES).also { input.readFully(it) }.hex()
            val theirs = ByteArray(RANDOM_BYTES).also { input.readFully(it) }
            val key = keyFor(id) ?: throw IOException("Unknown guest")
            val salt = mine + theirs
            SecureChannel(socket, input, id, derive(key, "host", salt), derive(key, "guest", salt))
        }

        fun guest(socket: Socket, id: String, key: ByteArray): SecureChannel = guarded(socket) {
            val mine = random()
            socket.getOutputStream().write(id.unhex() + mine)
            val input = reader(socket)
            val theirs = ByteArray(RANDOM_BYTES).also { input.readFully(it) }
            val salt = theirs + mine
            SecureChannel(socket, input, id, derive(key, "guest", salt), derive(key, "host", salt))
        }

        private fun guarded(socket: Socket, open: () -> SecureChannel): SecureChannel = try {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_MS
            open()
        } catch (e: Exception) {
            socket.close()
            throw if (e is IOException) e else IOException(e)
        }

        private fun random() = ByteArray(RANDOM_BYTES).also { SecureRandom().nextBytes(it) }

        private fun reader(socket: Socket) = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))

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
