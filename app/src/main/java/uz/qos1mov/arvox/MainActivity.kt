package uz.qos1mov.arvox

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.qos1mov.arvox.host.ConsentActivity
import uz.qos1mov.arvox.host.Host
import uz.qos1mov.arvox.host.TouchService
import uz.qos1mov.arvox.net.Pairing
import uz.qos1mov.arvox.remote.Fleet
import uz.qos1mov.arvox.ui.ArvoxTheme
import uz.qos1mov.arvox.ui.HomeScreen
import uz.qos1mov.arvox.ui.HostScreen
import uz.qos1mov.arvox.ui.RemoteScreen
import uz.qos1mov.arvox.ui.TouchGuideScreen

enum class Page { HOME, HOST, TOUCH_GUIDE, RESTRICTED_GUIDE, REMOTE }

class AppModel(private val app: Application) : AndroidViewModel(app) {
    var page by mutableStateOf(Page.HOME)
    var remoteId by mutableStateOf("")
    var message by mutableStateOf<String?>(null)
    var pairing by mutableStateOf(false)
    var update by mutableStateOf<Update?>(null)
    var progress by mutableStateOf<Float?>(null)

    /** Sozlamalarga chiqib ketganmi: qaytganda natija tekshiriladi. */
    var leftForSettings = false

    init {
        viewModelScope.launch { update = Updater.check() }
    }

    fun pair(code: Pairing) {
        if (pairing) return
        pairing = true
        viewModelScope.launch {
            val peer = withContext(Dispatchers.IO) { Fleet.pair(app, code) }
            pairing = false
            message = if (peer != null) {
                tr("${peer.name} qo'lga tushdi!", "${peer.name} пойман!", "Caught ${peer.name}!")
            } else {
                tr(
                    "Topolmadim. Ikkala telefon bitta Wi-Fi'dami? QR'ni yangilab ko'r.",
                    "Не нашёл. Оба телефона в одном Wi-Fi? Обнови QR.",
                    "Couldn't reach it. Same Wi-Fi on both phones? Try a new QR.",
                )
            }
        }
    }

    fun installUpdate() {
        val target = update ?: return
        if (progress != null) return
        progress = 0f
        viewModelScope.launch {
            try {
                Updater.install(app, Updater.download(app, target) { progress = it })
            } catch (_: Exception) {
                message = tr("Yuklab bo'lmadi, qayta urinib ko'r", "Не удалось скачать, попробуй ещё", "Download failed, try again")
            }
            progress = null
        }
    }
}

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    private val scanner = registerForActivityResult(ScanContract()) { result ->
        when {
            result.contents != null -> pairWith(result.contents)
            result.originalIntent?.hasExtra(Intents.Scan.MISSING_CAMERA_PERMISSION) == true ->
                model.message = tr("QR o'qish uchun kameraga ruxsat ber", "Разреши камеру, чтобы читать QR", "Allow the camera to scan the QR")
        }
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { openHost() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Store.guests.value.isNotEmpty()) Host.start(this)
        if (savedInstanceState == null) intent?.dataString?.let(::pairWith)
        setContent {
            ArvoxTheme {
                val touch by TouchService.enabled.collectAsState()
                LaunchedEffect(touch, model.page) {
                    if (touch && (model.page == Page.TOUCH_GUIDE || model.page == Page.RESTRICTED_GUIDE)) startHost()
                }
                // Masofaviy ekranda "orqaga"ni RemoteScreen o'zi hal qiladi.
                BackHandler(model.page != Page.HOME && model.page != Page.REMOTE) { goHome() }
                when (model.page) {
                    Page.HOME -> HomeScreen(model, onScan = ::scan, onHost = ::beginHost, onOpen = {
                        model.remoteId = it
                        model.page = Page.REMOTE
                    })
                    Page.HOST -> HostScreen(
                        onBack = ::goHome,
                        onNewCode = ::openHost,
                        onVideo = { startActivity(Intent(this, ConsentActivity::class.java)) },
                        onTouch = { model.page = Page.TOUCH_GUIDE },
                        onBattery = ::openBattery,
                    )
                    Page.TOUCH_GUIDE -> TouchGuideScreen(false, onBack = ::goHome, onOpen = ::openTouchSettings, onSkip = ::startHost)
                    Page.RESTRICTED_GUIDE -> TouchGuideScreen(true, onBack = ::goHome, onOpen = ::openAppInfo, onSkip = ::openTouchSettings)
                    Page.REMOTE -> RemoteScreen(model.remoteId, onBack = ::goHome)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(::pairWith)
    }

    override fun onStart() {
        super.onStart()
        Fleet.start(this)
    }

    override fun onStop() {
        Fleet.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!model.leftForSettings) return
        model.leftForSettings = false
        lifecycleScope.launch {
            delay(900) // Xizmat ulanishiga vaqt.
            if (TouchService.isTurnedOn(this@MainActivity)) return@launch
            // Android 13+ APK'dan o'rnatilgan ilovaga avval alohida ruxsat so'raydi.
            when (model.page) {
                Page.TOUCH_GUIDE -> if (Build.VERSION.SDK_INT >= 33) model.page = Page.RESTRICTED_GUIDE
                Page.RESTRICTED_GUIDE -> model.page = Page.TOUCH_GUIDE
                else -> Unit
            }
        }
    }

    private fun goHome() {
        Host.closePairing()
        model.page = Page.HOME
    }

    private fun scan() {
        scanner.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setCaptureActivity(ScanActivity::class.java)
                .setOrientationLocked(true)
                .setBeepEnabled(false)
                .setPrompt(tr("Ikkinchi telefondagi QR'ga qarat", "Наведи на QR другого телефона", "Point at the QR on the other phone")),
        )
    }

    private fun pairWith(text: String) {
        val code = Pairing.parse(text)
        if (code == null) {
            model.message = tr("Bu Arvox QR'i emas", "Это не QR от Arvox", "That's not an Arvox QR")
        } else {
            model.page = Page.HOME
            model.pair(code)
        }
    }

    private fun beginHost() {
        if (TouchService.isTurnedOn(this)) startHost() else model.page = Page.TOUCH_GUIDE
    }

    private fun startHost() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(permission)
        } else {
            openHost()
        }
    }

    private fun openHost() {
        Host.openPairing(this)
        model.page = Page.HOST
    }

    private fun openTouchSettings() {
        val service = ComponentName(this, TouchService::class.java).flattenToString()
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", service)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", service) })
        model.page = Page.TOUCH_GUIDE
        openSettings(intent)
    }

    private fun openAppInfo() =
        openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun openBattery() {
        val xiaomi = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        if (runCatching { startActivity(xiaomi) }.isFailure) {
            openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openSettings(intent: Intent) {
        model.leftForSettings = true
        runCatching { startActivity(intent) }.onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}
