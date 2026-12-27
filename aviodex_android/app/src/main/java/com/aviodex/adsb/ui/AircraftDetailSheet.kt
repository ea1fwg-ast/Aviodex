package com.aviodex.adsb.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aviodex.adsb.data.AvioDexRepository
import com.aviodex.adsb.data.NetworkGate
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AircraftDetailSheet(
    record: AircraftRecord,
    modelPhotoPaths: Map<String, String> = emptyMap(),
    spotterRankTitle: String = "Spotter",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var fetching by remember(record.icao) { mutableStateOf(false) }
    var noPhotoFound by remember(record.icao) { mutableStateOf(false) }

    val hasOwnPhoto = !record.photoPath.isNullOrEmpty() && File(record.photoPath).exists() && File(record.photoPath).length() > 1024
    val modelFallbackPhoto = modelPhotoPaths[record.typeCode]?.takeIf { File(it).exists() && File(it).length() > 1024 }
    val displayPhoto = if (hasOwnPhoto) record.photoPath else modelFallbackPhoto

    val spec = remember(record.typeCode, record.modelName, record.manufacturer) {
        AircraftModelCatalog.lookup(record.typeCode)
            ?: if (record.typeCode.isNotEmpty() || record.modelName.isNotEmpty()) {
                AircraftModelCatalog.fallbackSpec(
                    record.typeCode.ifEmpty { "—" },
                    record.modelName,
                    record.manufacturer
                )
            } else null
    }
    val rarity = spec?.rarity ?: Rarity.COMMON
    val rarityColor = Color(rarity.colorHex)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            if (record.isEmergency || record.hadEmergency) {
                Surface(
                    color = Color(0xFFB91C1C),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "EMERGENCIA SQUAWK ${record.emergencyCode.ifEmpty { "7700" }}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                AircraftPhotoOrSilhouette(
                    photoPath = displayPhoto,
                    silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                    accentColor = rarityColor,
                    photoVersion = record.photoUpdatedMs,
                    modifier = Modifier.fillMaxSize()
                )
                val creditText = when {
                    hasOwnPhoto && record.photoCredit.isNotEmpty() -> "Foto: ${record.photoCredit}"
                    hasOwnPhoto -> "Foto exacta · ${record.registration.ifEmpty { record.icao }}"
                    modelFallbackPhoto != null -> "Genérica · ${record.typeCode.ifEmpty { "modelo" }}"
                    else -> ""
                }
                if (creditText.isNotEmpty()) {
                    Surface(
                        color = if (!hasOwnPhoto && modelFallbackPhoto != null) Color(0xCC92400E) else Color(0xBB0B1220),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = creditText,
                            color = Color(0xFFF8FAFC),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                enabled = !fetching,
                onClick = {
                    fetching = true
                    noPhotoFound = false
                    scope.launch(Dispatchers.IO) {
                        try {
                            val repo = AvioDexRepository.getInstance(context)
                            val res = NetworkGate.runSingleAircraftSync(
                                context = context,
                                repository = repo,
                                record = record,
                                forcePhotoRefresh = true
                            )
                            if (!res.photoUpdated) noPhotoFound = true
                            withContext(Dispatchers.Main) {
                                val msg = when {
                                    res.photoUpdated && res.routeUpdated -> "Foto exacta y ruta actualizadas"
                                    res.photoUpdated -> "Foto exacta actualizada"
                                    res.routeUpdated -> "Ruta actualizada (sin foto pública exacta)"
                                    else -> "Sin foto nueva ni ruta disponible ahora"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            fetching = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    when {
                        fetching -> "Actualizando foto y ruta..."
                        hasOwnPhoto -> "Actualizar foto y ruta"
                        noPhotoFound -> "Sin foto pública · Reintentar"
                        else -> "Buscar foto exacta y ruta"
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.callsign.ifEmpty { record.icao },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    val sub = buildString {
                        if (record.registration.isNotEmpty()) append(record.registration).append(" · ")
                        append("ICAO ${record.icao}")
                    }
                    Text(sub, color = Color(0xFF94A3B8), style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (spec != null) RarityBadge(rarity = rarity)
                    AssistChip(onClick = {}, label = { Text(record.country) })
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            val modelLine = spec?.name ?: record.modelName.ifEmpty { "Modelo por identificar" }
            Text(
                text = modelLine,
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFF38BDF8),
                fontWeight = FontWeight.SemiBold
            )
            val mfrOp = listOf(
                record.manufacturer.ifEmpty { spec?.manufacturer ?: "" },
                record.operatorName
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            if (mfrOp.isNotEmpty()) {
                Text(mfrOp, color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodyMedium)
            }

            // Flightradar-style Origin -> Destination Card
            if (record.hasCurrentRoute) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF102238)),
                    border = BorderStroke(1.dp, Color(0xFF1E3A5F))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = record.originIata,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF38BDF8)
                                )
                                Text(
                                    text = record.originCity.ifEmpty { record.originName }.ifEmpty { record.originIcao },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFF8FAFC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (record.originIcao.isNotEmpty()) {
                                    Text(
                                        text = record.originIcao,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Flight,
                                    contentDescription = "Ruta",
                                    tint = Color(0xFFFDE047),
                                    modifier = Modifier
                                        .size(22.dp)
                                        .rotate(90f)
                                )
                                Text(
                                    text = record.routeCallsign.ifEmpty { record.callsign },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFCBD5E1),
                                    textAlign = TextAlign.Center
                                )
                            }
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text(
                                    text = record.destIata,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF34D399)
                                )
                                Text(
                                    text = record.destCity.ifEmpty { record.destName }.ifEmpty { record.destIcao },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFF8FAFC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End
                                )
                                if (record.destIcao.isNotEmpty()) {
                                    Text(
                                        text = record.destIcao,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (record.callsign.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Ruta de ${record.callsign} pendiente · pulsa Actualizar foto y ruta",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                SpecChip("Altitud", record.lastAltFt?.let { "$it ft" } ?: "—", Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SpecChip("Velocidad", record.groundSpeedKt?.let { "$it kt" } ?: "—", Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SpecChip("Rumbo", record.trackDeg?.let { "$it°" } ?: "—", Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                val vrStr = record.verticalRateFpm?.let { vr ->
                    when {
                        vr > 0 -> "▲ +$vr fpm"
                        vr < 0 -> "▼ $vr fpm"
                        else -> "0 fpm"
                    }
                } ?: "—"
                val distStr = record.maxDistanceKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "—"
                SpecChip("Ascenso/Desc", vrStr, Modifier.weight(1.2f))
                Spacer(modifier = Modifier.width(8.dp))
                SpecChip("Alcance máx", distStr, Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SpecChip("Avistado", "${record.seenCount}x", Modifier.weight(0.9f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            val posStr = if (record.lat != null && record.lon != null) {
                String.format(Locale.US, "%.4f, %.4f", record.lat, record.lon)
            } else "Sin posición CPR"
            SpecChip("Posición", posStr, Modifier.fillMaxWidth())

            if (spec != null && spec.cruiseKt > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    SpecChip("Motores", spec.engines, Modifier.weight(1.4f))
                    Spacer(modifier = Modifier.width(8.dp))
                    SpecChip("Alcance", "${spec.rangeKm} km", Modifier.weight(1f))
                    Spacer(modifier = Modifier.width(8.dp))
                    SpecChip("Envergadura", spec.wingspanM, Modifier.weight(1f))
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    val fresh = AvioDexRepository.getInstance(context).getRecord(record.icao) ?: record
                    val file = CollectorCardExporter.shareAircraftCard(
                        context = context,
                        record = fresh,
                        modelPhotoPaths = modelPhotoPaths,
                        spotterRankTitle = spotterRankTitle
                    )
                    if (file == null) {
                        Toast.makeText(context, "No se pudo generar la carta", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Compartir carta AvioDex")
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}
