package uz.qos1mov.arvox.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import uz.qos1mov.arvox.host.Screen
import uz.qos1mov.arvox.remote.Fleet
import uz.qos1mov.arvox.remote.Link
import uz.qos1mov.arvox.tr

/** Narigi telefon butun ekranni egallaydi; boshqaruv suzuvchi doirada. */
@Composable
fun RemoteScreen(id: String, onBack: () -> Unit) {
    val links by Fleet.links.collectAsState()
    val link = links[id]
    val view = LocalView.current
    val activity = LocalContext.current as? Activity

    DisposableEffect(Unit) {
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        if (window != null && Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            bars?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (link == null) {
            BackHandler(onBack = onBack)
            Waiting(tr("Ulanmoqda...", "Подключаюсь...", "Connecting..."), asleep = true)
        } else {
            Remote(link, links.values, onBack)
        }
    }
}

@Composable
private fun Remote(link: Link, all: Collection<Link>, onBack: () -> Unit) {
    val state by link.state.collectAsState()
    val video by link.video.collectAsState()
    val image by link.image.collectAsState()
    val noVideo by link.noVideo.collectAsState()
    var together by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    val activity = LocalContext.current as? Activity
    val shot = image
    val size = video ?: shot?.let { it.width to it.height }
    val wide = size != null && size.first > size.second

    fun each(work: (Link) -> Unit) =
        if (together) all.filter { it.state.value.online }.forEach(work) else work(link)

    // "Orqaga" ham narigi telefonga ketadi; bu yerdan faqat doiradagi "Chiqish" bilan chiqiladi.
    BackHandler { if (state.online && size != null) each { it.action("back") } else onBack() }

    DisposableEffect(link) {
        link.watch(true)
        onDispose { link.watch(false) }
    }
    LaunchedEffect(wide) {
        activity?.requestedOrientation =
            if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (size != null) {
            val theirs = size.first.toFloat() / size.second
            val ours = maxWidth / maxHeight
            // Nisbat yaqin bo'lsa qora chetsiz to'liq ekran, uzoq bo'lsa buzmasdan sig'diriladi.
            val fit = when {
                abs(theirs / ours - 1f) < 0.16f -> Modifier.fillMaxSize()
                else -> Modifier.aspectRatio(theirs, matchHeightConstraintsFirst = theirs < ours)
            }
            Box(fit) {
                if (video != null) {
                    VideoView(link)
                } else if (shot != null) {
                    Image(shot.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
                TouchPad { points, duration -> each { it.gesture(points, duration) } }
            }
        }
    }

    if (size == null || !state.online) {
        Waiting(
            when {
                !state.online -> tr("${link.peer.name} qidirilmoqda...", "Ищу ${link.peer.name}...", "Looking for ${link.peer.name}...")
                noVideo == Screen.TAKEN -> tr("Boshqa telefon ko'ryapti", "Смотрит другой телефон", "Another phone is watching")
                noVideo == Screen.NEEDS_CONSENT -> tr(
                    "Narigi telefonda «Boshlash»ni bosish kerak",
                    "Нажми «Начать» на том телефоне",
                    "Tap “Start” on the other phone",
                )
                else -> tr("Kiryapman...", "Вхожу...", "Slipping in...")
            },
            asleep = !state.online,
        ) {
            if (state.online && noVideo != 0) {
                Spacer(Modifier.height(18.dp))
                Chip(tr("So'rov yuborish", "Отправить запрос", "Ask now"), background = Lime, color = Ink) {
                    if (noVideo == Screen.NEEDS_CONSENT) link.action("video") else link.watch(true)
                }
            }
        }
    }

    Controls { close ->
        fun act(name: String) {
            close()
            each { it.action(name) }
        }
        Tool(tr("Chiqish", "Выйти", "Exit"), strong = true, onClick = onBack)
        Tool(tr("Orqaga", "Назад", "Back")) { act("back") }
        Tool("Home") { act("home") }
        Tool(tr("Ilovalar", "Приложения", "Recents")) { act("recents") }
        if (state.online && !state.live) {
            Tool(tr("Silliq video", "Плавное видео", "Smooth video"), strong = true) {
                close()
                link.action("video")
            }
        }
        if (all.size > 1) {
            Tool(tr("Hammasi birga", "Все вместе", "All together"), strong = together) { together = !together }
        }
        Tool(tr("Yozish", "Печать", "Type")) {
            close()
            typing = true
        }
        Tool(tr("Link ochish", "Открыть ссылку", "Open link")) {
            close()
            linking = true
        }
        Tool(tr("Bildirishnomalar", "Уведомления", "Notifications")) { act("notifications") }
        Tool(tr("Ovoz −", "Звук −", "Volume −")) { each { it.action("vol_down") } }
        Tool(tr("Ovoz +", "Звук +", "Volume +")) { each { it.action("vol_up") } }
        Tool(tr("Qulflash", "Заблокировать", "Lock")) { act("lock") }
        Tool(tr("Uyg'otish", "Разбудить", "Wake")) { act("wake") }
        if (state.online && !state.touch) {
            Text(
                tr("Narigi telefonda boshqarish yoqilmagan", "Управление там выключено", "Control is off on that phone"),
                Modifier.padding(6.dp),
                color = Lime,
                fontSize = 13.sp,
            )
        }
    }

    if (typing) {
        TextDialog(tr("Narigi telefonga yozish", "Напечатать на том телефоне", "Type on the other phone"), onDone = { text ->
            each { it.type(text) }
        }) { typing = false }
    }
    if (linking) {
        TextDialog(tr("Link ochish", "Открыть ссылку", "Open a link"), "https://", onDone = { url ->
            each { it.openUrl(url) }
        }) { linking = false }
    }
}

@Composable
private fun Waiting(text: String, asleep: Boolean, extra: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().background(Ink).padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ghost(Modifier.height(180.dp), body = Lime, face = Ink, eyes = Lime, asleep = asleep)
        Spacer(Modifier.height(22.dp))
        Text(text, color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        extra()
    }
}

/** Shisha ko'rinish: yarim shaffof qatlam va yorug' qirra. Xira qilishsiz, shuning uchun eski telefonda ham silliq. */
private fun Modifier.glass(shape: Shape): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color(0xB3272B33), Color(0xD90D0F12))))
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f))), shape)

