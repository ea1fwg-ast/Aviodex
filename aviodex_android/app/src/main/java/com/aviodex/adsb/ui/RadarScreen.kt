package com.aviodex.adsb.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

@Composable
fun RadarScreen(
    liveFeed: List<AircraftRecord>,
    stationLat: Double = 40.4168,
    stationLon: Double = -3.7038,
    coverageSectorsKm: List<Double> = List(36) { 0.0 },
    watchlistModels: Set<String> = emptySet(),
    modelPhotoPaths: Map<String, String> = emptyMap(),
    defaultMapMode: Boolean = true,
    defaultShowRoutes: Boolean = true,
    defaultShowCoverage: Boolean = true,
    defaultLabelMode: RadarLabelMode = RadarLabelMode.STD,
    defaultPolarRangeKm: Int = 100,
    defaultPolarCompass: Boolean = true,
    onOpenAircraft: (AircraftRecord) -> Unit = {}
) {
    val units = LocalUnitSystem.current
    var mapMode by remember(defaultMapMode) { mutableStateOf(defaultMapMode) }
    var showRoutes by remember(defaultShowRoutes) { mutableStateOf(defaultShowRoutes) }
    var showCoverage by remember(defaultShowCoverage) { mutableStateOf(defaultShowCoverage) }
    var labelMode by remember(defaultLabelMode) { mutableStateOf(defaultLabelMode) }
    var selectedIcao by remember { mutableStateOf<String?>(null) }

    val positioned = remember(liveFeed) {
        liveFeed.filter { it.lat != null && it.lon != null }
    }
    val emergencyAircraft = remember(liveFeed) { liveFeed.firstOrNull { it.isEmergency } }
    val unpositionedCount = liveFeed.size - positioned.size
    val selected = positioned.find { it.icao == selectedIcao } ?: positioned.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .padding(8.dp)
    ) {
        if (emergencyAircraft != null) {
            Surface(
                color = Color(0xFFB91C1C),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clickable {
                        selectedIcao = emergencyAircraft.icao
                        onOpenAircraft(emergencyAircraft)
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val emgTitle = emergencyAircraft.callsign.ifEmpty { emergencyAircraft.icao }
                    val altStr = emergencyAircraft.lastAltFt?.let { " · ${formatAltitude(it, units)}" } ?: ""
                    Text(
                        text = "${s("EMERGENCIA", "EMERGENCY")} ${emergencyAircraft.emergencyCode} · $emgTitle$altStr",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        val lang = LocalAppLang.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = mapMode,
                onClick = { mapMode = true },
                label = { Text(s("Mapa", "Map"), maxLines = 1) }
            )
            FilterChip(
                selected = !mapMode,
                onClick = { mapMode = false },
                label = { Text("Polar", maxLines = 1) }
            )
            FilterChip(
                selected = showRoutes,
                onClick = { showRoutes = !showRoutes },
                label = { Text(s("Rutas", "Routes"), maxLines = 1) }
            )
            FilterChip(
                selected = showCoverage,
                onClick = { showCoverage = !showCoverage },
                label = { Text(s("Cobertura", "Coverage"), maxLines = 1) }
            )
            FilterChip(
                selected = labelMode != RadarLabelMode.MIN,
                onClick = { labelMode = labelMode.next() },
                label = { Text(labelMode.labelFor(lang), maxLines = 1) }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
        ) {
            if (mapMode) {
                OfflineMapView(
                    liveFeed = liveFeed,
                    positioned = positioned,
                    selected = selected,
                    stationLat = stationLat,
                    stationLon = stationLon,
                    coverageSectorsKm = coverageSectorsKm,
                    watchlistModels = watchlistModels,
                    showRoutes = showRoutes,
                    showCoverage = showCoverage,
                    labelMode = labelMode,
                    onSelectIcao = { selectedIcao = it }
                )
            } else {
                PolarRadarView(
                    liveFeed = liveFeed,
                    positioned = positioned,
                    selected = selected,
                    stationLat = stationLat,
                    stationLon = stationLon,
                    coverageSectorsKm = coverageSectorsKm,
                    watchlistModels = watchlistModels,
                    showRoutes = showRoutes,
                    showCoverage = showCoverage,
                    labelMode = labelMode,
                    defaultPolarRangeKm = defaultPolarRangeKm,
                    defaultPolarCompass = defaultPolarCompass,
                    onSelectIcao = { selectedIcao = it }
                )
            }
        }

        if (selected != null) {
            val spec = AircraftModelCatalog.lookup(selected.typeCode)
            val rarity = spec?.rarity ?: Rarity.COMMON
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clickable { onOpenAircraft(selected) },
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val ownPhoto = selected.photoPath?.takeIf { java.io.File(it).exists() }
                    val displayThumb = ownPhoto ?: modelPhotoPaths[selected.typeCode]
                    Box(modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))) {
                        AircraftPhotoOrSilhouette(
                            photoPath = displayThumb,
                            silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                            accentColor = Color(rarity.colorHex),
                            photoVersion = selected.photoUpdatedMs,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (ownPhoto == null && displayThumb != null) {
                            Surface(
                                color = Color(0xCC92400E),
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            ) {
                                Text(
                                    text = s("Genérica", "Generic"),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 3.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${selected.callsign.ifEmpty { selected.icao }} (${selected.country})",
                                color = Color(0xFFFDE047),
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (selected.hasCurrentRoute) {
                                    Surface(color = Color(0xFF0F2942), shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = selected.routeShort,
                                            color = Color(0xFF34D399),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = selected.registration.ifEmpty { "ICAO ${selected.icao}" },
                                    color = Color(0xFFE2E8F0),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        val modelText = spec?.name ?: selected.modelName.ifEmpty { selected.typeCode }
                        if (modelText.isNotEmpty()) {
                            Text(
                                text = modelText,
                                color = Color(0xFF7DD3FC),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        val altStr = selected.lastAltFt?.let { formatAltitude(it, units) } ?: "Alt —"
                        val gsStr = selected.groundSpeedKt?.let { formatSpeed(it, units) } ?: "GS —"
                        val trkStr = selected.trackDeg?.let { "${it}°" } ?: s("Rumbo —", "Hdg —")
                        val vrStr = selected.verticalRateFpm?.let { vr ->
                            when {
                                vr >= 200 -> " · ▲+${vr}"
                                vr <= -200 -> " · ▼${vr}"
                                else -> ""
                            }
                        } ?: ""
                        val watchTag = if (selected.typeCode in watchlistModels) "★ " else ""
                        val emgTag = if (selected.isEmergency) "🚨${selected.emergencyCode} · " else ""
                        Text(
                            text = "$emgTag$watchTag$altStr · $gsStr · $trkStr$vrStr",
                            color = if (selected.isEmergency) Color(0xFFFCA5A5) else Color.White,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        } else if (unpositionedCount > 0) {
            Text(
                text = s(
                    "$unpositionedCount avión(es) en vivo sin coordenadas CPR aún",
                    "$unpositionedCount live aircraft without CPR coordinates yet"
                ),
                color = Color(0xFFE2E8F0),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(4.dp)
            )
        }
    }
}

@Composable
private fun OfflineMapView(
    liveFeed: List<AircraftRecord>,
    positioned: List<AircraftRecord>,
    selected: AircraftRecord?,
    stationLat: Double,
    stationLon: Double,
    coverageSectorsKm: List<Double>,
    watchlistModels: Set<String>,
    showRoutes: Boolean,
    showCoverage: Boolean,
    labelMode: RadarLabelMode,
    onSelectIcao: (String) -> Unit
) {
    val context = LocalContext.current
    var polygons by remember { mutableStateOf<List<MapPolygon>>(emptyList()) }
    LaunchedEffect(Unit) {
        polygons = withContext(Dispatchers.IO) { OfflineMapLoader.load(context) }
    }

    var centerLat by remember { mutableDoubleStateOf(stationLat) }
    var centerLon by remember { mutableDoubleStateOf(stationLon) }
    var zoom by remember { mutableFloatStateOf(5.6f) }
    var autoCenteredOnce by remember { mutableStateOf(false) }

    LaunchedEffect(stationLat, stationLon) {
        centerLat = stationLat
        centerLon = stationLon
    }

    LaunchedEffect(positioned.size) {
        if (!autoCenteredOnce && positioned.isNotEmpty()) {
            centerLat = positioned.mapNotNull { it.lat }.average()
            centerLon = positioned.mapNotNull { it.lon }.average()
            zoom = 7.2f
            autoCenteredOnce = true
        }
    }

    val planeLabelPaint = remember {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val routeLabelPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#34D399")
            textSize = 23f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val airportPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#CBD5E1")
            textSize = 23f
            isAntiAlias = true
            isFakeBoldText = true
        }
    }

    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val newZoom = (zoom + ln(gestureZoom.toDouble()).toFloat() / ln(2.0).toFloat())
                            .coerceIn(2.0f, 11.5f)
                        val scale = 256.0 * 2.0.pow(newZoom.toDouble())
                        val curX = mercX(centerLon) * scale - pan.x
                        val curY = mercY(centerLat) * scale - pan.y
                        centerLon = invMercX(curX / scale).coerceIn(-179.9, 179.9)
                        centerLat = invMercY(curY / scale).coerceIn(-82.0, 82.0)
                        zoom = newZoom
                    }
                }
                .pointerInput(positioned, centerLat, centerLon, zoom) {
                    detectTapGestures { tap ->
                        val scale = 256.0 * 2.0.pow(zoom.toDouble())
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val cMx = mercX(centerLon) * scale
                        val cMy = mercY(centerLat) * scale
                        var bestIcao: String? = null
                        var bestDist = 76f
                        for (ac in positioned) {
                            val lat = ac.lat ?: continue
                            val lon = ac.lon ?: continue
                            val px = cx + (mercX(lon) * scale - cMx).toFloat()
                            val py = cy + (mercY(lat) * scale - cMy).toFloat()
                            val d = hypot(tap.x - px, tap.y - py)
                            if (d < bestDist) {
                                bestDist = d
                                bestIcao = ac.icao
                            }
                        }
                        if (bestIcao != null) onSelectIcao(bestIcao)
                    }
                }
        ) {
            clipRect {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val scale = 256.0 * 2.0.pow(zoom.toDouble())
            val cMx = mercX(centerLon) * scale
            val cMy = mercY(centerLat) * scale

            val viewMinLon = invMercX((cMx - cx - 20) / scale)
            val viewMaxLon = invMercX((cMx + cx + 20) / scale)
            val viewMaxLat = invMercY((cMy - cy - 20) / scale)
            val viewMinLat = invMercY((cMy + cy + 20) / scale)

            // Lat/Lon grid lines
            val gridStep = when {
                zoom >= 7.5f -> 1
                zoom >= 5.0f -> 5
                else -> 15
            }
            val startLon = (viewMinLon.toInt() / gridStep) * gridStep
            var gLon = startLon
            while (gLon <= viewMaxLon + gridStep) {
                val gx = cx + (mercX(gLon.toDouble()) * scale - cMx).toFloat()
                if (gx in -10f..(w + 10f)) {
                    drawLine(Color(0xFF1E293B), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1.4f)
                }
                gLon += gridStep
            }
            val startLat = (viewMinLat.toInt() / gridStep) * gridStep
            var gLat = startLat
            while (gLat <= viewMaxLat + gridStep) {
                val gy = cy + (mercY(gLat.toDouble()) * scale - cMy).toFloat()
                if (gy in -10f..(h + 10f)) {
                    drawLine(Color(0xFF1E293B), Offset(0f, gy), Offset(w, gy), strokeWidth = 1.4f)
                }
                gLat += gridStep
            }

            // Land polygons & coastlines (bbox-culled)
            val landPath = Path()
            for (poly in polygons) {
                if (poly.maxLat < viewMinLat || poly.minLat > viewMaxLat ||
                    poly.maxLon < viewMinLon || poly.minLon > viewMaxLon
                ) {
                    continue
                }
                val count = poly.lats.size
                if (count < 3) continue
                landPath.reset()
                for (i in 0 until count) {
                    val px = cx + (mercX(poly.lons[i].toDouble()) * scale - cMx).toFloat()
                    val py = cy + (mercY(poly.lats[i].toDouble()) * scale - cMy).toFloat()
                    if (i == 0) landPath.moveTo(px, py) else landPath.lineTo(px, py)
                }
                landPath.close()
                drawPath(landPath, color = Color(0xFF0D1B2E))
                drawPath(landPath, color = Color(0xFF60A5FA), style = Stroke(width = 2.2f))
            }

            // Airports when zoomed in enough
            if (zoom >= 4.5f) {
                for (ap in OfflineMapLoader.airports) {
                    if (ap.lat < viewMinLat || ap.lat > viewMaxLat ||
                        ap.lon < viewMinLon || ap.lon > viewMaxLon
                    ) continue
                    val ax = cx + (mercX(ap.lon) * scale - cMx).toFloat()
                    val ay = cy + (mercY(ap.lat) * scale - cMy).toFloat()
                    drawCircle(color = Color(0xFF94A3B8), radius = 4.5f, center = Offset(ax, ay))
                    drawContext.canvas.nativeCanvas.drawText(ap.code, ax + 7f, ay + 6f, airportPaint)
                }
            }

            // 360° Antenna Coverage Rose + Station pin
            if (showCoverage && coverageSectorsKm.any { it > 0.0 }) {
                val rosePath = Path()
                var started = false
                for (i in 0 until 36) {
                    val rKm = coverageSectorsKm.getOrElse(i) { 0.0 }.coerceAtLeast(1.0)
                    val (dLat, dLon) = destLatLon(stationLat, stationLon, i * 10.0 + 5.0, rKm)
                    val rx = cx + (mercX(dLon) * scale - cMx).toFloat()
                    val ry = cy + (mercY(dLat) * scale - cMy).toFloat()
                    if (!started) {
                        rosePath.moveTo(rx, ry)
                        started = true
                    } else {
                        rosePath.lineTo(rx, ry)
                    }
                }
                if (started) {
                    rosePath.close()
                    drawPath(rosePath, color = Color(0x2B22D3EE))
                    drawPath(rosePath, color = Color(0xEE22D3EE), style = Stroke(width = 2.6f))
                }
            }

            val stX = cx + (mercX(stationLon) * scale - cMx).toFloat()
            val stY = cy + (mercY(stationLat) * scale - cMy).toFloat()
            if (stX in -30f..(w + 30f) && stY in -30f..(h + 30f)) {
                drawCircle(color = Color(0x4438BDF8), radius = 12f, center = Offset(stX, stY))
                drawCircle(color = Color(0xFF38BDF8), radius = 5f, center = Offset(stX, stY))
            }

            // Live aircraft trails & icons
            for (ac in positioned) {
                val lat = ac.lat ?: continue
                val lon = ac.lon ?: continue
                val isSel = ac.icao == selected?.icao
                val isWatch = ac.typeCode in watchlistModels

                if (ac.trail.size >= 2) {
                    for (i in 1 until ac.trail.size) {
                        val p0 = ac.trail[i - 1]
                        val p1 = ac.trail[i]
                        val x0 = cx + (mercX(p0.lon) * scale - cMx).toFloat()
                        val y0 = cy + (mercY(p0.lat) * scale - cMy).toFloat()
                        val x1 = cx + (mercX(p1.lon) * scale - cMx).toFloat()
                        val y1 = cy + (mercY(p1.lat) * scale - cMy).toFloat()
                        val segColor = if (ac.isEmergency) Color(0xCCEF4444)
                        else altitudeTrailColor(p1.altFt ?: ac.lastAltFt)
                        drawLine(
                            color = segColor,
                            start = Offset(x0, y0),
                            end = Offset(x1, y1),
                            strokeWidth = if (isSel) 4.5f else 3.2f
                        )
                    }
                }

                val px = cx + (mercX(lon) * scale - cMx).toFloat()
                val py = cy + (mercY(lat) * scale - cMy).toFloat()
                if (px !in -40f..(w + 40f) || py !in -40f..(h + 40f)) continue

                val heading = (ac.trackDeg ?: 0).toFloat()
                val planeColor = when {
                    ac.isEmergency -> Color(0xFFFF3B30)
                    isSel -> Color(0xFFFDE047)
                    isWatch -> Color(0xFFFACC15)
                    else -> Color(0xFF00E676)
                }

                if (ac.isEmergency) {
                    drawCircle(
                        color = Color(0x66EF4444),
                        radius = 22f,
                        center = Offset(px, py),
                        style = Stroke(width = 3f)
                    )
                } else if (isWatch) {
                    drawCircle(
                        color = Color(0xAAFBBD23),
                        radius = 19f,
                        center = Offset(px, py),
                        style = Stroke(width = 2.5f)
                    )
                }

                rotate(degrees = heading, pivot = Offset(px, py)) {
                    val arrow = Path().apply {
                        moveTo(px, py - 16f)
                        lineTo(px + 11f, py + 12f)
                        lineTo(px, py + 6f)
                        lineTo(px - 11f, py + 12f)
                        close()
                    }
                    drawPath(arrow, color = planeColor)
                }

                val tag = formatRadarLabel(ac, isWatch, labelMode)
                drawContext.canvas.nativeCanvas.drawText(tag, px + 14f, py + 6f, planeLabelPaint)
                if (showRoutes && ac.hasCurrentRoute) {
                    drawContext.canvas.nativeCanvas.drawText(
                        "${ac.originIata}→${ac.destIata}",
                        px + 14f,
                        py + 31f,
                        routeLabelPaint
                    )
                }
            }
            }
        }

        if (positioned.isEmpty()) {
            Text(
                text = if (liveFeed.isEmpty()) {
                    s("Mapa offline listo · Esperando tramas ADS-B...", "Offline map ready · Waiting for ADS-B frames...")
                } else {
                    s("Recibiendo ${liveFeed.size} avión(es); esperando posición CPR...", "Receiving ${liveFeed.size} aircraft; waiting for CPR position...")
                },
                color = Color(0xFFE2E8F0),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            )
        }

        // Zoom & recenter controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalIconButton(
                onClick = { zoom = (zoom + 0.8f).coerceAtMost(11.5f) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = s("Acercar", "Zoom in"))
            }
            FilledTonalIconButton(
                onClick = { zoom = (zoom - 0.8f).coerceAtLeast(2.0f) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = s("Alejar", "Zoom out"))
            }
            FilledTonalIconButton(
                onClick = {
                    if (selected?.lat != null && selected.lon != null) {
                        centerLat = selected.lat
                        centerLon = selected.lon
                        zoom = 7.5f
                    } else if (positioned.isNotEmpty()) {
                        centerLat = positioned.mapNotNull { it.lat }.average()
                        centerLon = positioned.mapNotNull { it.lon }.average()
                        zoom = 7.0f
                    } else {
                        centerLat = stationLat
                        centerLon = stationLon
                        zoom = 5.6f
                    }
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = s("Centrar", "Center"))
            }
        }
    }
}

@Composable
private fun PolarRadarView(
    liveFeed: List<AircraftRecord>,
    positioned: List<AircraftRecord>,
    selected: AircraftRecord?,
    stationLat: Double,
    stationLon: Double,
    coverageSectorsKm: List<Double>,
    watchlistModels: Set<String>,
    showRoutes: Boolean,
    showCoverage: Boolean,
    labelMode: RadarLabelMode,
    defaultPolarRangeKm: Int = 100,
    defaultPolarCompass: Boolean = true,
    onSelectIcao: (String) -> Unit
) {
    val rangesKm = listOf(25, 50, 100, 200)
    var rangeKm by remember(defaultPolarRangeKm) { mutableIntStateOf(defaultPolarRangeKm) }
    var compassMode by remember(defaultPolarCompass) { mutableStateOf(defaultPolarCompass) }
    val compass = rememberCompassAzimuth(
        enabled = compassMode,
        stationLat = stationLat,
        stationLon = stationLon
    )
    val activeHeadingDeg = if (compassMode && compass.available) compass.azimuthDeg else 0f
    val thetaRad = Math.toRadians(activeHeadingDeg.toDouble())
    val cosT = cos(thetaRad).toFloat()
    val sinT = kotlin.math.sin(thetaRad).toFloat()

    val centerLat = stationLat
    val centerLon = stationLon

    val labelPaint = remember {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val routeLabelPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#34D399")
            textSize = 23f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val ringPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#93C5FD")
            textSize = 26f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val cardinalPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#60A5FA")
            textSize = 27f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val northPaint = remember {
        Paint().apply {
            color = android.graphics.Color.parseColor("#F87171")
            textSize = 29f
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            rangesKm.forEach { r ->
                FilterChip(
                    selected = rangeKm == r,
                    onClick = { rangeKm = r },
                    label = { Text("${r} km") }
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .pointerInput(positioned, rangeKm, centerLat, centerLon, activeHeadingDeg) {
                    detectTapGestures { tap ->
                        val radiusPx = min(size.width, size.height) * 0.45f
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.1)
                        var bestIcao: String? = null
                        var bestDist = 72f
                        for (ac in positioned) {
                            val lat = ac.lat ?: continue
                            val lon = ac.lon ?: continue
                            val dxKm = (lon - centerLon) * 111.32 * cosLat
                            val dyKm = (lat - centerLat) * 110.57
                            val pt = polarProject(dxKm, dyKm, rangeKm, radiusPx, cx, cy, cosT, sinT)
                            val d = hypot(tap.x - pt.x, tap.y - pt.y)
                            if (d < bestDist) {
                                bestDist = d
                                bestIcao = ac.icao
                            }
                        }
                        if (bestIcao != null) onSelectIcao(bestIcao)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
                clipRect {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = min(size.width, size.height) * 0.45f

                for (i in 1..4) {
                    val r = maxR * i / 4f
                    drawCircle(
                        color = if (i == 4) Color(0xFF60A5FA) else Color(0xCC60A5FA),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = if (i == 4) 3.0f else 2.4f)
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        "${rangeKm * i / 4}k",
                        cx + 6f,
                        cy - r + 24f,
                        ringPaint
                    )
                }

                for (deg in listOf(0.0, 45.0, 90.0, 135.0)) {
                    val rad = Math.toRadians(deg - activeHeadingDeg)
                    val sx = (kotlin.math.sin(rad) * maxR).toFloat()
                    val sy = (cos(rad) * maxR).toFloat()
                    val isCardinal = (deg == 0.0 || deg == 90.0)
                    drawLine(
                        color = if (isCardinal) Color(0xFF60A5FA) else Color(0xAA60A5FA),
                        start = Offset(cx - sx, cy + sy),
                        end = Offset(cx + sx, cy - sy),
                        strokeWidth = if (isCardinal) 2.6f else 2.0f
                    )
                }

                val cardinals = listOf("N" to 0.0, "E" to 90.0, "S" to 180.0, "W" to 270.0)
                val labelR = maxR + 22f
                for ((lbl, brgDeg) in cardinals) {
                    val rad = Math.toRadians(brgDeg - activeHeadingDeg)
                    val lx = cx + (kotlin.math.sin(rad) * labelR).toFloat() - 9f
                    val ly = cy - (cos(rad) * labelR).toFloat() + 9f
                    val paint = if (lbl == "N" && activeHeadingDeg != 0f) northPaint else cardinalPaint
                    drawContext.canvas.nativeCanvas.drawText(lbl, lx, ly, paint)
                }

                if (compassMode && compass.available) {
                    val lubber = Path().apply {
                        moveTo(cx, cy - maxR + 2f)
                        lineTo(cx - 8f, cy - maxR + 15f)
                        lineTo(cx + 8f, cy - maxR + 15f)
                        close()
                    }
                    drawPath(lubber, color = Color(0xFFFBBF24))
                }

                drawCircle(color = Color(0xFF60A5FA), radius = 7f, center = Offset(cx, cy))
                drawCircle(color = Color.White, radius = 3.5f, center = Offset(cx, cy))

                if (showCoverage && coverageSectorsKm.any { it > 0.0 }) {
                    val rosePath = Path()
                    for (i in 0 until 36) {
                        val rKm = coverageSectorsKm.getOrElse(i) { 0.0 }.coerceAtLeast(1.0)
                        val brgRad = Math.toRadians(i * 10.0 + 5.0 - activeHeadingDeg)
                        val rPx = (rKm / rangeKm).toFloat() * maxR
                        val rx = cx + (kotlin.math.sin(brgRad) * rPx).toFloat()
                        val ry = cy - (cos(brgRad) * rPx).toFloat()
                        if (i == 0) rosePath.moveTo(rx, ry) else rosePath.lineTo(rx, ry)
                    }
                    rosePath.close()
                    drawPath(rosePath, color = Color(0x3322D3EE))
                    drawPath(rosePath, color = Color(0xFF22D3EE), style = Stroke(width = 3.0f))
                }

                val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.1)
                for (ac in positioned) {
                    val lat = ac.lat ?: continue
                    val lon = ac.lon ?: continue
                    val isSel = ac.icao == selected?.icao
                    val isWatch = ac.typeCode in watchlistModels

                    if (ac.trail.size >= 2) {
                        for (i in 1 until ac.trail.size) {
                            val p0 = ac.trail[i - 1]
                            val p1 = ac.trail[i]
                            val pt0 = polarProject(
                                (p0.lon - centerLon) * 111.32 * cosLat,
                                (p0.lat - centerLat) * 110.57,
                                rangeKm, maxR, cx, cy, cosT, sinT
                            )
                            val pt1 = polarProject(
                                (p1.lon - centerLon) * 111.32 * cosLat,
                                (p1.lat - centerLat) * 110.57,
                                rangeKm, maxR, cx, cy, cosT, sinT
                            )
                            val segColor = if (ac.isEmergency) Color(0xCCEF4444)
                            else altitudeTrailColor(p1.altFt ?: ac.lastAltFt)
                            drawLine(
                                color = segColor,
                                start = pt0,
                                end = pt1,
                                strokeWidth = if (isSel) 4f else 2.8f
                            )
                        }
                    }

                    val dxKm = (lon - centerLon) * 111.32 * cosLat
                    val dyKm = (lat - centerLat) * 110.57
                    val pt = polarProject(dxKm, dyKm, rangeKm, maxR, cx, cy, cosT, sinT)
                    val px = pt.x
                    val py = pt.y
                    val heading = (ac.trackDeg ?: 0).toFloat() - activeHeadingDeg
                    val planeColor = when {
                        ac.isEmergency -> Color(0xFFEF4444)
                        isSel -> Color(0xFFFBBF24)
                        isWatch -> Color(0xFFFDE047)
                        else -> Color(0xFF34D399)
                    }

                    if (ac.isEmergency) {
                        drawCircle(
                            color = Color(0x66EF4444),
                            radius = 20f,
                            center = Offset(px, py),
                            style = Stroke(width = 3f)
                        )
                    } else if (isWatch) {
                        drawCircle(
                            color = Color(0xAAFBBD23),
                            radius = 18f,
                            center = Offset(px, py),
                            style = Stroke(width = 2.5f)
                        )
                    }

                    rotate(degrees = heading, pivot = Offset(px, py)) {
                        val arrow = Path().apply {
                            moveTo(px, py - 15f)
                            lineTo(px + 10f, py + 11f)
                            lineTo(px, py + 5f)
                            lineTo(px - 10f, py + 11f)
                            close()
                        }
                        drawPath(arrow, color = planeColor)
                    }

                    val tag = formatRadarLabel(ac, isWatch, labelMode)
                    drawContext.canvas.nativeCanvas.drawText(tag, px + 14f, py + 6f, labelPaint)
                    if (showRoutes && ac.hasCurrentRoute) {
                        drawContext.canvas.nativeCanvas.drawText(
                            "${ac.originIata}→${ac.destIata}",
                            px + 14f,
                            py + 31f,
                            routeLabelPaint
                        )
                    }
                }
                }
            }

            val compassActive = compassMode && compass.available
            FilterChip(
                selected = compassActive,
                onClick = { compassMode = !compassMode },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Explore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        if (compassActive) {
                            s("Brújula ${activeHeadingDeg.toInt()}°", "Compass ${activeHeadingDeg.toInt()}°")
                        } else {
                            s("Norte fijo", "North-Up")
                        }
                    )
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            )

            if (positioned.isEmpty()) {
                Text(
                    text = if (liveFeed.isEmpty()) {
                        s("Esperando aviones con posición GPS/CPR...", "Waiting for aircraft with GPS/CPR position...")
                    } else {
                        s("Recibiendo ${liveFeed.size} avión(es); esperando trama de posición CPR...", "Receiving ${liveFeed.size} aircraft; waiting for CPR position...")
                    },
                    color = Color(0xFFE2E8F0),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
        }
    }
}

private fun polarProject(
    dxKm: Double,
    dyKm: Double,
    rangeKm: Int,
    maxR: Float,
    cx: Float,
    cy: Float,
    cosT: Float,
    sinT: Float
): Offset {
    val u = (dxKm / rangeKm).toFloat() * maxR
    val v = -(dyKm / rangeKm).toFloat() * maxR
    return Offset(cx + u * cosT + v * sinT, cy - u * sinT + v * cosT)
}

private fun mercX(lon: Double): Double = (lon + 180.0) / 360.0

private fun mercY(lat: Double): Double {
    val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
}

private fun invMercX(x: Double): Double = x * 360.0 - 180.0

private fun invMercY(y: Double): Double {
    val n = PI - 2.0 * PI * y
    return Math.toDegrees(atan(sinh(n)))
}

private fun altitudeTrailColor(altFt: Int?): Color = when {
    altFt == null -> Color(0x9922D3EE)
    altFt < 10000 -> Color(0xCC34D399)
    altFt < 25000 -> Color(0xCC22D3EE)
    altFt < 35000 -> Color(0xCC38BDF8)
    else -> Color(0xCCA78BFA)
}

private fun formatRadarLabel(
    ac: AircraftRecord,
    isWatchlist: Boolean,
    mode: RadarLabelMode
): String {
    val base = ac.callsign.ifEmpty { ac.icao }
    val prefix = buildString {
        if (ac.isEmergency) append("!${ac.emergencyCode} ")
        if (isWatchlist) append("★")
    }
    val vrArrow = ac.verticalRateFpm?.let { vr ->
        when {
            vr >= 200 -> "▲"
            vr <= -200 -> "▼"
            else -> ""
        }
    } ?: ""
    return when (mode) {
        RadarLabelMode.MIN -> "$prefix$base"
        RadarLabelMode.STD -> buildString {
            append(prefix).append(base)
            ac.lastAltFt?.let { append(" ${formatRadarAlt(it)}") }
            if (vrArrow.isNotEmpty()) append(vrArrow)
        }
        RadarLabelMode.FULL -> buildString {
            append(prefix).append(base)
            if (ac.typeCode.isNotEmpty()) append(" [${ac.typeCode}]")
            ac.lastAltFt?.let { append(" ${formatRadarAlt(it)}") }
            ac.groundSpeedKt?.let { append(" ${formatSpeed(it).replace(" ", "")}") }
            ac.verticalRateFpm?.let { vr ->
                if (kotlin.math.abs(vr) >= 200) {
                    append(if (vr > 0) " ▲+${vr}" else " ▼$vr")
                }
            }
        }
    }
}

private fun destLatLon(latDeg: Double, lonDeg: Double, bearingDeg: Double, distKm: Double): Pair<Double, Double> {
    val r = 6371.0
    val d = distKm / r
    val brg = Math.toRadians(bearingDeg)
    val lat1 = Math.toRadians(latDeg)
    val lon1 = Math.toRadians(lonDeg)
    val sinLat2 = kotlin.math.sin(lat1) * cos(d) + cos(lat1) * kotlin.math.sin(d) * cos(brg)
    val lat2 = kotlin.math.asin(sinLat2.coerceIn(-1.0, 1.0))
    val lon2 = lon1 + kotlin.math.atan2(
        kotlin.math.sin(brg) * kotlin.math.sin(d) * cos(lat1),
        cos(d) - kotlin.math.sin(lat1) * kotlin.math.sin(lat2)
    )
    return Math.toDegrees(lat2).coerceIn(-85.0, 85.0) to Math.toDegrees(lon2)
}
