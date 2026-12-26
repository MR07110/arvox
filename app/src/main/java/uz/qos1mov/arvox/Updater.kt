package uz.qos1mov.arvox

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uz.qos1mov.arvox.net.hex

class Update(val code: Int, val name: String, val sha256: String)

/** Yangi versiya har doim bitta manzilda turadi. */
object Updater {
    private const val BASE = "https://github.com/qos1mov/arvox/releases/latest/download"

    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        try {
            val o = JSONObject(open("$BASE/version.json").inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
            Update(o.getInt("code"), o.getString("name"), o.getString("sha256")).takeIf { it.code > BuildConfig.VERSION_CODE }
        } catch (_: Exception) {
            null // Internet yo'q yoki release hali chiqmagan.
        }
    }

    suspend fun download(context: Context, update: Update, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val file = File(File(context.cacheDir, "updates").apply { mkdirs() }, "arvox.apk")
        val connection = open("$BASE/arvox.apk")
        val total = connection.contentLength
        val digest = MessageDigest.getInstance("SHA-256")
        connection.inputStream.use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
        if (!digest.digest().hex().equals(update.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("Checksum mismatch")
        }
        file
    }

    /** O'rnatishni tizim oynasi so'raydi; imzo mos kelmasa, Android o'zi rad etadi. */
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        return connection
    }
}
