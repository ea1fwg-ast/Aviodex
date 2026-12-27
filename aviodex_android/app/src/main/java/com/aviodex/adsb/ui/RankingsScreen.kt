package com.aviodex.adsb.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aviodex.adsb.data.AvioDexUiState
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.BadgeCategory
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import com.aviodex.adsb.model.SpotterBadge
import com.aviodex.adsb.model.SpotterProfile
import com.aviodex.adsb.model.SpotterProgression
import java.util.Locale

private enum class RankingCategory(val label: String) {
    DISTANCE("Distancia"),
    ALTITUDE("Altitud"),
    SPEED("Velocidad"),
    ROUTES("Rutas"),
    AIRPORTS("Aeropuertos"),
    COUNTRIES("Países"),
    OPERATORS("Aerolíneas")
}

private enum class BadgeFilter(val label: String) {
    ALL("Todas"),
    UNLOCKED("Conseguidas"),
    LOCKED("Pendientes"),
    FLEET("Flota"),
    MODELS("Modelos"),
    RADAR("Radar"),
    ROUTES_WORLD("Rutas y Mundo"),
    SPECIAL("Especiales")
}

@Composable
fun RankingsScreen(
    state: AvioDexUiState,
    gpsLocating: Boolean = false,
    onUpdateStation: (Double, Double) -> Unit,
    onRequestGpsStation: () -> Unit = {},
    onResetCoverage: () -> Unit = {},
    onSelectAircraft: (AircraftRecord) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0 = Perfil y Medallas, 1 = Hall of Fame y Top 5
    var category by remember { mutableStateOf(RankingCategory.DISTANCE) }
    var showStationDialog by remember { mutableStateOf(false) }

    val profile = remember(
        state.pokedex,
        state.caughtModelTypes,
        state.coverageSectorsKm,
        state.discoveredRoutes,
        state.discoveredAirports
    ) {
        SpotterProgression.compute(
            pokedex = state.pokedex,
            caughtModelTypes = state.caughtModelTypes,
            coverageSectorsKm = state.coverageSectorsKm,
            discoveredRoutes = state.discoveredRoutes,
            discoveredAirports = state.discoveredAirports
        )
    }

    val list = state.pokedex
    val farthest = remember(list) { list.filter { it.maxDistanceKm != null }.maxByOrNull { it.maxDistanceKm ?: 0.0 } }
    val highest = remember(list) { list.filter { it.maxAltFt != null }.maxByOrNull { it.maxAltFt ?: Int.MIN_VALUE } }
    val lowest = remember(list) { list.filter { (it.minAltFt ?: 0) > 0 }.minByOrNull { it.minAltFt ?: Int.MAX_VALUE } }
    val fastest = remember(list) { list.filter { it.maxSpeedKt != null }.maxByOrNull { it.maxSpeedKt ?: 0 } }
    val mostSeen = remember(list) { list.maxByOrNull { it.seenCount } }
    val rarest = remember(list) {
        list.maxByOrNull { AircraftModelCatalog.lookup(it.typeCode)?.rarity?.ordinal ?: -1 }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("Perfil y Medallas (${profile.unlockedBadgeCount}/${profile.badges.size})") }
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("Hall of Fame y Top 5") }
            )
        }

        if (subTab == 0) {
            SpotterProfileSection(
                profile = profile,
                modelsCaught = state.caughtModelTypes.size,
                totalModels = AircraftModelCatalog.models.size,
                aircraftCaught = state.pokedex.size
            )
        } else {
        // Station coordinates + antenna coverage card
        val activeSectors = state.coverageSectorsKm.count { it > 0.0 }
        val maxSectorKm = state.coverageSectorsKm.maxOrNull() ?: 0.0
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF132238)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Mi estación (para distancias)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFCBD5E1)
                        )
                        Text(
                            String.format(Locale.US, "%.4f, %.4f", state.stationLat, state.stationLon),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF7DD3FC)
                        )
                    }
                    OutlinedButton(onClick = { showStationDialog = true }) {
                        Text("Cambiar")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format(Locale.US, "Cobertura antena: %.1f km · %d/36 sectores", maxSectorKm, activeSectors),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF22D3EE)
                    )
                    TextButton(onClick = onResetCoverage) {
                        Text("Reiniciar cobertura")
                    }
                }
            }
        }

        Text(
            "Hall de la Fama",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        // 2x3 Hall of Fame Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecordHighlightCard(
                title = "Más lejano",
                value = farthest?.maxDistanceKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "—",
                record = farthest,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = Color(0xFF38BDF8),
                modifier = Modifier.weight(1f),
                onClick = { farthest?.let(onSelectAircraft) }
            )
            RecordHighlightCard(
                title = "Más alto",
                value = highest?.maxAltFt?.let { "${it} ft" } ?: "—",
                record = highest,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = Color(0xFFA78BFA),
                modifier = Modifier.weight(1f),
                onClick = { highest?.let(onSelectAircraft) }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecordHighlightCard(
                title = "Más bajo",
                value = lowest?.minAltFt?.let { "${it} ft" } ?: "—",
                record = lowest,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = Color(0xFF34D399),
                modifier = Modifier.weight(1f),
                onClick = { lowest?.let(onSelectAircraft) }
            )
            RecordHighlightCard(
                title = "Más rápido",
                value = fastest?.maxSpeedKt?.let { "${it} kt" } ?: "—",
                record = fastest,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = Color(0xFFF59E0B),
                modifier = Modifier.weight(1f),
                onClick = { fastest?.let(onSelectAircraft) }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val rarestSpec = rarest?.let { AircraftModelCatalog.lookup(it.typeCode) }
            RecordHighlightCard(
                title = "Más raro",
                value = rarestSpec?.rarity?.label ?: "—",
                record = rarest,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = rarestSpec?.let { Color(it.rarity.colorHex) } ?: Color(0xFFFB7185),
                modifier = Modifier.weight(1f),
                onClick = { rarest?.let(onSelectAircraft) }
            )
            RecordHighlightCard(
                title = "Más avistado",
                value = mostSeen?.let { "${it.seenCount}x" } ?: "—",
                record = mostSeen,
                modelPhotoPaths = state.modelPhotoPaths,
                accent = Color(0xFF22D3EE),
                modifier = Modifier.weight(1f),
                onClick = { mostSeen?.let(onSelectAircraft) }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Top 5 Rankings",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RankingCategory.entries.forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat.label) }
                )
            }
        }

        when (category) {
            RankingCategory.DISTANCE -> {
                val top = list.filter { it.maxDistanceKm != null }
                    .sortedByDescending { it.maxDistanceKm ?: 0.0 }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Aún no hay aviones con posición CPR")
                top.forEachIndexed { idx, ac ->
                    RankAircraftRow(
                        rank = idx + 1,
                        record = ac,
                        metric = String.format(Locale.US, "%.1f km", ac.maxDistanceKm ?: 0.0),
                        modelPhotoPaths = state.modelPhotoPaths,
                        onClick = { onSelectAircraft(ac) }
                    )
                }
            }
            RankingCategory.ALTITUDE -> {
                val top = list.filter { it.maxAltFt != null }
                    .sortedByDescending { it.maxAltFt ?: 0 }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Aún no hay datos de altitud")
                top.forEachIndexed { idx, ac ->
                    RankAircraftRow(
                        rank = idx + 1,
                        record = ac,
                        metric = "${ac.maxAltFt ?: 0} ft",
                        modelPhotoPaths = state.modelPhotoPaths,
                        onClick = { onSelectAircraft(ac) }
                    )
                }
            }
            RankingCategory.SPEED -> {
                val top = list.filter { it.maxSpeedKt != null }
                    .sortedByDescending { it.maxSpeedKt ?: 0 }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Aún no hay datos de velocidad (TC19)")
                top.forEachIndexed { idx, ac ->
                    RankAircraftRow(
                        rank = idx + 1,
                        record = ac,
                        metric = "${ac.maxSpeedKt ?: 0} kt",
                        modelPhotoPaths = state.modelPhotoPaths,
                        onClick = { onSelectAircraft(ac) }
                    )
                }
            }
            RankingCategory.ROUTES -> {
                val top = state.routeCounts.entries
                    .sortedByDescending { it.value }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Aún no hay rutas descubiertas")
                top.forEachIndexed { idx, (route, count) ->
                    RankStatRow(rank = idx + 1, title = route, value = "${count}x")
                }
            }
            RankingCategory.AIRPORTS -> {
                val top = state.discoveredAirports.entries
                    .sortedByDescending { it.value }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Aún no hay aeropuertos registrados")
                top.forEachIndexed { idx, (iata, count) ->
                    val name = state.airportNames[iata]?.let { " · $it" } ?: ""
                    RankStatRow(rank = idx + 1, title = "$iata$name", value = "${count}x")
                }
            }
            RankingCategory.COUNTRIES -> {
                val top = list.filter { it.country != "--" }
                    .groupingBy { it.country }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Sin países registrados aún")
                top.forEachIndexed { idx, (cc, count) ->
                    RankStatRow(rank = idx + 1, title = "País $cc", value = "$count avión(es)")
                }
            }
            RankingCategory.OPERATORS -> {
                val top = list.filter { it.operatorName.isNotEmpty() }
                    .groupingBy { it.operatorName }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(5)
                if (top.isEmpty()) EmptyRankText("Sincroniza para identificar aerolíneas")
                top.forEachIndexed { idx, (op, count) ->
                    RankStatRow(rank = idx + 1, title = op, value = "$count avión(es)")
                }
            }
        }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showStationDialog) {
        StationEditDialog(
            initialLat = state.stationLat,
            initialLon = state.stationLon,
            gpsLocating = gpsLocating,
            onRequestGps = {
                showStationDialog = false
                onRequestGpsStation()
            },
            onDismiss = { showStationDialog = false },
            onSave = { lat, lon ->
                onUpdateStation(lat, lon)
                showStationDialog = false
            }
        )
    }
}