@Composable
private fun Tool(text: String, strong: Boolean = false, onClick: () -> Unit) {
    Chip(
        text,
        background = if (strong) Lime else Color.White.copy(alpha = 0.14f),
        color = if (strong) Ink else Paper,
        onClick = onClick,
    )
}

/** Istalgan joyga suriladigan doira; bosilsa asboblar ochiladi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(tools: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val ball = with(density) { 54.dp.toPx() }
        val edge = with(density) { 10.dp.toPx() }
        val right = constraints.maxWidth - ball - edge
        val bottom = constraints.maxHeight - ball - edge
        val place = remember(right, bottom) { Animatable(Offset(right, bottom * 0.62f), Offset.VectorConverter) }

        AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { open = false },
            )
        }
        AnimatedVisibility(
            open,
            Modifier.align(Alignment.Center),
            enter = fadeIn() + scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), initialScale = 0.7f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            FlowRow(
                Modifier
                    .padding(24.dp)
                    .widthIn(max = 380.dp)
                    .glass(RoundedCornerShape(34.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) { tools { open = false } }
        }
        Box(
            Modifier
                .offset { IntOffset(place.value.x.roundToInt(), place.value.y.roundToInt()) }
                .size(54.dp)
                .pointerInput(right, bottom) {
                    detectDragGestures(
                        onDragEnd = {
                            val x = if (place.value.x < right / 2) edge else right
                            scope.launch { place.animateTo(Offset(x, place.value.y), spring(dampingRatio = 0.55f, stiffness = 380f)) }
                        },
                    ) { change, drag ->
                        change.consume()
                        val next = place.value + drag
                        scope.launch {
                            place.snapTo(Offset(next.x.coerceIn(0f, right + edge), next.y.coerceIn(edge, bottom.coerceAtLeast(edge))))
                        }
                    }
                }
                .squishy { open = !open }
                .glass(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(26.dp)) {
                for (i in -1..1) drawCircle(Lime, 2.6.dp.toPx(), center + Offset(i * 8.dp.toPx(), 0f))
            }
        }
    }
}

@Composable
private fun VideoView(link: Link) {
    AndroidView(
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = link.decoder.setSurface(holder.surface)
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) = link.decoder.setSurface(null)
                })
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Barmoq izini yig'adi va qo'yib yuborilganda bitta harakat qilib yuboradi. */
@Composable
private fun TouchPad(onGesture: (FloatArray, Long) -> Unit) {
    var finger by remember { mutableStateOf<Offset?>(null) }
    val send by rememberUpdatedState(onGesture)
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val trail = mutableListOf(down.position)
                var end = down.uptimeMillis
                finger = down.position
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    trail += change.position
                    finger = change.position
                    end = change.uptimeMillis
                    if (!change.pressed) break
                }
                finger = null
                val moved = trail.any { (it - down.position).getDistance() > viewConfiguration.touchSlop }
                val step = trail.size / 150 + 1
                val points = if (moved) trail.filterIndexed { i, _ -> i % step == 0 || i == trail.lastIndex } else trail.take(1)
                val out = FloatArray(points.size * 2) { i ->
                    val p = points[i / 2]
                    if (i % 2 == 0) p.x / size.width else p.y / size.height
                }
                send(out, end - down.uptimeMillis)
            }
        },
    ) {
        finger?.let { drawCircle(Color.White.copy(alpha = 0.25f), 20.dp.toPx(), it) }
    }
}
