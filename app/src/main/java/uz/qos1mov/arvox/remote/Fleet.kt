package uz.qos1mov.arvox.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import uz.qos1mov.arvox.Peer
import uz.qos1mov.arvox.Store
import uz.qos1mov.arvox.host.Host
import uz.qos1mov.arvox.net.LocalNet
import uz.qos1mov.arvox.net.Msg
import uz.qos1mov.arvox.net.Pairing
import uz.qos1mov.arvox.net.SecureChannel
import uz.qos1mov.arvox.net.unhex

data class LinkState(
    val online: Boolean = false,
    val battery: Int = -1,
    val charging: Boolean = false,
    val touch: Boolean = false,
    val live: Boolean = false,
)

/** Bitta telefon bilan doimiy aloqa: uzilsa, o'zi qayta ulanadi. */
class Link(context: Context, val peer: Peer) {
    private val app = context.applicationContext
    val state = MutableStateFlow(LinkState())

    /** Video eni va bo'yi; rasm rejimida null. */
    val video = MutableStateFlow<Pair<Int, Int>?>(null)
    val image = MutableStateFlow<Bitmap?>(null)

    /** 0 yoki Screen.NEEDS_CONSENT / Screen.TAKEN. */
    val noVideo = MutableStateFlow(0)
    val decoder = VideoDecoder { post { it.send(Msg.KEYFRAME) } }

    private val sender = Executors.newSingleThreadScheduledExecutor()
    private var worker: Thread? = null

    @Volatile private var channel: SecureChannel? = null
    @Volatile private var closed = false
    @Volatile private var watching = false

    fun start(): Link {
        worker = thread(name = "arvox-link") { loop() }
        sender.scheduleWithFixedDelay({ ping() }, 3, 3, TimeUnit.SECONDS)
        return this
    }

    fun close() {
        closed = true
        sender.shutdownNow()
        worker?.interrupt()
        val open = channel
        thread(name = "arvox-close") {
            open?.close()
            decoder.setSurface(null)
        }
    }

    fun watch(on: Boolean) {
        watching = on
        noVideo.value = 0
        if (!on) {
            video.value = null
            image.value = null
        }
        post { it.send(Msg.WATCH, byteArrayOf(if (on) 1 else 0)) }
    }

    fun gesture(points: FloatArray, durationMs: Long) {
        val body = ByteBuffer.allocate(4 + points.size * 4).putInt(durationMs.toInt())
        points.forEach { body.putFloat(it) }
        post { it.send(Msg.GESTURE, body.array()) }
    }

    fun action(name: String) = post { it.send(Msg.ACTION, name) }

    fun type(text: String) = post { it.send(Msg.TEXT, text.take(10_000)) }

    fun openUrl(url: String) = post { it.send(Msg.URL, url.take(4_000)) }

    private fun ping() {
        val open = channel ?: return
        try {
            open.send(Msg.PING)
        } catch (_: IOException) {
            open.close()
        }
    }

    private fun post(work: (SecureChannel) -> Unit) {
        runCatching {
            sender.execute {
                val open = channel ?: return@execute
                try {
                    work(open)
                } catch (_: IOException) {
                    open.close()
                }
            }
        }
    }