@Composable
private fun RecordHighlightCard(
    title: String,
    value: String,
    record: AircraftRecord?,
    modelPhotoPaths: Map<String, String>,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val spec = record?.let { AircraftModelCatalog.lookup(it.typeCode) }
    val photo = record?.photoPath ?: record?.typeCode?.let { modelPhotoPaths[it] }
    Card(
        modifier = modifier.clickable(enabled = record != null, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16243A))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = Color(0xFF94A3B8))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (record != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AircraftPhotoOrSilhouette(
                        photoPath = photo,
                        silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                        accentColor = accent,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = record.callsign.ifEmpty { record.icao },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = spec?.typeCode ?: record.registration.ifEmpty { record.icao },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8),
                            maxLines = 1
                        )
                    }
                }
            } else {
                Text("Sin datos aún", style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
            }
        }
    }
}

@Composable
private fun RankAircraftRow(
    rank: Int,
    record: AircraftRecord,
    metric: String,
    modelPhotoPaths: Map<String, String>,
    onClick: () -> Unit
) {
    val spec = AircraftModelCatalog.lookup(record.typeCode)
    val photo = record.photoPath ?: modelPhotoPaths[record.typeCode]
    val badgeColor = when (rank) {
        1 -> Color(0xFFFBBF24)
        2 -> Color(0xFFCBD5E1)
        3 -> Color(0xFFD97706)
        else -> Color(0xFF64748B)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16243A))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = badgeColor.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "#$rank",
                    color = badgeColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            AircraftPhotoOrSilhouette(
                photoPath = photo,
                silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                accentColor = badgeColor,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.callsign.ifEmpty { record.icao },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = listOf(
                    spec?.name ?: record.modelName.ifEmpty { record.typeCode },
                    record.registration.ifEmpty { record.icao }
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = metric,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF38BDF8)
            )
        }
    }
}

