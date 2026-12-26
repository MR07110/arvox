package uz.qos1mov.arvox

import java.util.Locale

/** Telefon tiliga qarab matn: o'zbekcha, ruscha yoki inglizcha. */
fun tr(uz: String, ru: String, en: String): String = when (Locale.getDefault().language) {
    "uz" -> uz
    "ru" -> ru
    else -> en
}
