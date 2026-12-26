package uz.qos1mov.arvox.remote

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** H.264 oqimini Surface'ga chizadi. Surface yo'qolsa yoki kadr tushib qolsa, keyingi to'liq kadrdan davom etadi. */
class VideoDecoder(private val askKeyframe: () -> Unit) {
    val frames = AtomicInteger()

    private class Running(val codec: MediaCodec) {
        @Volatile var on = true
        var drain: Thread? = null
    }

    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var header = ByteArray(0)
    private var running: Running? = null
    private var needsKey = true
    private var askedAt = 0L

    @Synchronized
    fun setSurface(value: Surface?) {
        halt()
        surface = value
    }

    @Synchronized
    fun setFormat(w: Int, h: Int) {
        halt()
        header = ByteArray(0)
        width = w
        height = h
    }

    @Synchronized
    fun feed(flags: Int, timeUs: Long, data: ByteBuffer) {
        if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            header = ByteArray(data.remaining()).also { data.get(it) }
            return
        }
        val key = flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        if (surface == null || width == 0) return
        if (needsKey && !key) {
            val now = SystemClock.elapsedRealtime()
            if (now - askedAt > 500) {
                askedAt = now
                askKeyframe()
            }
            return
        }
        try {
            val codec = (running ?: begin()).codec
            val index = codec.dequeueInputBuffer(200_000)
            val input = if (index >= 0) codec.getInputBuffer(index) else null
            if (input == null) {
                needsKey = true
                return
            }
            input.clear()
            // SPS/PPS har to'liq kadr oldiga qo'yiladi: bu barcha dekoderlarda ishlaydi.
            val size = (if (key) header.size else 0) + data.remaining()
            if (size > input.capacity()) {
                codec.queueInputBuffer(index, 0, 0, timeUs, 0)
                needsKey = true
                return
            }
            if (key) input.put(header)
            input.put(data)
            codec.queueInputBuffer(index, 0, size, timeUs, 0)
            needsKey = false
        } catch (_: Exception) {
            halt()
        }
    }

    private fun begin(): Running {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, (width * height * 3 / 2).coerceAtLeast(512 * 1024))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(format, surface, null, 0)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw e
        }
        val next = Running(codec)
        next.drain = thread(name = "arvox-draw") {
            val info = MediaCodec.BufferInfo()
            try {
                while (next.on) {
                    val index = codec.dequeueOutputBuffer(info, 20_000)
                    if (index >= 0) {
                        codec.releaseOutputBuffer(index, true)
                        frames.incrementAndGet()
                    }
                }
            } catch (_: IllegalStateException) {
                // Dekoder xato berdi; feed() uni qaytadan ochadi.
            }
        }
        running = next
        return next
    }

    private fun halt() {
        needsKey = true
        askedAt = 0
        val old = running ?: return
        running = null
        old.on = false
        old.drain?.join(1000)
        runCatching { old.codec.stop() }
        runCatching { old.codec.release() }
    }
}
