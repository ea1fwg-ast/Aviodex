package com.aviodex.adsb.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftModelSpec
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CardRouteInfo(
    val originIata: String,
    val originIcao: String,
    val originCity: String,
    val destIata: String,
    val destIcao: String,
    val destCity: String,
    val callsign: String
)

object CollectorCardExporter {

    private val SAFE_NAME_REGEX = Regex("[^A-Za-z0-9_-]")

    fun renderAircraftCardPng(
        context: Context,
        record: AircraftRecord,
        modelPhotoPaths: Map<String, String>,
        spotterRankTitle: String
    ): File {
        val spec = AircraftModelCatalog.lookup(record.typeCode)
            ?: if (record.typeCode.isNotEmpty() || record.modelName.isNotEmpty()) {
                AircraftModelCatalog.fallbackSpec(
                    record.typeCode.ifEmpty { "—" },
                    record.modelName,
                    record.manufacturer
                )
            } else null

        val rarity = spec?.rarity ?: Rarity.COMMON
        val lang = AppLocale.current
        val hasOwnPhoto = !record.photoPath.isNullOrEmpty() && File(record.photoPath).exists()
        val photoPath = if (hasOwnPhoto) record.photoPath else modelPhotoPaths[record.typeCode]
        val credit = when {
            hasOwnPhoto && record.photoCredit.isNotEmpty() -> "${tr("Foto", "Photo", lang)}: ${record.photoCredit}"
            !hasOwnPhoto && !photoPath.isNullOrEmpty() -> "${tr("Foto genérica", "Generic photo", lang)} · ${record.typeCode}"
            else -> ""
        }

        val title = record.callsign.ifEmpty { record.icao }
        val subtitle = spec?.name ?: record.modelName.ifEmpty { tr("Aeronave ADS-B", "ADS-B Aircraft", lang) }
        val metaLine = listOf(
            record.registration.ifEmpty { "ICAO ${record.icao}" },
            record.manufacturer.ifEmpty { spec?.manufacturer ?: "" },
            record.operatorName
        ).filter { it.isNotEmpty() }.joinToString(" · ")

        val routeInfo = if (record.originIata.isNotEmpty() && record.destIata.isNotEmpty()) {
            CardRouteInfo(
                originIata = record.originIata,
                originIcao = record.originIcao,
                originCity = record.originCity.ifEmpty { record.originName }.ifEmpty { record.originIcao },
                destIata = record.destIata,
                destIcao = record.destIcao,
                destCity = record.destCity.ifEmpty { record.destName }.ifEmpty { record.destIcao },
                callsign = record.routeCallsign.ifEmpty { record.callsign }.ifEmpty { record.icao }
            )
        } else null

        val units = AppUnits.current
        val altVal = record.maxAltFt?.let { formatAltitude(it, units) } ?: record.lastAltFt?.let { formatAltitude(it, units) } ?: "—"
        val spdVal = record.maxSpeedKt?.let { formatSpeed(it, units) } ?: record.groundSpeedKt?.let { formatSpeed(it, units) } ?: "—"
        val distVal = record.maxDistanceKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "—"
        val seenVal = "${record.seenCount}x"

        val emgTag = if (record.hadEmergency || record.isEmergency) {
            "SQUAWK ${record.emergencyCode.ifEmpty { "7700" }}"
        } else null

        val safeId = SAFE_NAME_REGEX.replace(record.icao, "_")
        return renderCardBitmapAndSave(
            context = context,
            fileName = "aviodex_${safeId}.png",
            rarity = rarity,
            typeBadge = "${record.country} · ${record.typeCode.ifEmpty { "ADS-B" }}",
            photoPath = photoPath,
            photoCredit = credit,
            silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
            title = title,
            subtitle = subtitle,
            metaLine = metaLine,
            routeInfo = routeInfo,
            m1Label = tr("ALTITUD MÁX", "MAX ALTITUDE", lang), m1Val = altVal,
            m2Label = tr("VELOCIDAD MÁX", "MAX SPEED", lang), m2Val = spdVal,
            m3Label = tr("ESCUCHADO A", "HEARD AT", lang), m3Val = distVal,
            m4Label = tr("AVISTAMIENTOS", "SIGHTINGS", lang), m4Val = seenVal,
            emergencyTag = emgTag,
            spotterRankTitle = spotterRankTitle,
            timestampMs = record.lastSeenMs
        )
    }

