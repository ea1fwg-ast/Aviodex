package com.aviodex.adsb.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.aviodex.adsb.model.AircraftModelSpec
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity

private enum class ModelFilter(val labelEs: String, val labelEn: String) {
    ALL("Todos", "All"),
    WATCHLIST("★ Watchlist", "★ Watchlist"),
    CAUGHT("Cazados", "Caught"),
    MISSING("Faltantes", "Missing"),
    COMMON("Común", "Common"),
    UNCOMMON("Poco común", "Uncommon"),
    RARE("Raro", "Rare"),
    EPIC("Épico", "Epic"),
    LEGENDARY("Legendario", "Legendary");

    fun labelFor(lang: AppLanguage): String = if (lang == AppLanguage.EN) labelEn else labelEs
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPokedexScreen(
    state: AvioDexUiState,
    spotterRankTitle: String = "Spotter",
    onToggleWatchlist: (String) -> Unit = {},
    onSelectAircraft: (AircraftRecord) -> Unit
) {
    var filter by remember { mutableStateOf(ModelFilter.ALL) }
    var selectedSpec by remember { mutableStateOf<AircraftModelSpec?>(null) }

    val totalCatalog = AircraftModelCatalog.models.size
    val caughtInCatalog = AircraftModelCatalog.models.count { (state.caughtModelTypes[it.typeCode] ?: 0) > 0 }
    val progress = if (totalCatalog > 0) caughtInCatalog.toFloat() / totalCatalog else 0f

    val filteredModels = remember(filter, state.caughtModelTypes, state.watchlistModels) {
        AircraftModelCatalog.models.filter { spec ->
            val count = state.caughtModelTypes[spec.typeCode] ?: 0
            when (filter) {
                ModelFilter.ALL -> true
                ModelFilter.WATCHLIST -> spec.typeCode in state.watchlistModels
                ModelFilter.CAUGHT -> count > 0
                ModelFilter.MISSING -> count == 0
                ModelFilter.COMMON -> spec.rarity == Rarity.COMMON
                ModelFilter.UNCOMMON -> spec.rarity == Rarity.UNCOMMON
                ModelFilter.RARE -> spec.rarity == Rarity.RARE
                ModelFilter.EPIC -> spec.rarity == Rarity.EPIC
                ModelFilter.LEGENDARY -> spec.rarity == Rarity.LEGENDARY
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF132238))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("Colección de Modelos", "Model Collection"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$caughtInCatalog / $totalCatalog",
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = Color(0xFF38BDF8),
                    trackColor = Color(0xFF1E293B)
                )
            }
        }

        val lang = LocalAppLang.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ModelFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.labelFor(lang)) }
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filteredModels, key = { it.typeCode }) { spec ->
                val count = state.caughtModelTypes[spec.typeCode] ?: 0
                val isCaught = count > 0
                val isWatched = spec.typeCode in state.watchlistModels
                val photoPath = state.modelPhotoPaths[spec.typeCode]
                ModelGridCard(
                    spec = spec,
                    caughtCount = count,
                    photoPath = photoPath,
                    isCaught = isCaught,
                    isWatched = isWatched,
                    onToggleWatchlist = { onToggleWatchlist(spec.typeCode) },
                    onClick = { selectedSpec = spec }
                )
            }
        }
    }

    val activeSpec = selectedSpec
    if (activeSpec != null) {
        val caughtAircraft = state.pokedex.filter {
            it.typeCode.equals(activeSpec.typeCode, ignoreCase = true)
        }
        val modelPhoto = state.modelPhotoPaths[activeSpec.typeCode]
            ?: caughtAircraft.firstNotNullOfOrNull { it.photoPath }
        val modelSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedSpec = null },
            sheetState = modelSheetState
        ) {
            ModelDetailSheetContent(
                spec = activeSpec,
                photoPath = modelPhoto,
                caughtAircraft = caughtAircraft,
                isWatched = activeSpec.typeCode in state.watchlistModels,
                spotterRankTitle = spotterRankTitle,
                onToggleWatchlist = { onToggleWatchlist(activeSpec.typeCode) },
                onSelectAircraft = { ac ->
                    selectedSpec = null
                    onSelectAircraft(ac)
                }
            )
        }
    }
}

