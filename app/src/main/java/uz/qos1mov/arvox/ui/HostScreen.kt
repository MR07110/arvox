package uz.qos1mov.arvox.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.util.Locale
import uz.qos1mov.arvox.Store
import uz.qos1mov.arvox.host.Host
import uz.qos1mov.arvox.host.Screen
import uz.qos1mov.arvox.host.TouchService
import uz.qos1mov.arvox.tr

/** Telefonning o'z ko'rinishiga moslashgan jonli qo'llanma (HTML/CSS). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Guide(kind: String, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            try {
                WebView(context).apply {
                    // Busiz WebView sahifa balandligini 0 deb hisoblaydi va hech narsa ko'rinmaydi.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    loadUrl("file:///android_asset/guide.html#" + guideOptions(context, kind))
                }
            } catch (_: Exception) {
                View(context) // WebView yo'q telefonlarda yozma qadamlar qoladi.
            }
        },
        modifier = modifier,
        onRelease = { (it as? WebView)?.destroy() },
    )
}

private fun guideOptions(context: Context, kind: String): String {
    val maker = Build.MANUFACTURER.lowercase()
    val brand = when {
        maker in setOf("xiaomi", "redmi", "poco") -> "xiaomi"
        maker == "samsung" -> "samsung"
        else -> "stock"
    }
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return "kind=$kind&sdk=${Build.VERSION.SDK_INT}&brand=$brand&lang=${Locale.getDefault().language}&dark=${if (night) 1 else 0}"
}

@Composable
fun TouchGuideScreen(restricted: Boolean, onBack: () -> Unit, onOpen: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Lime).safeDrawingPadding().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) { Chip("←", onClick = onBack) }
        Spacer(Modifier.height(12.dp))
        Title(
            if (restricted) {
                tr("Android qulflab qo'yibdi. Ochamiz", "Android заблокировал. Откроем", "Android locked it. Let's open it")
            } else {
                tr("Arvohga qo'l beramiz", "Дадим призраку руки", "Give the ghost some hands")
            },
            Modifier.fillMaxWidth(),
        )
        Text(
            if (restricted) {
                tr(
                    "⋮ ni bosib, «Cheklangan sozlamalarga ruxsat berish»ni tanla. ⋮ ko'rinmasa, avval Arvox'ni yoqishga urinib ko'r.",
                    "Нажми ⋮ и выбери «Разрешить ограниченные настройки». Нет ⋮? Сначала попробуй включить Arvox.",
                    "Tap ⋮ and choose “Allow restricted settings”. No ⋮? Try turning Arvox on first.",
                )
            } else {
                tr(
                    "Videodagidek qil: ro'yxatdan Arvox'ni topib yoq. Yoqsang, o'zim davom etaman.",
                    "Сделай как на видео: найди Arvox и включи. Дальше я сам.",
                    "Do what the video does: find Arvox and turn it on. I'll take it from there.",
                )
            },
            Modifier.fillMaxWidth().padding(top = 6.dp),
            color = Ink,
            fontSize = 16.sp,
        )
        Guide(if (restricted) "restricted" else "access", Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp))
        BigButton(tr("Sozlamani ochish", "Открыть настройки", "Open settings"), Modifier.fillMaxWidth(), onClick = onOpen)
        Spacer(Modifier.height(10.dp))
        BigButton(
            if (restricted) {
                tr("Ruxsat berdim", "Разрешил", "Done, next")
            } else {
                tr("Faqat ko'rsatish", "Только показывать", "Just show the screen")
            },
            Modifier.fillMaxWidth(),
            filled = false,
            onClick = onSkip,
        )
    }
}

@Composable
fun HostScreen(onBack: () -> Unit, onNewCode: () -> Unit, onVideo: () -> Unit, onTouch: () -> Unit, onBattery: () -> Unit) {
    val pairing by Host.pairing.collectAsState()
    val paired by Host.justPaired.collectAsState()
    val guests by Store.guests.collectAsState()
    val live by Screen.live.collectAsState()
    val touch by TouchService.enabled.collectAsState()
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Column(
        Modifier.fillMaxSize().background(Lime).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) { Chip("←", onClick = onBack) }
        Spacer(Modifier.height(12.dp))
        val code = pairing
        when {
            code != null -> {
                Title(tr("Ikkinchi telefonda skanerla", "Отсканируй другим телефоном", "Scan with your other phone"), Modifier.fillMaxWidth())
                Note(
                    tr(
                        "Arvox → Telefon ushlash. Bir marta yetadi, keyin o'zi ulanadi.",
                        "Arvox → Поймать телефон. Один раз, дальше сам.",
                        "Arvox → Catch a phone. Once is enough, it reconnects by itself.",
                    ),
                )
                Ghost(Modifier.height(130.dp).offset(y = 34.dp))
                Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Color.White).padding(26.dp)) {
                    Image(
                        remember(code) { qr(code.toUri()).asImageBitmap() },
                        contentDescription = "QR",
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            paired != null -> {
                Title(tr("$paired ulandi!", "$paired подключён!", "$paired is in!"), Modifier.fillMaxWidth())
                if (live) {
                    Note(tr("Hammasi tayyor. Bu telefonni qo'yib qo'ysang bo'ladi.", "Всё готово. Этот телефон можно отложить.", "All set. You can put this phone down."))
                    Ghost(Modifier.height(240.dp).padding(vertical = 14.dp))
                } else {
                    Note(tr("Oxirgi qadam: silliq video uchun ruxsat.", "Последний шаг: разреши плавное видео.", "Last step: allow smooth video."))
                    Guide("cast", Modifier.fillMaxWidth().height(340.dp).padding(vertical = 12.dp))
                    BigButton(tr("Videoni yoqish", "Включить видео", "Turn on video"), Modifier.fillMaxWidth(), onClick = onVideo)
                }
            }
            else -> {
                Title(tr("Avval Wi-Fi'ga ulan", "Сначала подключись к Wi-Fi", "Join a Wi-Fi first"), Modifier.fillMaxWidth())
                Ghost(Modifier.height(220.dp).padding(vertical = 14.dp), asleep = true)
                BigButton(tr("Qayta tekshirish", "Проверить снова", "Check again"), Modifier.fillMaxWidth(), onClick = onNewCode)
            }
        }
        Spacer(Modifier.height(20.dp))
        if (!touch) {
            BigButton(tr("Boshqarishni yoqish", "Включить управление", "Turn on control"), Modifier.fillMaxWidth(), filled = false, onClick = onTouch)
            Spacer(Modifier.height(10.dp))
        }
        BigButton(
            tr("Fonda o'chib qolmasin", "Не закрывать в фоне", "Keep alive in background"),
            Modifier.fillMaxWidth(),
            filled = false,
            onClick = onBattery,
        )
        if (guests.isNotEmpty()) {
            Text(
                tr("Bu telefonni kim boshqara oladi", "Кто может управлять", "Who can control this phone"),
                Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 8.dp),
                color = Ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
            )
            guests.forEach { guest ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(guest.name, Modifier.weight(1f), color = Ink, fontSize = 16.sp)
                    Chip(tr("O'chirish", "Удалить", "Remove")) { Host.forget(guest.id) }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(top = 6.dp), color = Ink, fontSize = 16.sp)
}

private fun qr(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val pixels = IntArray(matrix.width * matrix.height) {
        if (matrix.get(it % matrix.width, it / matrix.width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
