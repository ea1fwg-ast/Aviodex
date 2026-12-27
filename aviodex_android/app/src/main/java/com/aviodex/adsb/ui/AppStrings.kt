package com.aviodex.adsb.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

enum class AppLanguage(val code: String, val shortLabel: String) {
    ES("es", "ES"),
    EN("en", "EN");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return when (code?.trim()?.lowercase(Locale.ROOT)) {
                "en" -> EN
                "es" -> ES
                else -> if (Locale.getDefault().language.equals("en", ignoreCase = true)) EN else ES
            }
        }
    }
}

object AppLocale {
    @Volatile
    var current: AppLanguage = AppLanguage.ES
}

val LocalAppLang = staticCompositionLocalOf { AppLanguage.ES }

fun tr(es: String, en: String, lang: AppLanguage = AppLocale.current): String {
    return if (lang == AppLanguage.EN) en else es
}

@Composable
fun s(es: String, en: String): String {
    return if (LocalAppLang.current == AppLanguage.EN) en else es
}
