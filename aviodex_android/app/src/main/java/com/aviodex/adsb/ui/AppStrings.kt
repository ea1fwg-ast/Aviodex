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

enum class UnitSystem(val code: String) {
    AVIATION("aviation"),
    METRIC("metric");

    companion object {
        fun fromCode(code: String?): UnitSystem {
            return when (code?.trim()?.lowercase(Locale.ROOT)) {
                "metric" -> METRIC
                else -> AVIATION
            }
        }
    }
}

object AppUnits {
    @Volatile
    var current: UnitSystem = UnitSystem.AVIATION
}

val LocalUnitSystem = staticCompositionLocalOf { UnitSystem.AVIATION }

enum class RadarLabelMode(val code: String, val labelEs: String, val labelEn: String) {
    STD("std", "Etq: Std", "Lbl: Std"),
    FULL("full", "Etq: Full", "Lbl: Full"),
    MIN("min", "Etq: Min", "Lbl: Min");

    fun labelFor(lang: AppLanguage): String = if (lang == AppLanguage.EN) labelEn else labelEs

    fun next(): RadarLabelMode = when (this) {
        STD -> FULL
        FULL -> MIN
        MIN -> STD
    }

    companion object {
        fun fromCode(code: String?): RadarLabelMode {
            return entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: STD
        }
    }
}

fun formatAltitude(ft: Int, units: UnitSystem = AppUnits.current): String {
    return if (units == UnitSystem.METRIC) {
        "${kotlin.math.round(ft * 0.3048).toInt()} m"
    } else {
        "$ft ft"
    }
}

fun formatRadarAlt(ft: Int, units: UnitSystem = AppUnits.current): String {
    return if (units == UnitSystem.METRIC) {
        "${kotlin.math.round(ft * 0.3048).toInt()}m"
    } else {
        "FL${ft / 100}"
    }
}

fun formatSpeed(kt: Int, units: UnitSystem = AppUnits.current): String {
    return if (units == UnitSystem.METRIC) {
        "${kotlin.math.round(kt * 1.852).toInt()} km/h"
    } else {
        "$kt kt"
    }
}

fun formatVerticalRate(fpm: Int, units: UnitSystem = AppUnits.current): String {
    return if (units == UnitSystem.METRIC) {
        val mps = fpm * 0.00508
        when {
            fpm > 0 -> String.format(Locale.US, "▲ +%.1f m/s", mps)
            fpm < 0 -> String.format(Locale.US, "▼ %.1f m/s", mps)
            else -> "0.0 m/s"
        }
    } else {
        when {
            fpm > 0 -> "▲ +$fpm fpm"
            fpm < 0 -> "▼ $fpm fpm"
            else -> "0 fpm"
        }
    }
}
