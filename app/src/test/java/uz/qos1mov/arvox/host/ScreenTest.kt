package uz.qos1mov.arvox.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTest {
    @Test
    fun scaledSizesSuitEveryEncoder() {
        for ((w, h) in listOf(1080 to 2400, 2400 to 1080, 720 to 1600, 1440 to 3200, 1768 to 2208, 480 to 800)) {
            val (sw, sh) = Screen.scaled(w, h, 1280)
            assertEquals(0, sw % 16)
            assertEquals(0, sh % 16)
            assertTrue(maxOf(sw, sh) <= 1280)
            assertEquals(w.toFloat() / h, sw.toFloat() / sh, 0.08f)
        }
    }
}
