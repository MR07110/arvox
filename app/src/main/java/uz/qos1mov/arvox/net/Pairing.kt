package uz.qos1mov.arvox.net

import java.security.SecureRandom

/** QR ichidagi ma'lumot: qayerga ulanish va bir martalik kalit. */
class Pairing(val hosts: List<String>, val port: Int, val key: ByteArray) {

    fun toUri(): String = "$PREFIX?h=${hosts.joinToString(",")}&p=$port&k=${key.toHex()}"

    companion object {
        const val PREFIX = "arvox://pair"
        private const val KEY_BYTES = 16
        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private val HEX_KEY = Regex("[0-9a-f]{${KEY_BYTES * 2}}")

        fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

        /** Arvox QR'i bo'lmasa null. */
        fun parse(text: String): Pairing? {
            if (!text.startsWith("$PREFIX?")) return null
            val query = text.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val hosts = query["h"].orEmpty().split(',').filter { IPV4.matches(it) }.take(6)
            val port = query["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val key = query["k"]?.lowercase()?.takeIf { HEX_KEY.matches(it) } ?: return null
            if (hosts.isEmpty()) return null
            return Pairing(hosts, port, key.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        }

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
