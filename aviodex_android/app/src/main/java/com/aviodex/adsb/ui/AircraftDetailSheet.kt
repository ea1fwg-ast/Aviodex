package com.aviodex.adsb.ui

import android.widget.Toast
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
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aviodex.adsb.data.AvioDexRepository
import com.aviodex.adsb.data.NetworkGate
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

    val hasOwnPhoto = !record.photoPath.isNullOrEmpty() && File(record.photoPath).exists()
    val modelFallbackPhoto = modelPhotoPaths[record.typeCode]?.takeIf { File(it).exists() }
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
                    .height(200.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                AircraftPhotoOrSilhouette(
                    photoPath = displayPhoto,
                    silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                    accentColor = rarityColor,
                    modifier = Modifier.fillMaxSize()
                )
                val creditText = when {
                    hasOwnPhoto && record.photoCredit.isNotEmpty() -> "Foto: ${record.photoCredit}"
                    !hasOwnPhoto && modelFallbackPhoto != null -> "Foto ref. ${record.typeCode}"
                    else -> ""
                }
                if (creditText.isNotEmpty()) {
                    Surface(
                        color = Color(0xAA0B1220),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = creditText,
                            color = Color(0xFFE2E8F0),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (!hasOwnPhoto) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !fetching,
                    onClick = {
                        fetching = true
                        noPhotoFound = false
                        scope.launch(Dispatchers.IO) {
                            try {
                                val repo = AvioDexRepository.getInstance(context)
                                val ok = NetworkGate.runSingleAircraftSync(context, repo, record)
                                if (!ok) noPhotoFound = true
                            } finally {
                                fetching = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        when {
                            fetching -> "Sincronizando foto (1 vez)..."
                            noPhotoFound -> "Sin foto pública para ${record.icao} · Reintentar"
                            else -> "Sincronizar foto (1 vez)"
                        }
                    )
                }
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
                    val file = CollectorCardExporter.shareAircraftCard(
                        context = context,
                        record = record,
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
