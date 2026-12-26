package uz.qos1mov.arvox.host

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import uz.qos1mov.arvox.net.Msg
import uz.qos1mov.arvox.net.SecureChannel

/** Ekranni uzatadi: ruxsat berilgan bo'lsa silliq H.264, bo'lmasa (Android 11+) rasmlar ketma-ketligi. */
object Screen {
    const val NEEDS_CONSENT = 1
    const val TAKEN = 2

    val live = MutableStateFlow(false)

    private val lock = ReentrantLock()

    @Volatile private var projection: MediaProjection? = null
    @Volatile private var owner: Any? = null
    @Volatile private var codec: MediaCodec? = null
    private var display: VirtualDisplay? = null

    fun attach(value: MediaProjection) {
        projection = value
        live.value = true
    }

    fun detach() {
        val old = projection ?: return
        projection = null
        live.value = false
        thread(name = "arvox-detach") {
            lock.withLock {
                display?.release()
                display = null
            }
            runCatching { old.stop() }
        }
    }

    @Suppress("DEPRECATION")
    fun realSize(context: Context): Point {
        val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return Point().also { manager.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it) }
    }

    fun requestKeyframe() {
        runCatching {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    /** [watching] false bo'lguncha yoki boshqa telefon ko'ra boshlaguncha uzatadi. */
    fun stream(context: Context, channel: SecureChannel, watching: () -> Boolean) {
        val me = Any()
        owner = me
        val active = { owner === me && watching() && !channel.isClosed }
        lock.withLock {
            var failures = 0
            while (active()) {
                val source = projection
                val touch = TouchService.instance
                try {
                    when {
                        source != null -> encode(context, source, channel, active)
                        Build.VERSION.SDK_INT >= 30 && touch != null -> snapshot(touch, channel)
                        else -> {
                            channel.send(Msg.NO_VIDEO, byteArrayOf(NEEDS_CONSENT.toByte()))
                            Thread.sleep(700)
                        }
                    }
                    failures = 0
                } catch (e: RuntimeException) {
                    if (++failures > 5) throw IOException(e)
                    Thread.sleep(300)
                }
            }
        }
        if (owner !== me && watching() && !channel.isClosed) channel.send(Msg.NO_VIDEO, byteArrayOf(TAKEN.toByte()))
    }

    @androidx.annotation.RequiresApi(30)
    private fun snapshot(touch: TouchService, channel: SecureChannel) {
        val started = SystemClock.elapsedRealtime()
        touch.capture()?.let { shot ->
            val (w, h) = scaled(shot.width, shot.height, 1100)
            val out = ByteArrayOutputStream(128 * 1024)
            Bitmap.createScaledBitmap(shot, w, h, true).compress(Bitmap.CompressFormat.JPEG, 65, out)
            channel.send(Msg.IMAGE, out.toByteArray())
        }
        // Tizim bundan tez rasm bermaydi.
        val interval = if (Build.VERSION.SDK_INT >= 31) 350L else 1050L
        Thread.sleep((interval - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(20))
    }

    private class Encoder(val codec: MediaCodec, val surface: Surface, val width: Int, val height: Int)

    private fun encode(context: Context, source: MediaProjection, channel: SecureChannel, active: () -> Boolean) {
        val size = realSize(context)
        val encoder = openEncoder(size)
        try {
            show(context, source, encoder)
            codec = encoder.codec
            channel.send(Msg.VIDEO_CONFIG, ByteBuffer.allocate(8).putInt(encoder.width).putInt(encoder.height).array())
            val info = MediaCodec.BufferInfo()
            var checked = SystemClock.elapsedRealtime()
            while (active() && projection === source) {
                val now = SystemClock.elapsedRealtime()
                if (now - checked > 300) {
                    checked = now
                    if (realSize(context) != size) return // Ekran aylandi: yangi o'lcham bilan qaytadan.
                }
                val index = encoder.codec.dequeueOutputBuffer(info, 100_000)
                if (index < 0) continue
                val packet = ByteArray(12 + info.size)
                ByteBuffer.wrap(packet).putInt(info.flags).putLong(info.presentationTimeUs)
                encoder.codec.getOutputBuffer(index)?.run {
                    position(info.offset)
                    get(packet, 12, info.size)
                }
                encoder.codec.releaseOutputBuffer(index, false)
                if (info.size > 0) channel.send(Msg.VIDEO, packet)
            }
        } finally {
            codec = null
            runCatching { display?.surface = null }
            runCatching { encoder.codec.stop() }
            encoder.codec.release()
            encoder.surface.release()
        }
    }

    /** Android 14+ bitta ruxsatga bitta VirtualDisplay beradi, shuning uchun u qayta ishlatiladi. */
    private fun show(context: Context, source: MediaProjection, encoder: Encoder) {
        val dpi = context.resources.displayMetrics.densityDpi
        val old = display
        if (old == null) {
            display = source.createVirtualDisplay(
                "Arvox",
                encoder.width,
                encoder.height,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                encoder.surface,
                null,
                null,
            )
        } else {
            old.resize(encoder.width, encoder.height, dpi)
            old.surface = encoder.surface
        }
    }

    /** Eski telefonlarda katta o'lcham ishlamasligi mumkin, shunda kichigi sinaladi. */
    private fun openEncoder(size: Point): Encoder {
        var error: Exception? = null
        for (edge in intArrayOf(1280, 960, 640)) {
            val (w, h) = scaled(size.x, size.y, edge)
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h)
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                format.setInteger(MediaFormat.KEY_BIT_RATE, (w * h * 5).coerceIn(1_000_000, 6_000_000))
                format.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 3)
                format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = codec.createInputSurface()
                codec.start()
                return Encoder(codec, surface, w, h)
            } catch (e: Exception) {
                codec.release()
                error = e
            }
        }
        throw IllegalStateException("No usable H.264 encoder", error)
    }

    /** Uzun tomoni [edge] dan oshmaydi, ikkala tomoni 16 ga bo'linadi. */
    fun scaled(width: Int, height: Int, edge: Int): Pair<Int, Int> {
        val k = minOf(1f, edge.toFloat() / maxOf(width, height))
        fun fit(v: Int) = (Math.round(v * k / 16f) * 16).coerceAtLeast(16)
        return fit(width) to fit(height)
    }
}
