package uz.qos1mov.arvox.host

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import uz.qos1mov.arvox.MainActivity
import uz.qos1mov.arvox.Peer
import uz.qos1mov.arvox.R
import uz.qos1mov.arvox.Store
import uz.qos1mov.arvox.net.LocalNet
import uz.qos1mov.arvox.net.Msg
import uz.qos1mov.arvox.net.Pairing
import uz.qos1mov.arvox.net.SecureChannel
import uz.qos1mov.arvox.net.hex
import uz.qos1mov.arvox.tr

/** Shu telefonni boshqalarga ochadigan server. Faqat juftlashgan telefonlar kira oladi. */
object Host {
    const val PORT = 47655
    const val PORTS = 4

    /** Wi-Fi ichidagi "kim bor?" savoli va javobi. Javobda faqat port bor, nom yoki kalit yo'q. */
    const val ASK = "arvox?"
    const val HERE = "arvox!"
    const val ALERT_CHANNEL = "alert"
    const val QUIET_CHANNEL = "quiet"
    private const val MAX_CONNECTIONS = 16
    private const val NOTE_STATUS = 10
    private const val NOTE_ASK = 11

    val connected = MutableStateFlow<List<String>>(emptyList())
    val watcher = MutableStateFlow<String?>(null)
    val pairing = MutableStateFlow<Pairing?>(null)
    val justPaired = MutableStateFlow<String?>(null)

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val sessions = CopyOnWriteArrayList<Session>()
    private val open = AtomicInteger()
    private var ringtone: Ringtone? = null

    @Volatile private var server: ServerSocket? = null
    private var beacon: DatagramSocket? = null

    @Synchronized
    fun start(context: Context) {
        app = context.applicationContext
        if (server != null || !Store.hostOn.value) return
        val socket = bind() ?: return
        server = socket
        thread(name = "arvox-accept") { accept(socket) }
        beacon = runCatching { DatagramSocket(PORT) }.getOrNull()?.also { udp ->
            thread(name = "arvox-beacon") { answer(udp, socket.localPort) }
        }
        refresh()
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        beacon?.close()
        beacon = null
        pairing.value = null
        sessions.forEach { it.channel.close() }
        if (::app.isInitialized) notifications().cancel(NOTE_STATUS)
    }

    /** Yangi QR. Wi-Fi yo'q bo'lsa false. */
    fun openPairing(context: Context, hosts: List<String> = LocalNet.addresses()): Boolean {
        Store.setHostOn(true)
        start(context)
        val port = server?.localPort ?: return false
        justPaired.value = null
        pairing.value = if (hosts.isEmpty()) null else Pairing(hosts, port, Pairing.newKey())
        return pairing.value != null
    }

    fun closePairing() {
        pairing.value = null
    }

    fun forget(id: String) {
        Store.removeGuest(id)
        sessions.filter { it.id == id }.forEach { it.channel.close() }
        refresh()
    }

