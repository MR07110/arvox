package uz.qos1mov.arvox.host

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import uz.qos1mov.arvox.R
import uz.qos1mov.arvox.tr

/** Jonli video ruxsatini ushlab turadi. */
class ScreenShareService : Service() {
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            ServiceCompat.startForeground(this, NOTE, notification(), type)
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(intent.getIntExtra(EXTRA_CODE, 0), data)
            if (projection == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            projection.registerCallback(callback, Handler(Looper.getMainLooper()))
            Screen.attach(projection)
            Host.start(this)
        } catch (_: RuntimeException) {
            stopSelf() // Ruxsat eskirgan yoki tizim rad etdi.
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Screen.detach()
        super.onDestroy()
    }

    private fun notification(): Notification {
        Host.createChannels(this)
        val off = PendingIntent.getBroadcast(this, 4, Intent(this, StopVideoReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Host.QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(tr("Jonli ekran yoqilgan", "Экран транслируется", "Live screen is on"))
            .setOngoing(true)
            .addAction(0, tr("To'xtatish", "Остановить", "Stop"), off)
            .build()
    }

    companion object {
        private const val NOTE = 1
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"

        fun start(context: Context, code: Int, data: Intent) {
            val intent = Intent(context, ScreenShareService::class.java).putExtra(EXTRA_CODE, code).putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenShareService::class.java))
        }
    }
}

class StopVideoReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ScreenShareService.stop(context)
}
