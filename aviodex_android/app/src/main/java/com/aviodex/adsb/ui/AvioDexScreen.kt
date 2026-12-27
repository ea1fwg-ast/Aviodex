package com.aviodex.adsb.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.platform.LocalContext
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
import com.aviodex.adsb.data.BleConnectionState
import com.aviodex.adsb.data.NetworkStatus
import com.aviodex.adsb.data.SyncPhase
import com.aviodex.adsb.data.UpdateDownloadState
import com.aviodex.adsb.data.UpdateInfo
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import com.aviodex.adsb.model.SpotterProgression
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvioDexScreen(
    state: AvioDexUiState,
    networkStatus: NetworkStatus,
    gpsLocating: Boolean = false,
    onManualSync: () -> Unit,
    onUpdateStation: (Double, Double) -> Unit,
    onRequestGpsStation: () -> Unit = {},
    onDismissStationSetup: () -> Unit = {},
    onCycleLiveTimeout: () -> Unit = {},
    onPruneStaleLive: () -> Unit = {},
    onToggleWatchlist: (String) -> Unit = {},
    onResetCoverage: () -> Unit = {},
    onToggleLiveNetwork: () -> Unit = {},
    onToggleLanguage: () -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit = {},
    onStartAutoUpdate: (UpdateInfo) -> Unit = {},
    onInstallDownloadedUpdate: (File) -> Unit = {},
    onRequestPermissions: () -> Unit
) {
    val lang = LocalAppLang.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var pokedexSubMode by remember { mutableIntStateOf(0) } // 0 = Modelos, 1 = Aviones
    var searchQuery by remember { mutableStateOf("") }
    var inspectedIcao by remember { mutableStateOf<String?>(null) }
    var dismissedUpdateVersion by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val spotterProfile = remember(
        state.pokedex,
        state.caughtModelTypes,
        state.coverageSectorsKm,
        state.discoveredRoutes,
        state.discoveredAirports,
        state.language
    ) {
        SpotterProgression.compute(
            pokedex = state.pokedex,
            caughtModelTypes = state.caughtModelTypes,
            coverageSectorsKm = state.coverageSectorsKm,
            discoveredRoutes = state.discoveredRoutes,
            discoveredAirports = state.discoveredAirports,
            lang = state.language
        )
    }

    val inspectedRecord = inspectedIcao?.let { icao ->
        state.pokedex.find { it.icao == icao } ?: state.liveFeed.find { it.icao == icao }
    }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5_000L)
            onPruneStaleLive()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AvioDex ADS-B", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val bat = state.batteryPct?.let { " · Bat $it%" } ?: ""
                        val modelsCount = state.caughtModelTypes.size
                        Text(
                            "${statusLabel(state.connectionState, lang)}$bat · ${state.pokedex.size} ${s("av", "ac")} · $modelsCount mod",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    Surface(
                        color = Color(0xFF162235),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clickable { onToggleLanguage() }
                    ) {
                        Text(
                            text = state.language.shortLabel,
                            color = Color(0xFFE2E8F0),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                    val isSyncing = networkStatus.phase == SyncPhase.SYNCING
                    val liveMode = state.liveNetworkEnabled
                    Surface(
                        color = when {
                            isSyncing || liveMode -> Color(0x3338BDF8)
                            else -> Color(0x2234D399)
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { onToggleLiveNetwork() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when {
                                    isSyncing -> Icons.Default.Sync
                                    liveMode -> Icons.Default.Public
                                    else -> Icons.Default.Lock
                                },
                                contentDescription = if (liveMode) s("Cambiar a Offline", "Switch to Offline") else s("Cambiar a En vivo", "Switch to Live"),
                                tint = if (isSyncing || liveMode) Color(0xFF38BDF8) else Color(0xFF34D399),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when (val dl = networkStatus.updateDownloadState) {
                                    is UpdateDownloadState.Downloading ->
                                        if (dl.progressPct >= 0) "OTA ${dl.progressPct}%" else "OTA..."
                                    is UpdateDownloadState.Verifying -> s("Verificando", "Verifying")
                                    else -> when {
                                        isSyncing && networkStatus.activeLiveLabel.isNotEmpty() ->
                                            networkStatus.activeLiveLabel.take(8)
                                        isSyncing ->
                                            "Sync ${networkStatus.syncedCount}/${networkStatus.totalPending}"
                                        liveMode -> s("En vivo", "Live")
                                        else -> "Offline"
                                    }
                                },
                                color = if (isSyncing || liveMode) Color(0xFF38BDF8) else Color(0xFF34D399),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    IconButton(
                        enabled = !isSyncing,
                        onClick = onManualSync
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = s("Sincronizar 1 vez", "One-shot sync"))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.connectionState == BleConnectionState.MISSING_PERMISSION) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            s("Faltan permisos BLE o notificaciones", "Missing BLE or notification permissions"),
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = onRequestPermissions) {
                            Text(s("Conceder", "Grant"))
                        }
                    }
                }
            }

            val update = networkStatus.availableUpdate
            val dlState = networkStatus.updateDownloadState
            if (update != null && dismissedUpdateVersion != update.latestVersion) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F2942)),
                    border = BorderStroke(1.dp, Color(0xFF38BDF8))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (dlState) {
                                    is UpdateDownloadState.Idle ->
                                        s("Nueva versión v${update.latestVersion} disponible", "New version v${update.latestVersion} available")
                                    is UpdateDownloadState.Downloading ->
                                        if (dlState.progressPct >= 0) {
                                            s("Descargando v${update.latestVersion}... ${dlState.progressPct}%", "Downloading v${update.latestVersion}... ${dlState.progressPct}%")
                                        } else {
                                            s("Descargando v${update.latestVersion}...", "Downloading v${update.latestVersion}...")
                                        }
                                    is UpdateDownloadState.Verifying ->
                                        s("Verificando SHA-256 y firma digital...", "Verifying SHA-256 & signature...")
                                    is UpdateDownloadState.ReadyToInstall ->
                                        if (dlState.needsUnknownSourcesPermission) {
                                            s("Permite instalar apps desde AvioDex y pulsa Instalar", "Allow app installs from AvioDex and tap Install")
                                        } else {
                                            s("v${update.latestVersion} verificada (SHA-256 OK)", "v${update.latestVersion} verified (SHA-256 OK)")
                                        }
                                    is UpdateDownloadState.Error ->
                                        "Error: ${dlState.message}"
                                },
                                color = if (dlState is UpdateDownloadState.Error) Color(0xFFFCA5A5) else Color(0xFFF8FAFC),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            when (dlState) {
                                is UpdateDownloadState.Idle -> {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    if (update.apkDownloadUrl.isNotEmpty()) {
                                        Button(
                                            onClick = { onStartAutoUpdate(update) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF38BDF8),
                                                contentColor = Color(0xFF020617)
                                            )
                                        ) {
                                            Text(s("Actualizar", "Update"), fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                    } else {
                                        TextButton(onClick = {
                                            if (update.releaseUrl.startsWith("https://github.com/ea1fwg-ast/Aviodex/releases/")) {
                                                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))
                                                context.startActivity(viewIntent)
                                            }
                                        }) {
                                            Text(s("Ver Release", "View Release"))
                                        }
                                    }
                                    IconButton(
                                        onClick = { dismissedUpdateVersion = update.latestVersion },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = s("Cerrar", "Close"), modifier = Modifier.size(16.dp))
                                    }
                                }
                                is UpdateDownloadState.Downloading, is UpdateDownloadState.Verifying -> {
                                    // Keep active transfer visible without dismiss button
                                }
                                is UpdateDownloadState.ReadyToInstall -> {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onInstallDownloadedUpdate(dlState.apkFile) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF34D399),
                                            contentColor = Color(0xFF020617)
                                        )
                                    ) {
                                        Text(s("Instalar", "Install"), fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    IconButton(
                                        onClick = { dismissedUpdateVersion = update.latestVersion },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = s("Cerrar", "Close"), modifier = Modifier.size(16.dp))
                                    }
                                }
                                is UpdateDownloadState.Error -> {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onStartAutoUpdate(update) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF38BDF8),
                                            contentColor = Color(0xFF020617)
                                        )
                                    ) {
                                        Text(s("Reintentar", "Retry"), fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    IconButton(
                                        onClick = { dismissedUpdateVersion = update.latestVersion },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = s("Cerrar", "Close"), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        if (dlState is UpdateDownloadState.Downloading) {
                            Spacer(modifier = Modifier.height(6.dp))
                            if (dlState.progressPct in 0..100) {
                                LinearProgressIndicator(
                                    progress = { dlState.progressPct / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFF38BDF8),
                                    trackColor = Color(0xFF1E3A5F)
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFF38BDF8),
                                    trackColor = Color(0xFF1E3A5F)
                                )
                            }
                        } else if (dlState is UpdateDownloadState.Verifying) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFF34D399),
                                trackColor = Color(0xFF1E3A5F)
                            )
                        }
                    }
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Radar", maxLines = 1) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("${s("Vivo", "Live")} (${state.liveFeed.size})", maxLines = 1) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Pokédex", maxLines = 1) }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text(s("Récords", "Records"), maxLines = 1) }
                )
            }

            when (selectedTab) {
                0 -> RadarScreen(
                    liveFeed = state.liveFeed,
                    stationLat = state.stationLat,
                    stationLon = state.stationLon,
                    coverageSectorsKm = state.coverageSectorsKm,
                    watchlistModels = state.watchlistModels,
                    modelPhotoPaths = state.modelPhotoPaths,
                    onOpenAircraft = { inspectedIcao = it.icao }
                )
                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s(
                                    "En vivo · desaparecen tras ${state.liveTimeoutSec}s sin tramas",
                                    "Live · expire after ${state.liveTimeoutSec}s without frames"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE2E8F0)
                            )
                            FilterChip(
                                selected = true,
                                onClick = onCycleLiveTimeout,
                                label = { Text("${state.liveTimeoutSec}s") }
                            )
                        }
                        if (state.liveFeed.isEmpty()) {
                            EmptyCenterText(s("Esperando tramas ADS-B desde la Heltec V3...", "Waiting for ADS-B frames from Heltec V3..."))
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item { Spacer(modifier = Modifier.height(4.dp)) }
                                items(state.liveFeed, key = { it.icao }) { record ->
                                    AircraftCard(
                                        record = record,
                                        modelPhotoPaths = state.modelPhotoPaths,
                                        isWatchlist = record.typeCode in state.watchlistModels,
                                        onClick = { inspectedIcao = record.icao }
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(12.dp)) }
                            }
                        }
                    }
                }
                2 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            FilterChip(
                                selected = pokedexSubMode == 0,
                                onClick = { pokedexSubMode = 0 },
                                label = { Text("${s("Modelos", "Models")} (${state.caughtModelTypes.size}/${AircraftModelCatalog.models.size})") }
                            )
                            FilterChip(
                                selected = pokedexSubMode == 1,
                                onClick = { pokedexSubMode = 1 },
                                label = { Text("${s("Aviones", "Aircraft")} (${state.pokedex.size})") }
                            )
                        }
                        if (pokedexSubMode == 0) {
                            ModelPokedexScreen(
                                state = state,
                                spotterRankTitle = spotterProfile.rank.title,
                                onToggleWatchlist = onToggleWatchlist,
                                onSelectAircraft = { inspectedIcao = it.icao }
                            )
                        } else {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it.take(16) },
                                label = { Text(s("Buscar ICAO, indicativo, modelo o matrícula", "Search ICAO, callsign, model or reg")) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                            val q = searchQuery.trim().uppercase()
                            val filtered = if (q.isEmpty()) state.pokedex else state.pokedex.filter {
                                it.icao.contains(q) ||
                                    it.callsign.contains(q) ||
                                    it.country.contains(q) ||
                                    it.typeCode.contains(q) ||
                                    it.modelName.uppercase().contains(q) ||
                                    it.registration.contains(q)
                            }
                            if (filtered.isEmpty()) {
                                EmptyCenterText(s("Tu AvioDex aún está vacío. ¡Sal a cazar aviones!", "Your AvioDex is empty. Go spot some aircraft!"))
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item { Spacer(modifier = Modifier.height(4.dp)) }
                                    items(filtered, key = { it.icao }) { record ->
                                        AircraftCard(
                                            record = record,
                                            modelPhotoPaths = state.modelPhotoPaths,
                                            isWatchlist = record.typeCode in state.watchlistModels,
                                            onClick = { inspectedIcao = record.icao }
                                        )
                                    }
                                    item { Spacer(modifier = Modifier.height(12.dp)) }
                                }
                            }
                        }
                    }
                }
                3 -> RankingsScreen(
                    state = state,
                    gpsLocating = gpsLocating,
                    onUpdateStation = onUpdateStation,
                    onRequestGpsStation = onRequestGpsStation,
                    onResetCoverage = onResetCoverage,
                    onSelectLanguage = onSelectLanguage,
                    onSelectAircraft = { inspectedIcao = it.icao }
                )
            }
        }
    }

    if (!state.stationConfigured) {
        StationSetupDialog(
            gpsLocating = gpsLocating,
            onRequestGps = onRequestGpsStation,
            onSaveManual = onUpdateStation,
            onDismiss = onDismissStationSetup
        )
    }

    if (inspectedRecord != null) {
        AircraftDetailSheet(
            record = inspectedRecord,
            modelPhotoPaths = state.modelPhotoPaths,
            spotterRankTitle = spotterProfile.rank.title,
            onDismiss = { inspectedIcao = null }
        )
    }
}

