package uz.qos1mov.arvox

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import uz.qos1mov.arvox.net.hex
import uz.qos1mov.arvox.net.unhex

data class Peer(val id: String, val name: String, val key: String, val host: String = "", val port: Int = 0) {
    fun toJson(): JSONObject =
        JSONObject().put("id", id).put("name", name).put("key", key).put("host", host).put("port", port)

    companion object {
        fun of(o: JSONObject) =
            Peer(o.getString("id"), o.getString("name"), o.getString("key"), o.optString("host"), o.optInt("port"))
    }
}

/** Bir marta juftlashgan telefonlar shu yerda qoladi, reboot'dan keyin ham. */
object Store {
    private lateinit var prefs: SharedPreferences
    private val deviceList = MutableStateFlow<List<Peer>>(emptyList())
    private val guestList = MutableStateFlow<List<Peer>>(emptyList())

    /** Men boshqaradigan telefonlar. */
    val devices: StateFlow<List<Peer>> get() = deviceList

    /** Shu telefonni boshqara oladiganlar. */
    val guests: StateFlow<List<Peer>> get() = guestList

    /** Egasi o'chirib qo'ysa, hech kim ulana olmaydi. */
    val hostOn = MutableStateFlow(true)

    lateinit var myId: String
        private set

    val myName: String =
        if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL
        else "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    fun init(context: Context) {
        prefs = context.getSharedPreferences("arvox", Context.MODE_PRIVATE)
        myId = prefs.getString("id", null) ?: ByteArray(8).also { SecureRandom().nextBytes(it) }.hex().also {
            prefs.edit().putString("id", it).apply()
        }
        deviceList.value = read("devices")
        guestList.value = read("guests")
        hostOn.value = prefs.getBoolean("hostOn", true)
    }

    fun setHostOn(on: Boolean) {
        hostOn.value = on
        prefs.edit().putBoolean("hostOn", on).apply()
    }

    fun guestKey(id: String): ByteArray? = guestList.value.firstOrNull { it.id == id }?.key?.unhex()

    fun saveDevice(peer: Peer) = save(deviceList, "devices", peer)

    fun saveGuest(peer: Peer) = save(guestList, "guests", peer)

    fun removeDevice(id: String) = remove(deviceList, "devices", id)

    fun removeGuest(id: String) = remove(guestList, "guests", id)

    @Synchronized
    private fun save(list: MutableStateFlow<List<Peer>>, name: String, peer: Peer) {
        val old = list.value
        list.value = if (old.any { it.id == peer.id }) old.map { if (it.id == peer.id) peer else it } else old + peer
        write(list, name)
    }

    @Synchronized
    private fun remove(list: MutableStateFlow<List<Peer>>, name: String, id: String) {
        list.value = list.value.filter { it.id != id }
        write(list, name)
    }

    private fun write(list: StateFlow<List<Peer>>, name: String) {
        prefs.edit().putString(name, JSONArray(list.value.map { it.toJson() }).toString()).apply()
    }

    private fun read(name: String): List<Peer> = try {
        val array = JSONArray(prefs.getString(name, "[]"))
        List(array.length()) { Peer.of(array.getJSONObject(it)) }
    } catch (_: Exception) {
        emptyList()
    }
}
