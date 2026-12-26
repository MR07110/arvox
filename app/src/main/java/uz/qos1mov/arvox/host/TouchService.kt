package uz.qos1mov.arvox.host

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.annotation.RequiresApi
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import uz.qos1mov.arvox.R
import uz.qos1mov.arvox.Store

/**
 * Masofadan kelgan bosishlarni bajaradi. Tizim bu xizmatni reboot'dan keyin o'zi yoqadi,
 * shuning uchun juftlashgan telefonlar qayta QR'siz ulanadi.
 */
class TouchService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var badge: ImageView? = null

    override fun onServiceConnected() {
        instance = this
        enabled.value = true
        if (Store.guests.value.isNotEmpty()) Host.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        forget()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        forget()
        worker.shutdown()
        super.onDestroy()
    }

    private fun forget() {
        if (instance === this) {
            instance = null
            enabled.value = false
        }
    }

    /** [points]: 0..1 oralig'idagi x, y juftliklari. */
    fun play(points: FloatArray, durationMs: Long) {
        if (points.size < 2) return
        val size = Screen.realSize(this)
        fun x(i: Int) = points[i].coerceIn(0f, 1f) * (size.x - 1)
        fun y(i: Int) = points[i + 1].coerceIn(0f, 1f) * (size.y - 1)
        val path = Path().apply { moveTo(x(0), y(0)) }
        for (i in 2 until points.size - 1 step 2) path.lineTo(x(i), y(i))
        val duration = durationMs.coerceIn(40, GestureDescription.getMaxGestureDuration())
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        main.post {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(description: GestureDescription?) {
                        completed.incrementAndGet()
                    }
                },
                null,
            )
        }
    }

    fun act(action: String): Boolean {
        val code = when (action) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "lock" -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else return false
            else -> return false
        }
        return performGlobalAction(code)
    }

    /** Fokusdagi maydonga matn qo'shadi. */
    fun type(text: String) {
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        val hint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText
        val old = if (hint || node.isPassword) "" else node.text?.toString().orEmpty()
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old + text)
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    @RequiresApi(30)
    fun capture(): Bitmap? {
        val done = CountDownLatch(1)
        var result: Bitmap? = null
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            worker,
            object : TakeScreenshotCallback {
                override fun onSuccess(shot: ScreenshotResult) {
                    val buffer = shot.hardwareBuffer
                    result = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    buffer.close()
                    done.countDown()
                }

                override fun onFailure(errorCode: Int) = done.countDown()
            },
        )
        done.await(2, TimeUnit.SECONDS)
        return result
    }

    /** Kimdir ekranni ko'rayotganda chetda kichkina arvoh turadi: egasi doim bilib tursin. */
    fun showBadge(show: Boolean) = main.post {
        val windows = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        badge?.let { runCatching { windows.removeView(it) } }
        badge = null
        if (show) {
            val side = (30 * resources.displayMetrics.density).toInt()
            val params = WindowManager.LayoutParams(
                side,
                side,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            )
            params.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            val view = ImageView(this)
            view.setImageResource(R.drawable.ic_badge)
            if (runCatching { windows.addView(view, params) }.isSuccess) badge = view
        }
    }

    companion object {
        @Volatile
        var instance: TouchService? = null
            private set
        val enabled = MutableStateFlow(false)
        val completed = AtomicInteger()

        fun isTurnedOn(context: Context): Boolean = instance != null ||
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().contains("${context.packageName}/")
    }
}
