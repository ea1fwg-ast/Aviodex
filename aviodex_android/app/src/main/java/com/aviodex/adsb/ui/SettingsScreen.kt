package com.aviodex.adsb.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aviodex.adsb.data.AvioDexUiState
import com.aviodex.adsb.data.NetworkStatus
import com.aviodex.adsb.data.SyncPhase
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AvioDexUiState,
    networkStatus: NetworkStatus,
    gpsLocating: Boolean,
    onBack: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleLiveNetwork: () -> Unit,
    onManualSync: () -> Unit,
    onSelectUnitSystem: (UnitSystem) -> Unit,
    onSetDefaultMapMode: (Boolean) -> Unit,
    onSetDefaultShowRoutes: (Boolean) -> Unit,
    onSetDefaultShowCoverage: (Boolean) -> Unit,
    onSetDefaultLabelMode: (RadarLabelMode) -> Unit,
    onSetDefaultPolarRangeKm: (Int) -> Unit,
    onSetDefaultPolarCompass: (Boolean) -> Unit,
    onUpdateStation: (Double, Double) -> Unit,
    onRequestGpsStation: () -> Unit,
    onResetCoverage: () -> Unit,
    onSetLiveTimeout: (Int) -> Unit
) {
    BackHandler(onBack = onBack)

    val lang = LocalAppLang.current
    var showStationDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = s("Volver", "Back")
                        )
                    }
                },
                title = {
                    Text(
                        s("Ajustes", "Settings"),
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Language
            SettingsSectionCard(title = s("Idioma / Language", "Language / Idioma")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.language == AppLanguage.ES,
                        onClick = { onSelectLanguage(AppLanguage.ES) },
                        label = { Text("ES · Español") }
                    )
                    FilterChip(
                        selected = state.language == AppLanguage.EN,
                        onClick = { onSelectLanguage(AppLanguage.EN) },
                        label = { Text("EN · English") }
                    )
                }
            }

            // 2. Network & Sync
            val isSyncing = networkStatus.phase == SyncPhase.SYNCING
            val liveMode = state.liveNetworkEnabled
            SettingsSectionCard(title = s("Red y Sincronización", "Network & Sync")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = liveMode,
                        onClick = { if (!liveMode) onToggleLiveNetwork() },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(s("En vivo", "Live")) }
                    )
                    FilterChip(
                        selected = !liveMode,
                        onClick = { if (liveMode) onToggleLiveNetwork() },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Offline") }
                    )
                }
                Text(
                    text = when {
                        isSyncing && networkStatus.activeLiveLabel.isNotEmpty() ->
                            s("Sincronizando: ${networkStatus.activeLiveLabel}", "Syncing: ${networkStatus.activeLiveLabel}")
                        isSyncing ->
                            s(
                                "Sincronizando ${networkStatus.syncedCount}/${networkStatus.totalPending}...",
                                "Syncing ${networkStatus.syncedCount}/${networkStatus.totalPending}..."
                            )
                        liveMode ->
                            s(
                                "Descarga automática de fotos y rutas por HTTPS.",
                                "Automatic HTTPS photo and route enrichment."
                            )
                        else ->
                            s(
                                "Modo Offline estricto: sin conexiones de red automáticas.",
                                "Strict Offline mode: no automatic network requests."
                            )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )
                Button(
                    enabled = !isSyncing,
                    onClick = onManualSync,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isSyncing) s("Sincronizando...", "Syncing...")
                        else s("Forzar sincronización", "Force sync now")
                    )
                }
            }

            // 3. Units
            SettingsSectionCard(title = s("Unidades de vuelo", "Flight Units")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.unitSystem == UnitSystem.AVIATION,
                        onClick = { onSelectUnitSystem(UnitSystem.AVIATION) },
                        label = { Text(s("Aeronáutico (kt · ft)", "Aviation (kt · ft)")) }
                    )
                    FilterChip(
                        selected = state.unitSystem == UnitSystem.METRIC,
                        onClick = { onSelectUnitSystem(UnitSystem.METRIC) },
                        label = { Text(s("Métrico (km/h · m)", "Metric (km/h · m)")) }
                    )
                }
            }

            // 4. Radar & Plotter Defaults
            SettingsSectionCard(title = s("Radar y Plotter por defecto", "Radar & Plotter Defaults")) {
                Text(
                    text = s(
                        "Define lo que se muestra al abrir Radar. Los botones de la pantalla Radar siguen permitiendo cambios temporales.",
                        "Sets default Radar layers and scale. Temporary toggle buttons remain available on the Radar screen."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )
                Text(
                    text = s("Vista inicial", "Default view"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFCBD5E1)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.defaultMapMode,
                        onClick = { onSetDefaultMapMode(true) },
                        label = { Text(s("Mapa", "Map")) }
                    )
                    FilterChip(
                        selected = !state.defaultMapMode,
                        onClick = { onSetDefaultMapMode(false) },
                        label = { Text("Polar") }
                    )
                }

                SettingsSwitchRow(
                    label = s("Mostrar rutas por defecto", "Show routes by default"),
                    checked = state.defaultShowRoutes,
                    onCheckedChange = onSetDefaultShowRoutes
                )
                SettingsSwitchRow(
                    label = s("Mostrar cobertura 360° por defecto", "Show 360° coverage by default"),
                    checked = state.defaultShowCoverage,
                    onCheckedChange = onSetDefaultShowCoverage
                )
                SettingsSwitchRow(
                    label = s("Brújula Polar (Heading-Up) por defecto", "Polar Compass (Heading-Up) by default"),
                    checked = state.defaultPolarCompass,
                    onCheckedChange = onSetDefaultPolarCompass
                )

                Text(
                    text = s("Etiquetas por defecto", "Default labels"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFCBD5E1)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RadarLabelMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.defaultLabelMode == mode,
                            onClick = { onSetDefaultLabelMode(mode) },
                            label = { Text(mode.labelFor(lang)) }
                        )
                    }
                }

                Text(
                    text = s("Escala Polar por defecto", "Default Polar range"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFCBD5E1)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(25, 50, 100, 200).forEach { km ->
                        FilterChip(
                            selected = state.defaultPolarRangeKm == km,
                            onClick = { onSetDefaultPolarRangeKm(km) },
                            label = { Text("$km km") }
                        )
                    }
                }
            }

            // 5. My Station & Antenna Coverage
            val activeSectors = state.coverageSectorsKm.count { it > 0.0 }
            val maxSectorKm = state.coverageSectorsKm.maxOrNull() ?: 0.0
            SettingsSectionCard(title = s("Mi estación y antena", "My Station & Antenna")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            s("Coordenadas (para distancias)", "Coordinates (for distances)"),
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
                        Text(s("Cambiar", "Change"))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            tr("Cobertura: %.1f km · %d/36 sectores", "Coverage: %.1f km · %d/36 sectors", lang),
                            maxSectorKm,
                            activeSectors
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF22D3EE)
                    )
                    TextButton(onClick = onResetCoverage) {
                        Text(s("Reiniciar cobertura", "Reset coverage"))
                    }
                }
            }

            // 6. Live Feed Timeout
            SettingsSectionCard(title = s("Expiración en Vivo", "Live Feed Timeout")) {
                Text(
                    text = s(
                        "Tiempo sin tramas antes de retirar un avión de Vivo y Radar (se conserva en la Pokédex).",
                        "Time without frames before removing an aircraft from Live and Radar (kept in Pokédex)."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(60, 90, 180, 300).forEach { sec ->
                        FilterChip(
                            selected = state.liveTimeoutSec == sec,
                            onClick = { onSetLiveTimeout(sec) },
                            label = { Text("${sec}s") }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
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
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF132238)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF8FAFC)
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFE2E8F0),
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