@Composable
private fun EmptyCenterText(text: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AircraftCard(
    record: AircraftRecord,
    modelPhotoPaths: Map<String, String>,
    isWatchlist: Boolean = false,
    onClick: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val spec = remember(record.typeCode) { AircraftModelCatalog.lookup(record.typeCode) }
    val rarity = spec?.rarity ?: Rarity.COMMON
    val rarityColor = Color(rarity.colorHex)
    val ownPhoto = record.photoPath?.takeIf { java.io.File(it).exists() && java.io.File(it).length() > 1024 }
    val thumb = ownPhoto ?: modelPhotoPaths[record.typeCode]?.takeIf { java.io.File(it).exists() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                AircraftPhotoOrSilhouette(
                    photoPath = thumb,
                    silhouette = spec?.silhouette ?: SilhouetteType.NARROWBODY,
                    accentColor = rarityColor,
                    photoVersion = record.photoUpdatedMs,
                    modifier = Modifier.fillMaxSize()
                )
                if (ownPhoto == null && thumb != null) {
                    Surface(
                        color = Color(0xCC92400E),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        Text(
                            text = s("Genérica", "Generic"),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            if (isWatchlist) append("★ ")
                            append(record.callsign.ifEmpty { record.icao })
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (record.isEmergency) {
                            Surface(color = Color(0xFFDC2626), shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = record.emergencyCode,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (spec != null) RarityBadge(rarity = rarity)
                        AssistChip(onClick = onClick, label = { Text(record.country) })
                    }
                }
                val modelText = spec?.name ?: record.modelName.ifEmpty { record.typeCode }
                val regText = record.registration
                val subtitle = listOf(modelText, regText, record.operatorName)
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        color = Color(0xFF7DD3FC),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (record.hasCurrentRoute) {
                    Spacer(modifier = Modifier.height(2.dp))
                    val routeDetail = listOf(
                        record.originCity.ifEmpty { "" },
                        record.destCity.ifEmpty { "" }
                    ).filter { it.isNotEmpty() }.joinToString(" → ")
                    Text(
                        text = if (routeDetail.isNotEmpty()) "${record.routeShort}  ·  $routeDetail" else record.routeShort,
                        color = Color(0xFF34D399),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                val altText = record.lastAltFt?.let { "${it} ft" } ?: "Alt —"
                val vrArrow = record.verticalRateFpm?.let { vr ->
                    when {
                        vr >= 200 -> " ▲"
                        vr <= -200 -> " ▼"
                        else -> ""
                    }
                } ?: ""
                val velText = record.groundSpeedKt?.let { " · ${it} kt" } ?: ""
                val distText = record.maxDistanceKm?.let { String.format(Locale.US, " · %.0fkm", it) } ?: ""
                Text(
                    text = "${record.icao} · $altText$vrArrow$velText$distText · ${record.seenCount}x · ${timeFmt.format(Date(record.lastSeenMs))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun statusLabel(state: BleConnectionState, lang: AppLanguage): String = when (state) {
    BleConnectionState.CONNECTED -> tr("BLE conectado", "BLE connected", lang)
    BleConnectionState.CONNECTING -> tr("Conectando BLE...", "Connecting BLE...", lang)
    BleConnectionState.SCANNING -> tr("Buscando Heltec V3...", "Scanning Heltec V3...", lang)
    BleConnectionState.DISCONNECTED -> tr("BLE desconectado", "BLE disconnected", lang)
    BleConnectionState.MISSING_PERMISSION -> tr("Faltan permisos", "Missing permissions", lang)
    BleConnectionState.BLUETOOTH_DISABLED -> tr("Bluetooth apagado", "Bluetooth off", lang)
}
