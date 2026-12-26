package uz.qos1mov.arvox.net

import java.net.Inet4Address
import java.net.NetworkInterface

object LocalNet {
    private val HOTSPOT = listOf("ap", "swlan", "softap", "wlan1")
    private val NOT_LOCAL = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "dummy", "p2p")

    /** Wi-Fi va hotspot manzillari, ehtimoli kattasi birinchi. Mobil internet va VPN kirmaydi. */
    fun addresses(): List<String> = try {
        interfaces()
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
    } catch (_: Exception) {
        emptyList()
    }

    /** Katta tarmoqlarda ham hammaga yetadigan manzillar. */
    fun broadcasts(): List<String> = try {
        interfaces().flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast?.hostAddress }.distinct()
    } catch (_: Exception) {
        emptyList()
    }

    private fun interfaces(): List<NetworkInterface> =
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { net -> net.isUp && !net.isLoopback && NOT_LOCAL.none { net.name.startsWith(it) } }
            .sortedBy { net ->
                when {
                    HOTSPOT.any { net.name.startsWith(it) } -> 1
                    net.name.startsWith("wlan") -> 0
                    else -> 2
                }
            }
}