@Composable
private fun RankStatRow(rank: Int, title: String, value: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16243A))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("#$rank  $title", fontWeight = FontWeight.SemiBold)
            Text(value, color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EmptyRankText(msg: String) {
    Text(msg, color = Color(0xFF94A3B8), style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun StationSetupDialog(
    gpsLocating: Boolean,
    onRequestGps: () -> Unit,
    onSaveManual: (Double, Double) -> Unit,
    onDismiss: () -> Unit
) {
    var latText by remember { mutableStateOf("") }
    var lonText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ubicación de tu estación") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "AvioDex usa la ubicación de tu antena para calcular distancias (km), cobertura 360° y centrar el radar. Todo queda guardado solo en tu móvil.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    enabled = !gpsLocating,
                    onClick = onRequestGps,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (gpsLocating) "Obteniendo GPS..." else "Usar GPS del dispositivo")
                }
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it.take(12) },
                    label = { Text("Latitud manual (ej. 43.3619)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it.take(12) },
                    label = { Text("Longitud manual (ej. -5.8494)") },
                    singleLine = true
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lat = latText.trim().replace(',', '.').toDoubleOrNull()
                val lon = lonText.trim().replace(',', '.').toDoubleOrNull()
                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    errorMsg = "Introduce coordenadas válidas o pulsa Usar GPS"
                } else {
                    onSaveManual(lat, lon)
                }
            }) {
                Text("Guardar coordenadas")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Más tarde") }
        }
    )
}

