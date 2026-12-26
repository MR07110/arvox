package uz.qos1mov.arvox

import android.app.UiAutomation
import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uz.qos1mov.arvox.host.Host
import uz.qos1mov.arvox.host.Screen
import uz.qos1mov.arvox.host.TouchService
import uz.qos1mov.arvox.net.Pairing
import uz.qos1mov.arvox.remote.Fleet
import uz.qos1mov.arvox.remote.Link

/** Bitta telefon ham ko'rsatuvchi, ham boshqaruvchi bo'lib, butun yo'lni haqiqiy ekran bilan bosib o'tadi. */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }

    private fun waitFor(what: String, seconds: Int = 30, ready: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (!ready()) {
            assertTrue("Timed out: $what", SystemClock.elapsedRealtime() < end)
            Thread.sleep(100)
        }
    }

    @Test
    fun pairWatchControlAndReconnect() {
        shell("settings put secure enabled_accessibility_services ${context.packageName}/${TouchService::class.java.name}")
        shell("settings put secure accessibility_enabled 1")
        waitFor("touch service") { TouchService.enabled.value }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(Host.openPairing(context, listOf("127.0.0.1")))
            val code = Pairing.parse(Host.pairing.value!!.toUri())!!
            val peer = Fleet.pair(context, code)
            assertNotNull("pairing", peer)
            assertNull("QR works once", Fleet.pair(context, code))

            val link = Link(context, peer!!).start()
            waitFor("online") { link.state.value.online && link.state.value.touch }

            if (Build.VERSION.SDK_INT >= 30) {
                link.watch(true)
                waitFor("still pictures without consent") { link.image.value != null }
                link.watch(false)
                Thread.sleep(1500)
            }

            link.action("video")
            waitFor("screen consent") { Screen.live.value }
            link.watch(true)
            waitFor("video size") { link.video.value != null }
            val (w, h) = link.video.value!!
            val thread = HandlerThread("reader").apply { start() }
            val reader = ImageReader.newInstance(w, h, ImageFormat.YUV_420_888, 4)
            reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(thread.looper))
            link.decoder.setSurface(reader.surface)
            waitFor("decoded frames", 60) { link.decoder.frames.get() >= 5 }

            val gestures = TouchService.completed.get()
            link.gesture(floatArrayOf(0.5f, 0.45f, 0.5f, 0.35f), 200)
            waitFor("gesture") { TouchService.completed.get() > gestures }

            // Tarmoq uzilib, server qayta yondi: QR'siz o'zi ulanishi kerak.
            Host.stop()
            waitFor("offline") { !link.state.value.online }
            Host.start(context)
            waitFor("reconnected") { link.state.value.online }
            val before = link.decoder.frames.get()
            waitFor("video after reconnect", 60) { link.decoder.frames.get() >= before + 3 }

            link.action("home")
            waitFor("home button") { scenario.state == Lifecycle.State.CREATED }
            link.close()
            thread.quitSafely()
        }
    }
}
