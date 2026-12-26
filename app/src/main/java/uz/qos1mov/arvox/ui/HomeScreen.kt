package uz.qos1mov.arvox.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import uz.qos1mov.arvox.AppModel
import uz.qos1mov.arvox.Peer
import uz.qos1mov.arvox.Store
import uz.qos1mov.arvox.remote.Fleet
import uz.qos1mov.arvox.remote.Link
import uz.qos1mov.arvox.remote.LinkState
import uz.qos1mov.arvox.tr

private fun jokes() = listOf(
    tr("Telefoningga arvoh kirdi", "В телефоне завёлся призрак", "There's a ghost in your phone"),
    tr("Buu! Qo'rqdingmi?", "Бу! Испугался?", "Boo! Scared?"),
    tr("Qitiqlama!", "Не щекочи!", "Hey, that tickles!"),
    tr("Menga yana telefon ber", "Дай ещё телефон", "Feed me more phones"),
    tr("Devordan o'taman, Wi-Fi'siz o'tolmayman", "Сквозь стены могу, без Wi-Fi — нет", "I walk through walls, but I need Wi-Fi"),
    tr("Shoshma, uxlayotgandim", "Я вообще-то спал", "I was napping, you know"),
)

@Composable
fun HomeScreen(model: AppModel, onScan: () -> Unit, onHost: () -> Unit, onOpen: (String) -> Unit) {
    val devices by Store.devices.collectAsState()
    val links by Fleet.links.collectAsState()
    var joke by remember { mutableIntStateOf(0) }
    val jokes = remember { jokes() }
    var menuFor by remember { mutableStateOf<Peer?>(null) }

    LaunchedEffect(model.message) {
        if (model.message != null) {
            delay(4500)
            model.message = null
        }
    }

    Column(Modifier.fillMaxSize().background(Lime).safeDrawingPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("arvox", Modifier.weight(1f), color = Ink, fontSize = 44.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp)
            if (devices.isNotEmpty()) Ghost(Modifier.height(58.dp), onPoke = { joke = (joke + 1) % jokes.size })
        }
        val say = if (model.pairing) tr("Ushlayapman...", "Ловлю...", "Catching it...") else model.message ?: jokes[joke]
        AnimatedContent(say, label = "say") {
            Text(it, Modifier.fillMaxWidth(), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        UpdateBanner(model)
        if (devices.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                Ghost(Modifier.fillMaxSize(0.9f), onPoke = { joke = (joke + 1) % jokes.size })
            }
        } else {
            AllBar(links.values)
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                Modifier.weight(1f).padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(devices, key = { it.id }) { peer ->
                    DeviceCard(peer, links[peer.id], onOpen = { onOpen(peer.id) }, onMenu = { menuFor = peer })
                }
            }
        }
        BigButton(tr("Telefon ushlash", "Поймать телефон", "Catch a phone"), Modifier.fillMaxWidth(), onClick = onScan)
        Spacer(Modifier.height(10.dp))
        BigButton(
            tr("Shu telefonni ulash", "Подключить этот телефон", "Share this phone"),
            Modifier.fillMaxWidth(),
            filled = false,
            onClick = onHost,
        )
        Spacer(Modifier.height(16.dp))
    }

    menuFor?.let { peer -> DeviceMenu(peer, links[peer.id]) { menuFor = null } }
}

@Composable
private fun UpdateBanner(model: AppModel) {
    val update = model.update ?: return
    val progress = model.progress
    Spacer(Modifier.height(12.dp))
    Chip(
        if (progress == null) {
            tr("Yangi versiya ${update.name}: o'rnatish", "Новая версия ${update.name}: установить", "Version ${update.name} is out: install")
        } else {
            tr("Yuklanmoqda", "Загрузка", "Downloading") + " ${(progress * 100).toInt()}%"
        },
        Modifier.fillMaxWidth(),
        onClick = model::installUpdate,
    )
}

/** Hammasiga birdan buyruq. */
@Composable
private fun AllBar(links: Collection<Link>) {
    var askLink by remember { mutableStateOf(false) }
    if (links.size < 2) return
    fun all(work: (Link) -> Unit) = links.filter { it.state.value.online }.forEach(work)
    Row(
        Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Hammasi:", "Все:", "All:"), color = Ink, fontWeight = FontWeight.Black)
        Chip(tr("Link ochish", "Открыть ссылку", "Open link")) { askLink = true }
        Chip("Home") { all { it.action("home") } }
        Chip(tr("Qulflash", "Заблокировать", "Lock")) { all { it.action("lock") } }
        Chip(tr("Uyg'otish", "Разбудить", "Wake")) { all { it.action("wake") } }
    }
    if (askLink) {
        TextDialog(tr("Hammasida ochiladi", "Откроется на всех", "Opens on every phone"), "https://", onDone = { url ->
            all { it.openUrl(url) }
        }) { askLink = false }
    }
}

@Composable
private fun DeviceCard(peer: Peer, link: Link?, onOpen: () -> Unit, onMenu: () -> Unit) {
    val state = link?.state?.collectAsState()?.value ?: LinkState()
    Column(
        Modifier
            .squishy(onOpen)
            .clip(RoundedCornerShape(30.dp))
            .background(if (state.online) Ink else Ink.copy(alpha = 0.62f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Ghost(Modifier.height(84.dp), body = Lime, face = Ink, eyes = Lime, asleep = !state.online)
            Spacer(Modifier.weight(1f))
            Chip("⋯", background = Color.White.copy(alpha = 0.14f), onClick = onMenu)
        }
        Spacer(Modifier.height(10.dp))
        Text(peer.name, color = Paper, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                !state.online -> tr("Uxlayapti...", "Спит...", "Asleep...")
                state.battery >= 0 -> "${state.battery}%" + if (state.charging) " ⚡" else ""
                else -> tr("Uyg'oq", "Не спит", "Awake")
            },
            color = Lime,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DeviceMenu(peer: Peer, link: Link?, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(peer.name, fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(tr("Jiringlatib topish", "Найти звонком", "Ring to find it"), Modifier.fillMaxWidth()) { link?.action("ring") }
                BigButton(tr("Jim bo'l", "Тихо", "Stop ringing"), Modifier.fillMaxWidth(), filled = false) { link?.action("ring_stop") }
                TextButton(onClick = {
                    Store.removeDevice(peer.id)
                    Fleet.sync(context)
                    onClose()
                }) { Text(tr("Qo'yib yuborish (o'chirish)", "Отпустить (удалить)", "Set it free (remove)"), color = Color(0xFFC62828)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
    )
}

@Composable
fun TextDialog(title: String, start: String = "", onDone: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, fontWeight = FontWeight.Black) },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth()) },
        confirmButton = {
            TextButton(onClick = {
                if (text.isNotBlank()) onDone(text)
                onClose()
            }) { Text(tr("Yuborish", "Отправить", "Send"), fontWeight = FontWeight.Black) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Bekor", "Отмена", "Cancel")) } },
    )
}
