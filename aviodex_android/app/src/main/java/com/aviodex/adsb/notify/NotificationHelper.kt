package com.aviodex.adsb.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aviodex.adsb.R
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftModelSpec
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.SpotterBadge
import com.aviodex.adsb.model.SpotterRank
import com.aviodex.adsb.ui.AppLocale
import com.aviodex.adsb.ui.MainActivity
import com.aviodex.adsb.ui.tr

object NotificationHelper {
    const val CHANNEL_SERVICE = "aviodex_service"
    const val CHANNEL_NEW_AIRCRAFT = "aviodex_new_aircraft"
    const val CHANNEL_NEW_MODEL = "aviodex_new_model"
    const val CHANNEL_EMERGENCY = "aviodex_emergency"
    const val CHANNEL_WATCHLIST = "aviodex_watchlist"
    const val CHANNEL_RARE = "aviodex_rare"
    const val CHANNEL_ACHIEVEMENTS = "aviodex_achievements"
    const val SERVICE_NOTIFICATION_ID = 1001
    private const val ACHIEVEMENT_NOTIFICATION_ID = 2001

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            "Conexión Heltec V3 (BLE)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantiene la escucha Bluetooth segura con la Heltec V3"
        }
        val catchChannel = NotificationChannel(
            CHANNEL_NEW_AIRCRAFT,
            "Nuevos aviones (AvioDex)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso instantáneo cuando detectas un avión nuevo"
        }
        val modelChannel = NotificationChannel(
            CHANNEL_NEW_MODEL,
            "Nuevos modelos en el aire",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso especial cuando descubres un modelo de avión nuevo para tu colección"
            enableVibration(true)
        }
        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY,
            "Emergencias Squawk 7700/7600/7500",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerta prioritaria ante códigos de emergencia ADS-B"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 500)
        }
        val watchlistChannel = NotificationChannel(
            CHANNEL_WATCHLIST,
            "Objetivos Watchlist",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso cuando aparece un modelo marcado con estrella en tu Watchlist"
            enableVibration(true)
        }
        val rareChannel = NotificationChannel(
            CHANNEL_RARE,
            "Avistamientos Épicos y Legendarios",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso especial para aeronaves Épicas o Legendarias"
            enableVibration(true)
        }
        val achievementChannel = NotificationChannel(
            CHANNEL_ACHIEVEMENTS,
            "Niveles y Medallas",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Resumen discreto al subir de nivel o desbloquear nuevas medallas"
        }
        manager.createNotificationChannel(serviceChannel)
        manager.createNotificationChannel(catchChannel)
        manager.createNotificationChannel(modelChannel)
        manager.createNotificationChannel(emergencyChannel)
        manager.createNotificationChannel(watchlistChannel)
        manager.createNotificationChannel(rareChannel)
        manager.createNotificationChannel(achievementChannel)
    }

    fun buildServiceNotification(context: Context, statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle("AvioDex ADS-B")
            .setContentText(statusText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    fun notifyNewAircraft(context: Context, record: AircraftRecord, totalCount: Int) {
        if (!canPostNotifications(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            record.icao.hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val label = record.callsign.ifEmpty { record.icao }
        val modelPart = record.modelName.ifEmpty { record.typeCode }.let { if (it.isNotEmpty()) " · $it" else "" }
        val regPart = record.registration.let { if (it.isNotEmpty()) " ($it)" else "" }
        val altPart = record.lastAltFt?.let { " · ${it} ft" } ?: ""

        val notification = NotificationCompat.Builder(context, CHANNEL_NEW_AIRCRAFT)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(tr("Nuevo avión capturado #$totalCount", "New aircraft logged #$totalCount"))
            .setContentText("$label$regPart$modelPart$altPart")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(record.icao.hashCode(), notification)
    }

    fun notifyNewModel(
        context: Context,
        record: AircraftRecord,
        spec: AircraftModelSpec,
        totalModels: Int
    ) {
        if (!canPostNotifications(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            ("model_" + spec.typeCode).hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val label = record.callsign.ifEmpty { record.icao }
        val reg = record.registration.ifEmpty { record.icao }

        val lang = AppLocale.current
        val notification = NotificationCompat.Builder(context, CHANNEL_NEW_MODEL)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(tr(
                "Nuevo modelo en el aire ($totalModels/${AircraftModelCatalog.models.size})",
                "New model in the air ($totalModels/${AircraftModelCatalog.models.size})",
                lang
            ))
            .setContentText("${spec.name} [${spec.rarity.labelFor(lang)}] · $label ($reg)")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(("model_" + spec.typeCode).hashCode(), notification)
    }

    fun notifyEmergency(context: Context, record: AircraftRecord) {
        if (!canPostNotifications(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            ("emg_" + record.icao).hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val sq = record.emergencyCode.ifEmpty { "7700" }
        val label = record.callsign.ifEmpty { record.icao }
        val altPart = record.lastAltFt?.let { " · $it ft" } ?: ""
        val notification = NotificationCompat.Builder(context, CHANNEL_EMERGENCY)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(tr("EMERGENCIA SQUAWK $sq", "EMERGENCY SQUAWK $sq"))
            .setContentText("$label (${record.icao})$altPart")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(("emg_" + record.icao).hashCode(), notification)
    }

    fun notifyWatchlistHit(context: Context, record: AircraftRecord, spec: AircraftModelSpec) {
        if (!canPostNotifications(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            ("watch_" + record.icao).hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val label = record.callsign.ifEmpty { record.icao }
        val altPart = record.lastAltFt?.let { " · $it ft" } ?: ""
        val notification = NotificationCompat.Builder(context, CHANNEL_WATCHLIST)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(tr("Objetivo Watchlist: ${spec.typeCode}", "Watchlist target: ${spec.typeCode}"))
            .setContentText("${spec.name} · $label$altPart")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(("watch_" + record.icao).hashCode(), notification)
    }

    fun notifyRareSighting(context: Context, record: AircraftRecord, spec: AircraftModelSpec) {
        if (!canPostNotifications(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            ("rare_" + record.icao).hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val label = record.callsign.ifEmpty { record.icao }
        val altPart = record.lastAltFt?.let { " · $it ft" } ?: ""
        val lang = AppLocale.current
        val notification = NotificationCompat.Builder(context, CHANNEL_RARE)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(tr(
                "Avistamiento ${spec.rarity.labelFor(lang)}: ${spec.name}",
                "${spec.rarity.labelFor(lang)} sighting: ${spec.name}",
                lang
            ))
            .setContentText("$label (${record.registration.ifEmpty { record.icao }})$altPart")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(("rare_" + record.icao).hashCode(), notification)
    }

    fun notifyProgressionUnlocked(
        context: Context,
        newRank: SpotterRank?,
        unlockedBadges: List<SpotterBadge>
    ) {
        if (!canPostNotifications(context)) return
        if (newRank == null && unlockedBadges.isEmpty()) return
        val openIntent = PendingIntent.getActivity(
            context,
            ACHIEVEMENT_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val lang = AppLocale.current
        val title = when {
            newRank != null && unlockedBadges.isNotEmpty() ->
                tr("¡Nivel ${newRank.level}! · +${unlockedBadges.size} medalla(s)", "Level ${newRank.level}! · +${unlockedBadges.size} badge(s)", lang)
            newRank != null ->
                tr("¡Subiste a Nivel ${newRank.level}: ${newRank.title}!", "Reached Level ${newRank.level}: ${newRank.title}!", lang)
            unlockedBadges.size == 1 ->
                tr("Medalla desbloqueada: ${unlockedBadges.first().title}", "Badge unlocked: ${unlockedBadges.first().title}", lang)
            else ->
                tr("${unlockedBadges.size} nuevas medallas desbloqueadas", "${unlockedBadges.size} new badges unlocked", lang)
        }
        val body = buildString {
            if (newRank != null && unlockedBadges.isNotEmpty()) {
                append(newRank.title).append(" · ")
            }
            if (unlockedBadges.isNotEmpty()) {
                append(unlockedBadges.take(3).joinToString(", ") { it.title })
                if (unlockedBadges.size > 3) {
                    append(tr(" y ${unlockedBadges.size - 3} más", " and ${unlockedBadges.size - 3} more", lang))
                }
            } else if (newRank != null) {
                append(tr("¡Sigue cazando aviones para llegar al nivel 25!", "Keep spotting aircraft to reach level 25!", lang))
            }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ACHIEVEMENTS)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(ACHIEVEMENT_NOTIFICATION_ID, notification)
    }

    private fun canPostNotifications(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}