    fun renderModelCardPng(
        context: Context,
        spec: AircraftModelSpec,
        photoPath: String?,
        caughtCount: Int,
        spotterRankTitle: String
    ): File {
        val lang = AppLocale.current
        val safeId = SAFE_NAME_REGEX.replace(spec.typeCode, "_")
        return renderCardBitmapAndSave(
            context = context,
            fileName = "aviodex_model_${safeId}.png",
            rarity = spec.rarity,
            typeBadge = "${tr("MODELO", "MODEL", lang)} · ${spec.typeCode}",
            photoPath = photoPath,
            photoCredit = if (!photoPath.isNullOrEmpty()) tr("Colección AvioDex", "AvioDex Collection", lang) else "",
            silhouette = spec.silhouette,
            title = spec.name,
            subtitle = "${spec.manufacturer} · ${tr("Código", "Code", lang)} ${spec.typeCode}",
            metaLine = "${tr("Motores", "Engines", lang)}: ${spec.engines}",
            m1Label = tr("CRUCERO", "CRUISE", lang), m1Val = if (spec.cruiseKt > 0) formatSpeed(spec.cruiseKt) else "—",
            m2Label = tr("AUTONOMÍA", "FLIGHT RANGE", lang), m2Val = if (spec.rangeKm > 0) "${spec.rangeKm} km" else "—",
            m3Label = tr("ENVERGADURA", "WINGSPAN", lang), m3Val = spec.wingspanM,
            m4Label = tr("CAPTURADOS", "CAUGHT", lang), m4Val = "${caughtCount}x",
            routeInfo = null,
            emergencyTag = null,
            spotterRankTitle = spotterRankTitle,
            timestampMs = System.currentTimeMillis()
        )
    }

    fun shareAircraftCard(
        context: Context,
        record: AircraftRecord,
        modelPhotoPaths: Map<String, String>,
        spotterRankTitle: String
    ): File? {
        return try {
            val file = renderAircraftCardPng(context, record, modelPhotoPaths, spotterRankTitle)
            launchShareIntent(context, file, "${tr("Carta AvioDex", "AvioDex Card")} · ${record.callsign.ifEmpty { record.icao }}")
            file
        } catch (_: Exception) {
            null
        }
    }

    fun shareModelCard(
        context: Context,
        spec: AircraftModelSpec,
        photoPath: String?,
        caughtCount: Int,
        spotterRankTitle: String
    ): File? {
        return try {
            val file = renderModelCardPng(context, spec, photoPath, caughtCount, spotterRankTitle)
            launchShareIntent(context, file, "${tr("Carta AvioDex", "AvioDex Card")} · ${spec.name}")
            file
        } catch (_: Exception) {
            null
        }
    }