@Composable
private fun StationEditDialog(
    initialLat: Double,
    initialLon: Double,
    gpsLocating: Boolean,
    onRequestGps: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Double, Double) -> Unit
) {
    var latText by remember { mutableStateOf(String.format(Locale.US, "%.4f", initialLat)) }
    var lonText by remember { mutableStateOf(String.format(Locale.US, "%.4f", initialLon)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialLat, initialLon) {
        latText = String.format(Locale.US, "%.4f", initialLat)
        lonText = String.format(Locale.US, "%.4f", initialLon)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Coordenadas de mi estación") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Puedes obtener tu ubicación actual mediante GPS o introducir las coordenadas manualmente.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    enabled = !gpsLocating,
                    onClick = onRequestGps,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (gpsLocating) "Obteniendo GPS..." else "Usar GPS del dispositivo")
                }
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it.take(12) },
                    label = { Text("Latitud (-90 a 90)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it.take(12) },
                    label = { Text("Longitud (-180 a 180)") },
                    singleLine = true
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lat = latText.trim().replace(',', '.').toDoubleOrNull()
                val lon = lonText.trim().replace(',', '.').toDoubleOrNull()
                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    errorMsg = "Introduce coordenadas válidas"
                } else {
                    onSave(lat, lon)
                }
            }) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun SpotterProfileSection(
    profile: SpotterProfile,
    modelsCaught: Int,
    totalModels: Int,
    aircraftCaught: Int
) {
    val nextXp = profile.rank.nextLevelXp
    val frac = if (nextXp != null) {
        (profile.xpInLevel.toFloat() / profile.xpNeededForNext.toFloat()).coerceIn(0f, 1f)
    } else 1f

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF132238)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Nivel ${profile.rank.level}/${profile.maxLevel} · ${profile.rank.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFBBF24)
                    )
                    Text(
                        text = "${profile.xp} XP totales",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                }
                Surface(
                    color = Color(0x2238BDF8),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${profile.unlockedBadgeCount}/${profile.badges.size} medallas",
                        color = Color(0xFF38BDF8),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = Color(0xFFFBBF24),
                trackColor = Color(0xFF1E293B)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (nextXp != null) "Siguiente nivel: ${profile.xp}/${nextXp} XP" else "Rango máximo alcanzado",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8)
                )
                Text(
                    text = "$modelsCaught/$totalModels mod · $aircraftCaught av",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF34D399)
                )
            }
        }
    }

    var badgeFilter by remember { mutableStateOf(BadgeFilter.ALL) }
    val filteredBadges = remember(profile.badges, badgeFilter) {
        profile.badges.filter { b ->
            when (badgeFilter) {
                BadgeFilter.ALL -> true
                BadgeFilter.UNLOCKED -> b.unlocked
                BadgeFilter.LOCKED -> !b.unlocked
                BadgeFilter.FLEET -> b.category == BadgeCategory.FLEET
                BadgeFilter.MODELS -> b.category == BadgeCategory.MODELS
                BadgeFilter.RADAR -> b.category == BadgeCategory.RADAR
                BadgeFilter.ROUTES_WORLD -> b.category == BadgeCategory.ROUTES_WORLD
                BadgeFilter.SPECIAL -> b.category == BadgeCategory.SPECIAL
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Medallas y Logros",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            "${filteredBadges.size} mostradas",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BadgeFilter.entries.forEach { f ->
            FilterChip(
                selected = badgeFilter == f,
                onClick = { badgeFilter = f },
                label = { Text(f.label) }
            )
        }
    }

    if (filteredBadges.isEmpty()) {
        EmptyRankText("Sin medallas en este filtro")
    } else {
        filteredBadges.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { badge ->
                    SpotterBadgeCard(badge = badge, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SpotterBadgeCard(badge: SpotterBadge, modifier: Modifier = Modifier) {
    val accent = Color(badge.accentHex)
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = if (badge.unlocked) Color(0xFF16243A) else Color(0xFF0F172A)
        ),
        border = if (badge.unlocked) BorderStroke(1.dp, accent.copy(alpha = 0.7f)) else null
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (badge.unlocked) Icons.Default.CheckCircle else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (badge.unlocked) accent else Color(0xFF475569),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = badge.progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (badge.unlocked) accent else Color(0xFF64748B),
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = badge.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (badge.unlocked) Color.White else Color(0xFF94A3B8),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = badge.description,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFCBD5E1),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "+${badge.xpReward} XP · ${badge.category.label}",
                style = MaterialTheme.typography.labelSmall,
                color = if (badge.unlocked) accent else Color(0xFF94A3B8)
            )
            LinearProgressIndicator(
                progress = { badge.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (badge.unlocked) accent else Color(0xFF334155),
                trackColor = Color(0xFF1E293B)
            )
        }
    }
}