    private fun loop() {
        while (!closed) {
            try {
                connect()?.use { serve(it) }
            } catch (_: Exception) {
                // Uzildi: pastda qayta urinamiz.
            }
            channel = null
            state.value = LinkState()
            if (closed) return
            try {
                Thread.sleep(if (watching) 700 else 2_500)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun connect(): SecureChannel? {
        val saved = Store.devices.value.firstOrNull { it.id == peer.id } ?: peer
        val known = if (saved.host.isBlank()) null else tryHost(saved.host, saved.port)
        if (known != null || closed) return known
        for ((host, port) in Lan.spots(app)) {
            if (closed) return null
            val found = tryHost(host, port) ?: continue
            // Router boshqa IP bergan: keyingi safar darrov topiladi.
            if (Store.devices.value.any { it.id == peer.id }) Store.saveDevice(saved.copy(host = host, port = port))
            return found
        }
        return null
    }

    private fun tryHost(host: String, port: Int): SecureChannel? = try {
        val open = Lan.open(app, host, port, Store.myId, peer.key.unhex())
        try {
            open.send(Msg.HELLO, JSONObject().put("name", Store.myName).toString())
            val hello = JSONObject(open.receive().text())
            if (hello.getString("id") != peer.id) throw IOException("Another device")
            open
        } catch (e: Exception) {
            open.close()
            throw e
        }
    } catch (_: Exception) {
        null
    }

    private fun serve(open: SecureChannel) {
        open.maxMessage = SecureChannel.MAX_FRAME
        open.setTimeout(12_000)
        channel = open
        if (closed) return
        state.value = LinkState(online = true)
        open.send(Msg.PING)
        if (watching) open.send(Msg.WATCH, byteArrayOf(1))
        while (!closed) {
            val message = open.receive()
            when (message.type) {
                Msg.PONG -> {
                    val o = JSONObject(message.text())
                    state.value = LinkState(true, o.optInt("battery", -1), o.optBoolean("charging"), o.optBoolean("touch"), o.optBoolean("live"))
                }
                Msg.VIDEO_CONFIG -> {
                    val w = message.body.int
                    val h = message.body.int
                    if (w !in 16..8192 || h !in 16..8192) throw IOException("Bad video size")
                    decoder.setFormat(w, h)
                    noVideo.value = 0
                    image.value = null
                    if (watching) video.value = w to h
                }
                Msg.VIDEO -> decoder.feed(message.body.int, message.body.long, message.body)
                Msg.IMAGE -> {
                    val bytes = message.bytes()
                    val shot = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                    noVideo.value = 0
                    video.value = null
                    if (watching) image.value = shot
                }
                Msg.NO_VIDEO -> {
                    video.value = null
                    image.value = null
                    noVideo.value = message.body.get().toInt()
                }
            }
        }
    }
}

data class Spot(val host: String, val port: Int)

/** Shu Wi-Fi ichidagi ulanishlar. */
object Lan {
    private const val ASK_EVERY = 2_000L
    private const val SCAN_EVERY = 15_000L
    private var asked: List<Spot> = emptyList()
    private var askedAt = -ASK_EVERY
    private var scanned: List<Spot> = emptyList()
    private var scannedAt = -SCAN_EVERY

    @Suppress("DEPRECATION")
    private fun wifi(context: Context): Network? {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return manager.allNetworks.firstOrNull {
            manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /** Wi-Fi'da internet bo'lmasa, Android mobil tarmoqni tanlaydi; shuning uchun avval aynan Wi-Fi sinaladi. */
    private fun factories(context: Context): List<SocketFactory> =
        listOfNotNull(wifi(context)?.socketFactory, SocketFactory.getDefault())

    fun open(context: Context, host: String, port: Int, id: String, key: ByteArray): SecureChannel {
        var error: IOException? = null
        for (factory in factories(context)) {
            try {
                val socket = factory.createSocket()
                try {
                    socket.connect(InetSocketAddress(host, port), 2_000)
                } catch (e: IOException) {
                    socket.close()
                    throw e
                }
                return SecureChannel.guest(socket, id, key)
            } catch (e: IOException) {
                error = e
            }
        }
        throw error ?: IOException("No network")
    }

    /** Arvox bor joylar: avval tez savol (UDP), topilmasa sekinroq to'liq qidiruv (TCP). */
    fun spots(context: Context): Sequence<Spot> = sequence {
        val quick = ask(context)
        yieldAll(quick)
        yieldAll(scan(context) - quick.toSet())
    }

    private fun neighbours(): List<String> {
        val mine = LocalNet.addresses()
        return mine.flatMap { own -> (1..254).map { own.substringBeforeLast('.') + "." + it } }.distinct() - mine.toSet()
    }

    /** Hammadan birdan "kim bor?" deb so'raydi, javob odatda bir soniyaga yetmay keladi. */
    @Synchronized
    private fun ask(context: Context): List<Spot> {
        if (SystemClock.elapsedRealtime() - askedAt < ASK_EVERY) return asked
        val found = linkedSetOf<Spot>()
        val targets = LocalNet.broadcasts() + neighbours()
        for (network in listOf(wifi(context), null).distinct()) {
            try {
                DatagramSocket().use { udp ->
                    network?.bindSocket(udp)
                    udp.broadcast = true
                    udp.soTimeout = 100
                    val question = Host.ASK.toByteArray()
                    val reply = DatagramPacket(ByteArray(64), 64)
                    repeat(2) {
                        for (target in targets) {
                            runCatching { udp.send(DatagramPacket(question, question.size, InetSocketAddress(target, Host.PORT))) }
                        }
                        val end = SystemClock.elapsedRealtime() + 350
                        while (SystemClock.elapsedRealtime() < end) {
                            reply.length = 64
                            try {
                                udp.receive(reply)
                            } catch (_: SocketTimeoutException) {
                                continue
                            }
                            val text = String(reply.data, 0, reply.length)
                            val port = text.removePrefix(Host.HERE).toIntOrNull()
                            val host = reply.address.hostAddress
                            if (text.startsWith(Host.HERE) && port != null && port in 1..65535 && host != null) found += Spot(host, port)
                        }
                    }
                }
            } catch (_: IOException) {
                // Bu tarmoqda UDP yopiq: TCP qidiruvi qoladi.
            }
            if (found.isNotEmpty()) break
        }
        asked = found.toList()
        askedAt = SystemClock.elapsedRealtime()
        return asked
    }

    @Synchronized
    private fun scan(context: Context): List<Spot> {
        if (SystemClock.elapsedRealtime() - scannedAt < SCAN_EVERY) return scanned
        val found = Collections.synchronizedList(mutableListOf<Spot>())
        val network = factories(context)
        val pool = Executors.newFixedThreadPool(48)
        neighbours().forEach { host -> pool.execute { probe(network, host)?.let { found += it } } }
        pool.shutdown()
        try {
            pool.awaitTermination(20, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        scanned = synchronized(found) { found.toList() }
        scannedAt = SystemClock.elapsedRealtime()
        return scanned
    }

    private fun probe(network: List<SocketFactory>, host: String): Spot? {
        for (factory in network) {
            for (port in Host.PORT until Host.PORT + Host.PORTS) {
                try {
                    factory.createSocket().use { it.connect(InetSocketAddress(host, port), 400) }
                    return Spot(host, port)
                } catch (_: ConnectException) {
                    // Telefon bor, lekin bu port yopiq: zaxira portlarni ham ko'ramiz.
                } catch (_: IOException) {
                    break
                }
            }
        }
        return null
    }
}

/** Dashboard'dagi barcha telefonlar. */
object Fleet {
    val links = MutableStateFlow<Map<String, Link>>(emptyMap())
    private var running = false

    @Synchronized
    fun start(context: Context) {
        running = true
        sync(context)
    }

    @Synchronized
    fun stop() {
        running = false
        links.value.values.forEach { it.close() }
        links.value = emptyMap()
    }

    @Synchronized
    fun sync(context: Context) {
        if (!running) return
        val wanted = Store.devices.value.associateBy { it.id }
        val old = links.value
        old.filter { (id, link) -> wanted[id]?.key != link.peer.key }.values.forEach { it.close() }
        links.value = wanted.mapValues { (id, peer) -> old[id]?.takeIf { it.peer.key == peer.key } ?: Link(context, peer).start() }
    }

    /** QR bo'yicha birinchi ulanish. Doimiy kalit shu yerda olinadi. Fon oqimida chaqiriladi. */
    fun pair(context: Context, pairing: Pairing): Peer? {
        // Avval QR'dagi manzillar, keyin Wi-Fi ichidan topilganlar.
        val spots = pairing.hosts.asSequence().map { Spot(it, pairing.port) } + Lan.spots(context)
        for ((host, port) in spots) {
            try {
                Lan.open(context, host, port, SecureChannel.PAIR_ID, pairing.key).use { channel ->
                    channel.send(Msg.HELLO, JSONObject().put("id", Store.myId).put("name", Store.myName).toString())
                    val answer = JSONObject(channel.receive().text())
                    val peer = Peer(answer.getString("id"), answer.getString("name"), answer.getString("key"), host, port)
                    Store.saveDevice(peer)
                    sync(context)
                    return peer
                }
            } catch (_: Exception) {
                // Keyingi manzilni sinaymiz.
            }
        }
        return null
    }
}