    private fun launchShareIntent(context: Context, file: File, subject: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(share, tr("Compartir Carta AvioDex", "Share AvioDex Card")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun renderCardBitmapAndSave(
        context: Context,
        fileName: String,
        rarity: Rarity,
        typeBadge: String,
        photoPath: String?,
        photoCredit: String,
        silhouette: SilhouetteType,
        title: String,
        subtitle: String,
        metaLine: String,
        routeInfo: CardRouteInfo?,
        m1Label: String, m1Val: String,
        m2Label: String, m2Val: String,
        m3Label: String, m3Val: String,
        m4Label: String, m4Val: String,
        emergencyTag: String?,
        spotterRankTitle: String,
        timestampMs: Long
    ): File {
        val w = 1080
        val h = 1440
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val accent = rarity.colorHex.toInt()

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                Color.parseColor("#07111F"),
                Color.parseColor("#132238"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Outer & inner collector border
        val outerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            color = accent
        }
        canvas.drawRoundRect(RectF(28f, 28f, w - 28f, h - 28f), 38f, 38f, outerBorder)

        val innerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(95, 226, 232, 240)
        }
        canvas.drawRoundRect(RectF(44f, 44f, w - 44f, h - 44f), 28f, 28f, innerBorder)

        // Top header bar
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("AVIODEX · COLLECTOR CARD", 74f, 106f, headerPaint)

        // Rarity pill on top right
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        val badgeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = accent
        }
        val lang = AppLocale.current
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val badgeRect = RectF(740f, 66f, 1006f, 122f)
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgePaint)
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgeStroke)
        canvas.drawText(rarity.labelFor(lang).uppercase(Locale.US), badgeRect.centerX(), 104f, badgeTextPaint)

        // Photo frame (444 px tall when route card is shown, 520 px otherwise)
        val photoBottom = if (routeInfo != null) 590f else 668f
        val photoRect = RectF(64f, 148f, w - 64f, photoBottom)
        val photoBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F1C2E")
        }
        canvas.drawRoundRect(photoRect, 26f, 26f, photoBg)

        var drewPhoto = false
        if (!photoPath.isNullOrEmpty() && File(photoPath).exists()) {
            val src = BitmapFactory.decodeFile(photoPath)
            if (src != null) {
                canvas.save()
                val clipPath = Path().apply { addRoundRect(photoRect, 26f, 26f, Path.Direction.CW) }
                canvas.clipPath(clipPath)
                val scale = maxOf(
                    photoRect.width() / src.width.toFloat(),
                    photoRect.height() / src.height.toFloat()
                )
                val dw = src.width * scale
                val dh = src.height * scale
                val left = photoRect.centerX() - dw / 2f
                val top = photoRect.centerY() - dh / 2f
                canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
                src.recycle()
                drewPhoto = true
            }
        }
        if (!drewPhoto) {
            drawSilhouetteOnCanvas(canvas, photoRect, silhouette, accent)
        }
        val photoBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRoundRect(photoRect, 26f, 26f, photoBorder)

        // Type badge inside photo top-left
        val chipBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 11, 18, 32) }
        val chipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val typeBounds = Rect()
        chipText.getTextBounds(typeBadge, 0, typeBadge.length, typeBounds)
        val typeRect = RectF(84f, 168f, 124f + typeBounds.width(), 214f)
        canvas.drawRoundRect(typeRect, 12f, 12f, chipBg)
        canvas.drawText(typeBadge, 104f, 200f, chipText)

        if (photoCredit.isNotEmpty()) {
            val crPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                textSize = 20f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawRoundRect(RectF(photoRect.right - 360f, photoRect.bottom - 48f, photoRect.right - 14f, photoRect.bottom - 14f), 10f, 10f, chipBg)
            canvas.drawText(photoCredit.take(32), photoRect.right - 26f, photoRect.bottom - 24f, crPaint)
        }

        // Identity block
        var y = if (routeInfo != null) 656f else 748f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (routeInfo != null) 58f else 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(title.take(22), 70f, y, titlePaint)

        if (!emergencyTag.isNullOrEmpty()) {
            val emgBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DC2626") }
            val emgTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 24f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val emgTop = y - 48f
            val emgRect = RectF(748f, emgTop, 1008f, emgTop + 54f)
            canvas.drawRoundRect(emgRect, 14f, 14f, emgBg)
            canvas.drawText(emergencyTag, emgRect.centerX(), emgTop + 36f, emgTxt)
        }

        y += if (routeInfo != null) 46f else 52f
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = if (routeInfo != null) 34f else 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(subtitle.take(34), 70f, y, subPaint)

        if (metaLine.isNotEmpty()) {
            y += if (routeInfo != null) 36f else 42f
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                textSize = if (routeInfo != null) 25f else 26f
            }
            canvas.drawText(metaLine.take(52), 70f, y, metaPaint)
        }

        if (routeInfo != null) {
            drawRouteBox(canvas, RectF(70f, 762f, w - 70f, 906f), routeInfo)
        }

        // 2x2 Metrics Grid
        val boxTop = if (routeInfo != null) 932f else 910f
        val boxH = if (routeInfo != null) 160f else 165f
        val gap = if (routeInfo != null) 22f else 24f
        val boxW = (w - 140f - gap) / 2f
        drawMetricBox(canvas, RectF(70f, boxTop, 70f + boxW, boxTop + boxH), m1Label, m1Val, Color.parseColor("#A78BFA"))
        drawMetricBox(canvas, RectF(70f + boxW + gap, boxTop, w - 70f, boxTop + boxH), m2Label, m2Val, Color.parseColor("#F59E0B"))
        drawMetricBox(canvas, RectF(70f, boxTop + boxH + gap, 70f + boxW, boxTop + 2 * boxH + gap), m3Label, m3Val, Color.parseColor("#38BDF8"))
        drawMetricBox(canvas, RectF(70f + boxW + gap, boxTop + boxH + gap, w - 70f, boxTop + 2 * boxH + gap), m4Label, m4Val, Color.parseColor("#34D399"))

        // Footer (NO coordinates)
        val footerLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = 2f
        }
        canvas.drawLine(70f, 1308f, w - 70f, 1308f, footerLine)

        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestampMs))
        val footerLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 24f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Spotter: $spotterRankTitle", 70f, 1368f, footerLeft)
        canvas.drawText("$dateStr · AvioDex ADS-B", w - 70f, 1368f, footerRight)

        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        pruneCacheDir(dir)
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bmp.recycle()
        return outFile
    }

    private fun drawMetricBox(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        accent: Int
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#16243A") }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#293B57")
        }
        canvas.drawRoundRect(rect, 20f, 20f, bg)
        canvas.drawRoundRect(rect, 20f, 20f, stroke)

        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(label, rect.left + 26f, rect.top + 52f, lblPaint)
        canvas.drawText(value.take(16), rect.left + 26f, rect.top + 118f, valPaint)
    }

    private fun drawRouteBox(canvas: Canvas, rect: RectF, route: CardRouteInfo) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#102238") }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#38BDF8")
        }
        canvas.drawRoundRect(rect, 22f, 22f, bg)
        canvas.drawRoundRect(rect, 22f, 22f, stroke)

        val originIataPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 50f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val destIataPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#34D399")
            textSize = 50f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val cityLeftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cityRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val icaoLeftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 20f
        }
        val icaoRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 20f
            textAlign = Paint.Align.RIGHT
        }

        val leftX = rect.left + 34f
        val rightX = rect.right - 34f
        canvas.drawText(route.originIata, leftX, rect.top + 62f, originIataPaint)
        canvas.drawText(route.originCity.take(20), leftX, rect.top + 96f, cityLeftPaint)
        if (route.originIcao.isNotEmpty()) {
            canvas.drawText(route.originIcao, leftX, rect.top + 124f, icaoLeftPaint)
        }

        canvas.drawText(route.destIata, rightX, rect.top + 62f, destIataPaint)
        canvas.drawText(route.destCity.take(20), rightX, rect.top + 96f, cityRightPaint)
        if (route.destIcao.isNotEmpty()) {
            canvas.drawText(route.destIcao, rightX, rect.top + 124f, icaoRightPaint)
        }

        // Center flight line + right-pointing vector plane + callsign
        val cx = rect.centerX()
        val lineY = rect.top + 56f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = 3f
        }
        canvas.drawLine(cx - 120f, lineY, cx - 28f, lineY, trackPaint)
        canvas.drawLine(cx + 28f, lineY, cx + 120f, lineY, trackPaint)

        val planePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FDE047")
            style = Paint.Style.FILL
        }
        val plane = Path().apply {
            moveTo(cx + 18f, lineY)
            lineTo(cx - 12f, lineY - 14f)
            lineTo(cx - 4f, lineY)
            lineTo(cx - 12f, lineY + 14f)
            close()
        }
        canvas.drawPath(plane, planePaint)

        val csPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(route.callsign.take(10), cx, rect.top + 114f, csPaint)
    }

    private fun drawSilhouetteOnCanvas(
        canvas: Canvas,
        rect: RectF,
        type: SilhouetteType,
        accent: Int
    ) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val s = minOf(rect.width(), rect.height()) * 0.34f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, Color.red(accent), Color.green(accent), Color.blue(accent))
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            when (type) {
                SilhouetteType.HELICOPTER -> {
                    addOval(RectF(cx - s * 0.3f, cy - s * 0.3f, cx + s * 0.3f, cy + s * 0.45f), Path.Direction.CW)
                    addRect(RectF(cx - s * 0.9f, cy - s * 0.05f, cx + s * 0.9f, cy + s * 0.05f), Path.Direction.CW)
                    addRect(RectF(cx - s * 0.08f, cy + s * 0.35f, cx + s * 0.08f, cy + s * 0.95f), Path.Direction.CW)
                }
                else -> {
                    val wingSpan = if (type == SilhouetteType.WIDEBODY || type == SilhouetteType.QUADJET) s * 1.1f else s * 0.92f
                    moveTo(cx, cy - s * 0.95f)
                    lineTo(cx + s * 0.14f, cy - s * 0.3f)
                    lineTo(cx + wingSpan, cy + s * 0.12f)
                    lineTo(cx + wingSpan, cy + s * 0.28f)
                    lineTo(cx + s * 0.14f, cy + s * 0.14f)
                    lineTo(cx + s * 0.12f, cy + s * 0.65f)
                    lineTo(cx + s * 0.38f, cy + s * 0.9f)
                    lineTo(cx, cy + s * 0.8f)
                    lineTo(cx - s * 0.38f, cy + s * 0.9f)
                    lineTo(cx - s * 0.12f, cy + s * 0.65f)
                    lineTo(cx - s * 0.14f, cy + s * 0.14f)
                    lineTo(cx - wingSpan, cy + s * 0.28f)
                    lineTo(cx - wingSpan, cy + s * 0.12f)
                    lineTo(cx - s * 0.14f, cy - s * 0.3f)
                    close()
                }
            }
        }
        canvas.drawPath(path, p)
    }

    private fun pruneCacheDir(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > 10) {
            files.drop(10).forEach { it.delete() }
        }
    }
}