@Composable
private fun ModelGridCard(
    spec: AircraftModelSpec,
    caughtCount: Int,
    photoPath: String?,
    isCaught: Boolean,
    isWatched: Boolean,
    onToggleWatchlist: () -> Unit,
    onClick: () -> Unit
) {
    val rarityColor = Color(spec.rarity.colorHex)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isCaught) Color(0xFF16243A) else Color(0xFF0F172A)
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            ) {
                AircraftPhotoOrSilhouette(
                    photoPath = photoPath,
                    silhouette = spec.silhouette,
                    accentColor = rarityColor,
                    locked = !isCaught,
                    modifier = Modifier.fillMaxSize()
                )
                RarityBadge(
                    rarity = spec.rarity,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
                IconButton(
                    onClick = onToggleWatchlist,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp)
                        .size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isWatched) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Watchlist",
                        tint = if (isWatched) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (isCaught) {
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = "${caughtCount}x",
                            color = Color(0xFF34D399),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = if (isCaught) spec.name else "${spec.typeCode} · ???",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isCaught) Color.White else Color(0xFFCBD5E1)
                )
                Text(
                    text = "${spec.manufacturer} · ${spec.typeCode}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE2E8F0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ModelDetailSheetContent(
    spec: AircraftModelSpec,
    photoPath: String?,
    caughtAircraft: List<AircraftRecord>,
    isWatched: Boolean,
    spotterRankTitle: String,
    onToggleWatchlist: () -> Unit,
    onSelectAircraft: (AircraftRecord) -> Unit
) {
    val lang = LocalAppLang.current
    val context = LocalContext.current
    val isCaught = caughtAircraft.isNotEmpty()
    val rarityColor = Color(spec.rarity.colorHex)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        AircraftPhotoOrSilhouette(
            photoPath = photoPath,
            silhouette = spec.silhouette,
            accentColor = rarityColor,
            locked = !isCaught,
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(12.dp))
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${spec.manufacturer} · ${s("Código ICAO", "ICAO Code")} ${spec.typeCode}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF94A3B8)
                )
            }
            RarityBadge(rarity = spec.rarity)
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SpecChip(s("Motores", "Engines"), spec.engines, Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            val units = LocalUnitSystem.current
            SpecChip(s("Crucero", "Cruise"), if (spec.cruiseKt > 0) formatSpeed(spec.cruiseKt, units) else "—", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SpecChip(s("Autonomía", "Flight range"), if (spec.rangeKm > 0) "${spec.rangeKm} km" else "—", Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            SpecChip(s("Envergadura", "Wingspan"), spec.wingspanM, Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            SpecChip(s("Capacidad", "Capacity"), spec.paxFor(lang), Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onToggleWatchlist,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isWatched) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = if (isWatched) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isWatched) s("En Watchlist", "On Watchlist") else "Watchlist")
            }
            Button(
                onClick = {
                    val file = CollectorCardExporter.shareModelCard(
                        context = context,
                        spec = spec,
                        photoPath = photoPath,
                        caughtCount = caughtAircraft.size,
                        spotterRankTitle = spotterRankTitle
                    )
                    if (file == null) {
                        Toast.makeText(context, tr("No se pudo generar la carta", "Could not generate card"), Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(s("Compartir carta", "Share card"))
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        if (caughtAircraft.isEmpty()) {
            Text(
                text = s(
                    "Aún no has capturado ningún ${spec.typeCode}. ¡Te avisaremos cuando pase uno cerca!",
                    "You haven't caught a ${spec.typeCode} yet. We'll alert you when one flies nearby!"
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF94A3B8)
            )
        } else {
            Text(
                text = "${s("Capturados", "Caught")} (${caughtAircraft.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            caughtAircraft.take(5).forEach { ac ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable { onSelectAircraft(ac) },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${ac.callsign.ifEmpty { ac.icao }} (${ac.registration.ifEmpty { ac.icao }})",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = ac.operatorName.ifEmpty { "${s("Visto", "Seen")} ${ac.seenCount}x" },
                            color = Color(0xFF94A3B8),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
fun SpecChip(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
            Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