    private fun bind(): ServerSocket? {
        for (port in PORT until PORT + PORTS) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                return socket
            } catch (_: IOException) {
                socket.close()
            }
        }
        return null
    }

    private fun answer(udp: DatagramSocket, port: Int) {
        val reply = (HERE + port).toByteArray()
        val packet = DatagramPacket(ByteArray(64), 64)
        while (!udp.isClosed) {
            try {
                packet.length = 64
                udp.receive(packet)
                if (String(packet.data, 0, packet.length) == ASK) {
                    udp.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                }
            } catch (_: IOException) {
                if (!udp.isClosed) Thread.sleep(200)
            }
        }
    }

    private fun accept(server: ServerSocket) {
        while (true) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                if (server.isClosed) return
                Thread.sleep(200)
                continue
            }
            if (open.incrementAndGet() > MAX_CONNECTIONS) {
                open.decrementAndGet()
                socket.close()
                continue
            }
            thread(name = "arvox-guest") {
                try {
                    serve(socket)
                } catch (_: Exception) {
                    // Aloqa uzildi yoki begona ulanish: boshqa telefonlarga ta'siri yo'q.
                } finally {
                    runCatching { socket.close() }
                    open.decrementAndGet()
                }
            }
        }
    }

    private class Session(val id: String, val name: String, val channel: SecureChannel) {
        /** Hozirgi tomosha belgisi: tez o'chirib-yoqilganda eski oqim yangisiga xalaqit bermaydi. */
        val watch = AtomicReference<Any?>()
        var streamer: Thread? = null
    }

    private fun serve(socket: Socket) {
        val channel = SecureChannel.host(socket) { id ->
            if (id == SecureChannel.PAIR_ID) pairing.value?.key else Store.guestKey(id)
        }
        val first = channel.receive()
        if (first.type != Msg.HELLO) return
        val hello = JSONObject(first.text())
        val name = hello.optString("name").take(40).ifBlank { "Android" }
        val answer = JSONObject().put("id", Store.myId).put("name", Store.myName)
        if (channel.guestId == SecureChannel.PAIR_ID) {
            val id = hello.getString("id")
            if (!Regex("[0-9a-f]{16}").matches(id) || id == SecureChannel.PAIR_ID) return
            pairing.value = null // QR bir martalik.
            val key = Pairing.newKey().hex()
            Store.saveGuest(Peer(id, name, key))
            channel.send(Msg.HELLO, answer.put("key", key).toString())
            justPaired.value = name
            refresh()
            return
        }
        channel.send(Msg.HELLO, answer.toString())
        channel.maxMessage = 64 * 1024
        channel.setTimeout(12_000)
        val session = Session(channel.guestId, name, channel)
        sessions += session
        refresh()
        try {
            while (true) handle(session, channel.receive())
        } finally {
            session.watch.set(null)
            channel.close()
            sessions -= session
            refresh()
        }
    }

    private fun handle(session: Session, message: uz.qos1mov.arvox.net.Message) {
        when (message.type) {
            Msg.PING -> session.channel.send(Msg.PONG, status().toString())
            Msg.WATCH -> watch(session, message.body.get().toInt() == 1)
            Msg.KEYFRAME -> Screen.requestKeyframe()
            Msg.GESTURE -> {
                val duration = message.body.int.toLong()
                val points = FloatArray(message.body.remaining() / 4) { message.body.float }
                TouchService.instance?.play(points, duration)
            }
            Msg.ACTION -> runCatching { act(message.text()) }
            Msg.TEXT -> main.post { runCatching { TouchService.instance?.type(message.text()) } }
            Msg.URL -> openUrl(message.text())
        }
    }

    private fun status(): JSONObject {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return JSONObject()
            .put("battery", if (level < 0 || scale <= 0) -1 else level * 100 / scale)
            .put("charging", (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
            .put("touch", TouchService.instance != null)
            .put("live", Screen.live.value)
    }

    private fun watch(session: Session, on: Boolean) {
        if (!on) {
            session.watch.set(null)
            return
        }
        val token = Any()
        if (!session.watch.compareAndSet(null, token)) return
        wake()
        val previous = session.streamer
        session.streamer = thread(name = "arvox-stream") {
            previous?.join()
            if (session.watch.get() !== token) return@thread
            val lock = wifiLock()
            runCatching { lock.acquire() }
            watcher.value = session.name
            refresh()
            try {
                Screen.stream(app, session.channel) { session.watch.get() === token }
            } catch (_: IOException) {
                session.channel.close()
            } finally {
                session.watch.compareAndSet(token, null)
                runCatching { lock.release() }
                if (sessions.none { it.watch.get() != null }) watcher.value = null
                refresh()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun wifiLock(): WifiManager.WifiLock {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        return wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "arvox:stream")
    }

    @Suppress("DEPRECATION")
    private fun wake() {
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val flags = PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE
        runCatching { power.newWakeLock(flags, "arvox:wake").acquire(10_000L) }
    }

    private fun act(action: String) {
        when (action) {
            "wake" -> wake()
            "video" -> askVideo()
            "ring" -> main.post { ring(true) }
            "ring_stop" -> main.post { ring(false) }
            "vol_up", "vol_down" -> {
                val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val step = if (action == "vol_up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, step, AudioManager.FLAG_SHOW_UI)
            }
            else -> TouchService.instance?.act(action)
        }
    }

    /** Tizim oynasini ochadi, "Boshlash"ni telefon egasi bosadi. */
    private fun askVideo() {
        if (Screen.live.value) return
        wake()
        val intent = Intent(app, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val touch = TouchService.instance
        if (touch != null) {
            touch.startActivity(intent)
            return
        }
        val note = NotificationCompat.Builder(app, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(tr("Ekranni ko'rmoqchi", "Хотят увидеть экран", "Someone wants to see the screen"))
            .setContentText(tr("Ruxsat berish uchun bos", "Нажми, чтобы разрешить", "Tap to allow"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(app, 2, intent, PendingIntent.FLAG_IMMUTABLE))
            .build()
        notifications().notify(NOTE_ASK, note)
    }

    private fun openUrl(text: String) {
        val url = Uri.parse(text.trim())
        if (url.scheme?.lowercase() !in setOf("http", "https")) return
        wake()
        val context: Context = TouchService.instance ?: app
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private val ringOff = Runnable { ring(false) }

    /** "Telefonni top": ovozsiz rejimda ham 20 soniya jiringlaydi. */
    private fun ring(on: Boolean) {
        main.removeCallbacks(ringOff)
        runCatching { ringtone?.stop() }
        ringtone = null
        if (!on) return
        runCatching {
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return
        ringtone = RingtoneManager.getRingtone(app, sound)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            play()
        }
        main.postDelayed(ringOff, 20_000)
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(QUIET_CHANNEL, tr("Ulanish holati", "Состояние", "Connection status"), NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, tr("So'rovlar", "Запросы", "Requests"), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun notifications(): NotificationManager {
        createChannels(app)
        return app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    /** Bildirishnoma doim haqiqiy holatni ko'rsatadi: kim ulangan, kim ko'ryapti. */
    @Synchronized
    private fun refresh() {
        connected.value = sessions.map { it.name }.distinct()
        val watching = watcher.value
        TouchService.instance?.showBadge(watching != null)
        if (server == null || Store.guests.value.isEmpty()) {
            notifications().cancel(NOTE_STATUS)
            return
        }
        val title = when {
            watching != null -> tr("$watching ekranni ko'ryapti", "$watching смотрит экран", "$watching is watching this screen")
            connected.value.isNotEmpty() -> tr("Ulangan: ", "Подключено: ", "Connected: ") + connected.value.joinToString()
            else -> tr("Arvox kutib turibdi", "Arvox ждёт", "Arvox is ready")
        }
        val off = PendingIntent.getBroadcast(app, 3, Intent(app, OffReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(app, QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .addAction(0, tr("O'chirish", "Выключить", "Turn off"), off)
            .build()
        notifications().notify(NOTE_STATUS, note)
    }
}

/** Bildirishnomadagi "O'chirish": qayta yoqilguncha hech kim ulana olmaydi. */
class OffReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Store.setHostOn(false)
        Host.stop()
        ScreenShareService.stop(context)
    }
}
