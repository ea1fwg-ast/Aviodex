package com.aviodex.adsb.data

import android.content.Context
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.model.BleEvent
import com.aviodex.adsb.model.GeoPoint
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SpotterBadge
import com.aviodex.adsb.model.SpotterProgression
import com.aviodex.adsb.model.SpotterRank
import com.aviodex.adsb.ui.AppLanguage
import com.aviodex.adsb.ui.AppLocale
import com.aviodex.adsb.ui.AppUnits
import com.aviodex.adsb.ui.RadarLabelMode
import com.aviodex.adsb.ui.UnitSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class BleConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    MISSING_PERMISSION,
    BLUETOOTH_DISABLED
}

data class AvioDexUiState(
    val connectionState: BleConnectionState = BleConnectionState.DISCONNECTED,
    val batteryPct: Int? = null,
    val boardDexCount: Int = 0,
    val liveFeed: List<AircraftRecord> = emptyList(),
    val pokedex: List<AircraftRecord> = emptyList(),
    val caughtModelTypes: Map<String, Int> = emptyMap(),
    val modelPhotoPaths: Map<String, String> = emptyMap(),
    val stationLat: Double = 40.4168,
    val stationLon: Double = -3.7038,
    val stationConfigured: Boolean = false,
    val liveTimeoutSec: Int = 90,
    val liveNetworkEnabled: Boolean = true,
    val language: AppLanguage = AppLanguage.ES,
    val defaultMapMode: Boolean = true,
    val defaultShowRoutes: Boolean = true,
    val defaultShowCoverage: Boolean = true,
    val defaultLabelMode: RadarLabelMode = RadarLabelMode.STD,
    val defaultPolarRangeKm: Int = 100,
    val defaultPolarCompass: Boolean = true,
    val unitSystem: UnitSystem = UnitSystem.AVIATION,
    val coverageSectorsKm: List<Double> = List(36) { 0.0 },
    val watchlistModels: Set<String> = emptySet(),
    val discoveredRoutes: Set<String> = emptySet(),
    val routeCounts: Map<String, Int> = emptyMap(),
    val discoveredAirports: Map<String, Int> = emptyMap(),
    val airportNames: Map<String, String> = emptyMap()
)

data class CatchResult(
    val record: AircraftRecord,
    val isNewAircraft: Boolean,
    val isNewModel: Boolean,
    val totalAircraft: Int,
    val totalModels: Int,
    val isEmergency: Boolean = false,
    val isWatchlistHit: Boolean = false,
    val isRareSighting: Boolean = false
)

class AvioDexRepository private constructor(private val appContext: Context) {
    private val lock = Any()
    private val storageFile = File(appContext.filesDir, "aviodex_db.json")
    private val stationFile = File(appContext.filesDir, "station.json")
    private val coverageFile = File(appContext.filesDir, "coverage_rose.json")
    private val watchlistFile = File(appContext.filesDir, "watchlist.json")
    private val routesFile = File(appContext.filesDir, "routes_history.json")
    private val progressionFile = File(appContext.filesDir, "progression_notify.json")

    private val records = LinkedHashMap<String, AircraftRecord>()
    private val liveBuffer = ArrayDeque<AircraftRecord>(40)
    private val coverageSectors = DoubleArray(36)
    private val watchlistModels = LinkedHashSet<String>()
    private val routeCounts = LinkedHashMap<String, Int>()
    private val airportCounts = LinkedHashMap<String, Int>()
    private val airportNames = LinkedHashMap<String, String>()
    private val countedRouteKeys = LinkedHashSet<String>()
    private val emergencyAlertLastMs = HashMap<String, Long>()
    private val watchlistAlertLastMs = HashMap<String, Long>()
    private val rareAlertLastMs = HashMap<String, Long>()

    private var stationLat = 40.4168
    private var stationLon = -3.7038
    private var stationCustom = false
    private var liveTimeoutSec = 90
    private var liveNetworkEnabled = true
    private var appLanguage = AppLanguage.fromCode(null)
    private var defaultMapMode = true
    private var defaultShowRoutes = true
    private var defaultShowCoverage = true
    private var defaultLabelMode = RadarLabelMode.STD
    private var defaultPolarRangeKm = 100
    private var defaultPolarCompass = true
    private var unitSystem = UnitSystem.AVIATION

    private var notifiedLevel = 1
    private val notifiedBadgeIds = LinkedHashSet<String>()
    private var progressionBaselineInitialized = false

    private val _state = MutableStateFlow(AvioDexUiState())
    val state: StateFlow<AvioDexUiState> = _state.asStateFlow()

    init {
        loadStation()
        NetworkGate.setLiveMode(liveNetworkEnabled)
        loadCoverage()
        loadWatchlist()
        loadRoutesHistory()
        loadFromDisk()
        loadOrInitProgressionBaseline()
    }

    fun getRecord(icao: String): AircraftRecord? {
        synchronized(lock) {
            return records[icao]
        }
    }

    fun isLive(icao: String): Boolean {
        synchronized(lock) {
            return liveBuffer.any { it.icao == icao }
        }
    }

    fun updateLiveCallsign(
        icao: String,
        callsign: String,
        registration: String = "",
        typeCode: String = ""
    ) {
        val cleanCs = callsign.trim().uppercase()
        if (cleanCs.isEmpty()) return
        synchronized(lock) {
            val existing = records[icao] ?: return
            val resolvedType = existing.typeCode.ifEmpty { typeCode.trim().uppercase() }
            val spec = AircraftModelCatalog.lookup(resolvedType)
            val updated = existing.copy(
                callsign = existing.callsign.ifEmpty { cleanCs },
                registration = existing.registration.ifEmpty { registration.trim().uppercase() },
                typeCode = resolvedType,
                modelName = existing.modelName.ifEmpty { spec?.name ?: "" },
                manufacturer = existing.manufacturer.ifEmpty { spec?.manufacturer ?: "" }
            )
            records[icao] = updated
            for (i in liveBuffer.indices) {
                if (liveBuffer[i].icao == icao) {
                    liveBuffer[i] = updated
                    break
                }
            }
            saveToDiskLocked()
            emitStateLocked()
        }
    }

    fun setConnectionState(newState: BleConnectionState) {
        synchronized(lock) {
            _state.value = _state.value.copy(connectionState = newState)
        }
    }

    fun setLiveNetworkEnabled(enabled: Boolean) {
        synchronized(lock) {
            liveNetworkEnabled = enabled
            saveStationLocked()
            NetworkGate.setLiveMode(enabled)
            emitStateLocked()
        }
    }

    fun setLanguage(lang: AppLanguage) {
        synchronized(lock) {
            if (appLanguage == lang) return
            appLanguage = lang
            AppLocale.current = lang
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setStationLocation(lat: Double, lon: Double) {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        synchronized(lock) {
            stationLat = lat
            stationLon = lon
            stationCustom = true
            saveStationLocked()
            coverageSectors.fill(0.0)
            for ((icao, r) in records) {
                if (r.lat != null && r.lon != null) {
                    val d = haversineKm(stationLat, stationLon, r.lat, r.lon)
                    updateCoverageSectorLocked(r.lat, r.lon, d)
                    val updated = r.copy(maxDistanceKm = d)
                    records[icao] = updated
                    for (i in liveBuffer.indices) {
                        if (liveBuffer[i].icao == icao) liveBuffer[i] = updated
                    }
                }
            }
            saveCoverageLocked()
            saveToDiskLocked()
            emitStateLocked()
        }
    }

    fun dismissStationSetupWithDefault() {
        synchronized(lock) {
            stationCustom = true
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setLiveTimeoutSec(seconds: Int) {
        synchronized(lock) {
            liveTimeoutSec = seconds.coerceIn(30, 600)
            saveStationLocked()
            pruneStaleLiveLocked(System.currentTimeMillis())
            emitStateLocked()
        }
    }

    fun setDefaultMapMode(mapMode: Boolean) {
        synchronized(lock) {
            defaultMapMode = mapMode
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setDefaultShowRoutes(show: Boolean) {
        synchronized(lock) {
            defaultShowRoutes = show
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setDefaultShowCoverage(show: Boolean) {
        synchronized(lock) {
            defaultShowCoverage = show
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setDefaultLabelMode(mode: RadarLabelMode) {
        synchronized(lock) {
            defaultLabelMode = mode
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setDefaultPolarRangeKm(rangeKm: Int) {
        synchronized(lock) {
            defaultPolarRangeKm = when (rangeKm) {
                25, 50, 100, 200 -> rangeKm
                else -> 100
            }
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setDefaultPolarCompass(enabled: Boolean) {
        synchronized(lock) {
            defaultPolarCompass = enabled
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun setUnitSystem(units: UnitSystem) {
        synchronized(lock) {
            unitSystem = units
            AppUnits.current = units
            saveStationLocked()
            emitStateLocked()
        }
    }

    fun pruneStaleLive(nowMs: Long = System.currentTimeMillis()): Int {
        synchronized(lock) {
            val removed = pruneStaleLiveLocked(nowMs)
            if (removed > 0) {
                emitStateLocked()
            }
            return removed
        }
    }

    private fun pruneStaleLiveLocked(nowMs: Long): Int {
        val cutoff = nowMs - liveTimeoutSec * 1000L
        var removed = 0
        val it = liveBuffer.iterator()
        while (it.hasNext()) {
            if (it.next().lastSeenMs < cutoff) {
                it.remove()
                removed++
            }
        }
        return removed
    }

    fun resetCoverageRose() {
        synchronized(lock) {
            coverageSectors.fill(0.0)
            saveCoverageLocked()
            emitStateLocked()
        }
    }

    fun toggleWatchlistModel(typeCode: String) {
        val norm = typeCode.trim().uppercase()
        if (norm.isEmpty()) return
        synchronized(lock) {
            if (!watchlistModels.add(norm)) {
                watchlistModels.remove(norm)
            }
            saveWatchlistLocked()
            emitStateLocked()
        }
    }

    fun resolveOfflineBackfill() {
        synchronized(lock) {
            var changed = false
            for ((icao, r) in records) {
                if (r.typeCode.isEmpty() || r.registration.isEmpty()) {
                    val m = OfflineAircraftDb.lookup(icao)
                    if (m != null) {
                        val tCode = r.typeCode.ifEmpty { m.typeCode }
                        val spec = AircraftModelCatalog.lookup(tCode)
                        val updated = r.copy(
                            registration = r.registration.ifEmpty { m.registration },
                            typeCode = tCode,
                            modelName = r.modelName.ifEmpty { spec?.name ?: "" },
                            manufacturer = r.manufacturer.ifEmpty { spec?.manufacturer ?: "" }
                        )
                        records[icao] = updated
                        for (i in liveBuffer.indices) {
                            if (liveBuffer[i].icao == icao) liveBuffer[i] = updated
                        }
                        changed = true
                    }
                }
            }
            if (changed) {
                saveToDiskLocked()
                emitStateLocked()
            }
        }
    }

    fun getRecordsNeedingEnrichment(limit: Int = 60): List<AircraftRecord> {
        synchronized(lock) {
            val liveIcaos = liveBuffer.map { it.icao }.toSet()
            return records.values
                .sortedWith(
                    compareByDescending<AircraftRecord> { it.icao in liveIcaos }
                        .thenByDescending { it.lastSeenMs }
                )
                .filter { rec ->
                    val missingOwnPhoto = rec.photoPath == null || !File(rec.photoPath).exists() || File(rec.photoPath).length() <= 1024
                    val missingMeta = rec.typeCode.isEmpty() || rec.operatorName.isEmpty() || rec.registration.isEmpty()
                    val missingRoute = !rec.hasCurrentRoute && (rec.callsign.isNotEmpty() || rec.icao in liveIcaos)
                    missingOwnPhoto || missingMeta || missingRoute
                }
                .take(limit)
        }
    }

    fun onBleEvent(event: BleEvent): CatchResult? {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val isNightNow = hourOfDay in 0..5
            return when (event) {
                is BleEvent.Packet -> {
                    val existing = records[event.icao]
                    val isBrandNewAircraft = existing == null
                    val offline = OfflineAircraftDb.lookup(event.icao)
                    val resolvedType = (existing?.typeCode?.ifEmpty { null } ?: offline?.typeCode ?: "").uppercase()
                    val wasModelKnown = resolvedType.isNotEmpty() && records.values.any {
                        it.typeCode.equals(resolvedType, ignoreCase = true)
                    }
                    val spec = AircraftModelCatalog.lookup(resolvedType)
                    val resolvedReg = existing?.registration?.ifEmpty { null } ?: offline?.registration ?: ""
                    val resolvedModel = existing?.modelName?.ifEmpty { null } ?: spec?.name ?: ""
                    val resolvedMfr = existing?.manufacturer?.ifEmpty { null } ?: spec?.manufacturer ?: ""

                    val distKm = if (event.lat != null && event.lon != null) {
                        val d = haversineKm(stationLat, stationLon, event.lat, event.lon)
                        updateCoverageSectorLocked(event.lat, event.lon, d)
                        saveCoverageLocked()
                        d
                    } else null
                    val newMaxDist = maxDoubleOpt(existing?.maxDistanceKm, distKm)
                    val newMaxSpeed = maxOpt(existing?.maxSpeedKt, event.groundSpeedKt)
                    val resolvedAlt = event.altFt ?: existing?.lastAltFt
                    val resolvedVr = event.verticalRateFpm ?: existing?.verticalRateFpm
                    val resolvedSq = event.squawk.ifEmpty { existing?.squawk ?: "" }
                    val resolvedEmg = if (event.emergencyState > 0) event.emergencyState else (existing?.emergencyState ?: 0)
                    val nowIsEmergency = resolvedSq == "7700" || resolvedSq == "7600" || resolvedSq == "7500" ||
                        resolvedEmg in setOf(1, 4, 5)
                    val resolvedHadEmg = (existing?.hadEmergency == true) || nowIsEmergency
                    val nowWatchlistHit = resolvedType.isNotEmpty() && watchlistModels.contains(resolvedType)
                    val resolvedWatchlistHit = (existing?.wasWatchlistHit == true) || nowWatchlistHit
                    val resolvedSeenAtNight = (existing?.seenAtNight == true) || isNightNow

                    val newTrail = buildTrail(existing?.trail ?: emptyList(), event.lat, event.lon, now, resolvedAlt)
                    val updated = if (existing == null) {
                        AircraftRecord(
                            icao = event.icao,
                            country = event.country,
                            callsign = event.callsign,
                            seenCount = 1,
                            lastAltFt = event.altFt,
                            minAltFt = event.altFt,
                            maxAltFt = event.altFt,
                            lat = event.lat,
                            lon = event.lon,
                            groundSpeedKt = event.groundSpeedKt,
                            trackDeg = event.trackDeg,
                            verticalRateFpm = resolvedVr,
                            squawk = resolvedSq,
                            emergencyState = resolvedEmg,
                            hadEmergency = resolvedHadEmg,
                            maxSpeedKt = newMaxSpeed,
                            maxDistanceKm = newMaxDist,
                            trail = newTrail,
                            registration = resolvedReg,
                            typeCode = resolvedType,
                            modelName = resolvedModel,
                            manufacturer = resolvedMfr,
                            seenAtNight = resolvedSeenAtNight,
                            wasWatchlistHit = resolvedWatchlistHit,
                            firstSeenMs = now,
                            lastSeenMs = now,
                            isNewSession = true
                        )
                    } else {
                        existing.copy(
                            country = if (event.country != "--") event.country else existing.country,
                            callsign = event.callsign.ifEmpty { existing.callsign },
                            seenCount = existing.seenCount + 1,
                            lastAltFt = event.altFt ?: existing.lastAltFt,
                            minAltFt = minOpt(existing.minAltFt, event.altFt),
                            maxAltFt = maxOpt(existing.maxAltFt, event.altFt),
                            lat = event.lat ?: existing.lat,
                            lon = event.lon ?: existing.lon,
                            groundSpeedKt = event.groundSpeedKt ?: existing.groundSpeedKt,
                            trackDeg = event.trackDeg ?: existing.trackDeg,
                            verticalRateFpm = resolvedVr,
                            squawk = resolvedSq,
                            emergencyState = resolvedEmg,
                            hadEmergency = resolvedHadEmg,
                            maxSpeedKt = newMaxSpeed,
                            maxDistanceKm = newMaxDist,
                            trail = newTrail,
                            registration = resolvedReg,
                            typeCode = resolvedType,
                            modelName = resolvedModel,
                            manufacturer = resolvedMfr,
                            seenAtNight = resolvedSeenAtNight,
                            wasWatchlistHit = resolvedWatchlistHit,
                            lastSeenMs = now,
                            isNewSession = existing.isNewSession
                        )
                    }
                    records[event.icao] = updated
                    liveBuffer.removeAll { it.icao == updated.icao }
                    liveBuffer.addFirst(updated)
                    pruneStaleLiveLocked(now)
                    while (liveBuffer.size > 40) liveBuffer.removeLast()

                    saveToDiskLocked()
                    emitStateLocked(
                        batteryPct = event.batteryPct,
                        boardDexCount = event.boardDexCount
                    )
                    val isNewModel = resolvedType.isNotEmpty() && !wasModelKnown
                    val shouldAlertEmergency = nowIsEmergency &&
                        cooldownPassed(emergencyAlertLastMs, event.icao, now)
                    val shouldAlertWatchlist = nowWatchlistHit &&
                        cooldownPassed(watchlistAlertLastMs, event.icao, now)
                    val shouldAlertRare = (spec?.rarity == Rarity.EPIC || spec?.rarity == Rarity.LEGENDARY) &&
                        cooldownPassed(rareAlertLastMs, event.icao, now)
                    if (isBrandNewAircraft || isNewModel || shouldAlertEmergency || shouldAlertWatchlist || shouldAlertRare) {
                        CatchResult(
                            record = updated,
                            isNewAircraft = isBrandNewAircraft,
                            isNewModel = isNewModel,
                            totalAircraft = records.size,
                            totalModels = _state.value.caughtModelTypes.size,
                            isEmergency = shouldAlertEmergency,
                            isWatchlistHit = shouldAlertWatchlist,
                            isRareSighting = shouldAlertRare
                        )
                    } else null
                }
                is BleEvent.DexEntry -> {
                    val existing = records[event.icao]
                    val offline = OfflineAircraftDb.lookup(event.icao)
                    val resolvedType = (existing?.typeCode?.ifEmpty { null } ?: offline?.typeCode ?: "").uppercase()
                    val spec = AircraftModelCatalog.lookup(resolvedType)
                    val updated = if (existing == null) {
                        AircraftRecord(
                            icao = event.icao,
                            country = event.country,
                            callsign = event.callsign,
                            seenCount = event.count,
                            lastAltFt = event.altFt,
                            minAltFt = event.altFt,
                            maxAltFt = event.altFt,
                            registration = offline?.registration ?: "",
                            typeCode = resolvedType,
                            modelName = spec?.name ?: "",
                            manufacturer = spec?.manufacturer ?: "",
                            firstSeenMs = now,
                            lastSeenMs = now
                        )
                    } else {
                        existing.copy(
                            country = if (event.country != "--") event.country else existing.country,
                            callsign = event.callsign.ifEmpty { existing.callsign },
                            seenCount = maxOf(existing.seenCount, event.count),
                            lastAltFt = event.altFt ?: existing.lastAltFt,
                            minAltFt = minOpt(existing.minAltFt, event.altFt),
                            maxAltFt = maxOpt(existing.maxAltFt, event.altFt),
                            registration = existing.registration.ifEmpty { offline?.registration ?: "" },
                            typeCode = resolvedType,
                            modelName = existing.modelName.ifEmpty { spec?.name ?: "" },
                            manufacturer = existing.manufacturer.ifEmpty { spec?.manufacturer ?: "" }
                        )
                    }
                    records[event.icao] = updated
                    null
                }
                is BleEvent.SyncEnd -> {
                    saveToDiskLocked()
                    emitStateLocked(
                        batteryPct = event.batteryPct,
                        boardDexCount = event.boardDexCount
                    )
                    null
                }
            }
        }
    }

    fun applyEnrichment(
        icao: String,
        meta: HexDbMeta?,
        photo: PhotoResult?,
        route: FlightRouteMeta? = null
    ): CatchResult? {
        synchronized(lock) {
            val existing = records[icao] ?: return null
            val newType = (meta?.typeCode?.ifEmpty { null } ?: existing.typeCode).uppercase()
            val wasModelKnown = existing.typeCode.isNotEmpty() ||
                (newType.isNotEmpty() && records.values.any { it.icao != icao && it.typeCode.equals(newType, ignoreCase = true) })
            val spec = AircraftModelCatalog.lookup(newType)
            val resolvedOp = existing.operatorName
                .ifEmpty { meta?.operatorName ?: "" }
                .ifEmpty { route?.airlineName ?: "" }
            val updated = existing.copy(
                registration = existing.registration.ifEmpty { meta?.registration ?: "" },
                typeCode = newType,
                modelName = existing.modelName.ifEmpty { spec?.name ?: meta?.typeName ?: "" },
                manufacturer = existing.manufacturer.ifEmpty { spec?.manufacturer ?: meta?.manufacturer ?: "" },
                operatorName = resolvedOp,
                photoPath = photo?.localPath ?: existing.photoPath,
                photoCredit = if (photo != null && photo.credit.isNotEmpty()) photo.credit else existing.photoCredit,
                photoUpdatedMs = photo?.updatedMs ?: existing.photoUpdatedMs,
                routeCallsign = route?.callsign ?: existing.routeCallsign,
                originIata = route?.originIata ?: existing.originIata,
                originIcao = route?.originIcao ?: existing.originIcao,
                originCity = route?.originCity ?: existing.originCity,
                originName = route?.originName ?: existing.originName,
                destIata = route?.destIata ?: existing.destIata,
                destIcao = route?.destIcao ?: existing.destIcao,
                destCity = route?.destCity ?: existing.destCity,
                destName = route?.destName ?: existing.destName
            )
            records[icao] = updated
            for (i in liveBuffer.indices) {
                if (liveBuffer[i].icao == icao) {
                    liveBuffer[i] = updated
                    break
                }
            }
            if (route != null && route.originIata.isNotEmpty() && route.destIata.isNotEmpty()) {
                val countKey = "$icao:${route.callsign}"
                if (countedRouteKeys.add(countKey)) {
                    val routeStr = "${route.originIata} → ${route.destIata}"
                    routeCounts[routeStr] = (routeCounts[routeStr] ?: 0) + 1
                    airportCounts[route.originIata] = (airportCounts[route.originIata] ?: 0) + 1
                    airportCounts[route.destIata] = (airportCounts[route.destIata] ?: 0) + 1
                }
                if (route.originCity.isNotEmpty() || route.originName.isNotEmpty()) {
                    airportNames[route.originIata] = route.originCity.ifEmpty { route.originName }
                }
                if (route.destCity.isNotEmpty() || route.destName.isNotEmpty()) {
                    airportNames[route.destIata] = route.destCity.ifEmpty { route.destName }
                }
                saveRoutesHistoryLocked()
            }
            saveToDiskLocked()
            emitStateLocked()
            val isNewModel = newType.isNotEmpty() && !wasModelKnown
            return if (isNewModel) {
                CatchResult(
                    record = updated,
                    isNewAircraft = false,
                    isNewModel = true,
                    totalAircraft = records.size,
                    totalModels = _state.value.caughtModelTypes.size
                )
            } else null
        }
    }

    fun checkAndConsumeProgressionNotification(): Pair<SpotterRank?, List<SpotterBadge>>? {
        synchronized(lock) {
            if (!progressionBaselineInitialized) return null
            val st = _state.value
            val profile = SpotterProgression.compute(
                pokedex = st.pokedex,
                caughtModelTypes = st.caughtModelTypes,
                coverageSectorsKm = st.coverageSectorsKm,
                discoveredRoutes = st.discoveredRoutes,
                discoveredAirports = st.discoveredAirports
            )
            val newRank = if (profile.rank.level > notifiedLevel) profile.rank else null
            val newBadges = profile.badges.filter { it.unlocked && it.id !in notifiedBadgeIds }
            if (newRank == null && newBadges.isEmpty()) return null
            if (profile.rank.level > notifiedLevel) {
                notifiedLevel = profile.rank.level
            }
            newBadges.forEach { notifiedBadgeIds.add(it.id) }
            saveProgressionBaselineLocked()
            return newRank to newBadges
        }
    }

    private fun buildTrail(
        current: List<GeoPoint>,
        lat: Double?,
        lon: Double?,
        nowMs: Long,
        altFt: Int?
    ): List<GeoPoint> {
        if (lat == null || lon == null) return current
        val last = current.lastOrNull()
        if (last != null && kotlin.math.abs(last.lat - lat) < 0.0002 && kotlin.math.abs(last.lon - lon) < 0.0002) {
            return current
        }
        return (current + GeoPoint(lat, lon, nowMs, altFt)).takeLast(48)
    }

    private fun cooldownPassed(map: HashMap<String, Long>, icao: String, nowMs: Long): Boolean {
        val last = map[icao]
        if (last != null && nowMs - last < 900_000L) return false
        map[icao] = nowMs
        return true
    }

    private fun updateCoverageSectorLocked(lat: Double, lon: Double, distKm: Double) {
        if (!distKm.isFinite() || distKm <= 0.0 || distKm > 600.0) return
        val brg = bearingDeg(stationLat, stationLon, lat, lon)
        val sector = ((brg / 10.0).toInt()).coerceIn(0, 35)
        if (distKm > coverageSectors[sector]) {
            coverageSectors[sector] = distKm
        }
    }

    private fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun emitStateLocked(
        batteryPct: Int? = _state.value.batteryPct,
        boardDexCount: Int = _state.value.boardDexCount
    ) {
        val modelCounts = LinkedHashMap<String, Int>()
        val modelPhotos = LinkedHashMap<String, String>()
        val modelDir = File(appContext.filesDir, "model_photos")

        for (r in records.values) {
            if (r.typeCode.isNotEmpty()) {
                modelCounts[r.typeCode] = (modelCounts[r.typeCode] ?: 0) + 1
                if (!modelPhotos.containsKey(r.typeCode) && !r.photoPath.isNullOrEmpty() && File(r.photoPath).exists()) {
                    modelPhotos[r.typeCode] = r.photoPath
                }
            }
        }
        if (modelDir.exists()) {
            modelDir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".jpg") && f.length() > 1024) {
                    val code = f.nameWithoutExtension.uppercase()
                    if (!modelPhotos.containsKey(code)) {
                        modelPhotos[code] = f.absolutePath
                    }
                }
            }
        }

        _state.value = _state.value.copy(
            batteryPct = batteryPct,
            boardDexCount = boardDexCount,
            liveFeed = liveBuffer.toList(),
            pokedex = records.values.sortedByDescending { it.lastSeenMs },
            caughtModelTypes = modelCounts,
            modelPhotoPaths = modelPhotos,
            stationLat = stationLat,
            stationLon = stationLon,
            stationConfigured = stationCustom,
            liveTimeoutSec = liveTimeoutSec,
            liveNetworkEnabled = liveNetworkEnabled,
            language = appLanguage,
            defaultMapMode = defaultMapMode,
            defaultShowRoutes = defaultShowRoutes,
            defaultShowCoverage = defaultShowCoverage,
            defaultLabelMode = defaultLabelMode,
            defaultPolarRangeKm = defaultPolarRangeKm,
            defaultPolarCompass = defaultPolarCompass,
            unitSystem = unitSystem,
            coverageSectorsKm = coverageSectors.toList(),
            watchlistModels = watchlistModels.toSet(),
            discoveredRoutes = routeCounts.keys.toSet(),
            routeCounts = routeCounts.toMap(),
            discoveredAirports = airportCounts.toMap(),
            airportNames = airportNames.toMap()
        )
    }

    private fun loadOrInitProgressionBaseline() {
        synchronized(lock) {
            if (progressionFile.exists()) {
                try {
                    val o = JSONObject(progressionFile.readText(Charsets.UTF_8))
                    notifiedLevel = o.optInt("notifiedLevel", 1).coerceIn(1, 25)
                    val arr = o.optJSONArray("notifiedBadges")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val id = arr.optString(i, "").trim()
                            if (id.isNotEmpty()) notifiedBadgeIds.add(id)
                        }
                    }
                    progressionBaselineInitialized = true
                    return
                } catch (_: Exception) {
                }
            }
            // Silent baseline initialization so upgrading never spams retroactive notifications
            val st = _state.value
            val current = SpotterProgression.compute(
                pokedex = st.pokedex,
                caughtModelTypes = st.caughtModelTypes,
                coverageSectorsKm = st.coverageSectorsKm,
                discoveredRoutes = st.discoveredRoutes,
                discoveredAirports = st.discoveredAirports
            )
            notifiedLevel = current.rank.level
            notifiedBadgeIds.clear()
            current.badges.filter { it.unlocked }.forEach { notifiedBadgeIds.add(it.id) }
            progressionBaselineInitialized = true
            saveProgressionBaselineLocked()
        }
    }

    private fun saveProgressionBaselineLocked() {
        try {
            val arr = JSONArray()
            notifiedBadgeIds.forEach { arr.put(it) }
            val o = JSONObject().apply {
                put("notifiedLevel", notifiedLevel)
                put("notifiedBadges", arr)
            }
            val tmp = File(appContext.filesDir, "progression_notify.json.tmp")
            tmp.writeText(o.toString(), Charsets.UTF_8)
            tmp.renameTo(progressionFile)
        } catch (_: Exception) {
        }
    }

    private fun loadRoutesHistory() {
        if (!routesFile.exists()) return
        try {
            val o = JSONObject(routesFile.readText(Charsets.UTF_8))
            o.optJSONObject("routes")?.let { rObj ->
                rObj.keys().forEach { k ->
                    routeCounts[k] = rObj.optInt(k, 1).coerceAtLeast(1)
                }
            }
            o.optJSONObject("airports")?.let { aObj ->
                aObj.keys().forEach { k ->
                    airportCounts[k] = aObj.optInt(k, 1).coerceAtLeast(1)
                }
            }
            o.optJSONObject("airportNames")?.let { nObj ->
                nObj.keys().forEach { k ->
                    val v = nObj.optString(k, "").trim()
                    if (v.isNotEmpty()) airportNames[k] = v
                }
            }
            o.optJSONArray("countedKeys")?.let { cArr ->
                for (i in 0 until cArr.length()) {
                    val v = cArr.optString(i, "").trim()
                    if (v.isNotEmpty()) countedRouteKeys.add(v)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun saveRoutesHistoryLocked() {
        try {
            val rObj = JSONObject()
            routeCounts.forEach { (k, v) -> rObj.put(k, v) }
            val aObj = JSONObject()
            airportCounts.forEach { (k, v) -> aObj.put(k, v) }
            val nObj = JSONObject()
            airportNames.forEach { (k, v) -> nObj.put(k, v) }
            val cArr = JSONArray()
            countedRouteKeys.toList().takeLast(2000).forEach { cArr.put(it) }
            val root = JSONObject().apply {
                put("routes", rObj)
                put("airports", aObj)
                put("airportNames", nObj)
                put("countedKeys", cArr)
            }
            val tmp = File(appContext.filesDir, "routes_history.json.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            tmp.renameTo(routesFile)
        } catch (_: Exception) {
        }
    }

    private fun loadCoverage() {
        if (!coverageFile.exists()) return
        try {
            val arr = JSONArray(coverageFile.readText(Charsets.UTF_8))
            for (i in 0 until minOf(36, arr.length())) {
                val v = arr.optDouble(i, 0.0)
                coverageSectors[i] = if (v.isFinite() && v in 0.0..600.0) v else 0.0
            }
        } catch (_: Exception) {
        }
    }

    private fun saveCoverageLocked() {
        try {
            val arr = JSONArray()
            for (v in coverageSectors) arr.put(v)
            coverageFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun loadWatchlist() {
        if (!watchlistFile.exists()) return
        try {
            val arr = JSONArray(watchlistFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val code = arr.optString(i, "").trim().uppercase()
                if (code.isNotEmpty()) watchlistModels.add(code)
            }
        } catch (_: Exception) {
        }
    }

    private fun saveWatchlistLocked() {
        try {
            val arr = JSONArray()
            for (code in watchlistModels) arr.put(code)
            watchlistFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun loadStation() {
        if (!stationFile.exists()) {
            AppLocale.current = appLanguage
            return
        }
        try {
            val o = JSONObject(stationFile.readText(Charsets.UTF_8))
            val lat = o.optDouble("lat", Double.NaN)
            val lon = o.optDouble("lon", Double.NaN)
            if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                stationLat = lat
                stationLon = lon
                stationCustom = o.optBoolean("custom", true)
            }
            liveTimeoutSec = o.optInt("liveTimeoutSec", 90).coerceIn(30, 600)
            liveNetworkEnabled = o.optBoolean("liveNetworkEnabled", true)
            appLanguage = AppLanguage.fromCode(if (o.has("lang")) o.optString("lang", "") else null)
            AppLocale.current = appLanguage
            defaultMapMode = o.optBoolean("defaultMapMode", true)
            defaultShowRoutes = o.optBoolean("defaultShowRoutes", true)
            defaultShowCoverage = o.optBoolean("defaultShowCoverage", true)
            defaultLabelMode = RadarLabelMode.fromCode(o.optString("defaultLabelMode", "std"))
            defaultPolarRangeKm = when (o.optInt("defaultPolarRangeKm", 100)) {
                25, 50, 100, 200 -> o.optInt("defaultPolarRangeKm", 100)
                else -> 100
            }
            defaultPolarCompass = o.optBoolean("defaultPolarCompass", true)
            unitSystem = UnitSystem.fromCode(o.optString("units", "aviation"))
            AppUnits.current = unitSystem
        } catch (_: Exception) {
            AppLocale.current = appLanguage
            AppUnits.current = unitSystem
        }
    }

    private fun saveStationLocked() {
        try {
            val o = JSONObject().apply {
                put("lat", stationLat)
                put("lon", stationLon)
                put("custom", stationCustom)
                put("liveTimeoutSec", liveTimeoutSec)
                put("liveNetworkEnabled", liveNetworkEnabled)
                put("lang", appLanguage.code)
                put("defaultMapMode", defaultMapMode)
                put("defaultShowRoutes", defaultShowRoutes)
                put("defaultShowCoverage", defaultShowCoverage)
                put("defaultLabelMode", defaultLabelMode.code)
                put("defaultPolarRangeKm", defaultPolarRangeKm)
                put("defaultPolarCompass", defaultPolarCompass)
                put("units", unitSystem.code)
            }
            val tmp = File(appContext.filesDir, "station.json.tmp")
            tmp.writeText(o.toString(), Charsets.UTF_8)
            tmp.renameTo(stationFile)
        } catch (_: Exception) {
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            try {
                val arr = JSONArray(storageFile.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val icao = o.getString("icao")
                    val lat = if (o.has("lat")) o.getDouble("lat") else null
                    val lon = if (o.has("lon")) o.getDouble("lon") else null
                    val gs = if (o.has("gs")) o.getInt("gs") else null
                    val maxDist = if (o.has("maxDist")) o.getDouble("maxDist")
                    else if (lat != null && lon != null) haversineKm(stationLat, stationLon, lat, lon)
                    else null
                    records[icao] = AircraftRecord(
                        icao = icao,
                        country = o.optString("country", "--"),
                        callsign = o.optString("callsign", ""),
                        seenCount = o.optInt("seenCount", 1),
                        lastAltFt = if (o.has("lastAltFt")) o.getInt("lastAltFt") else null,
                        minAltFt = if (o.has("minAltFt")) o.getInt("minAltFt") else null,
                        maxAltFt = if (o.has("maxAltFt")) o.getInt("maxAltFt") else null,
                        lat = lat,
                        lon = lon,
                        groundSpeedKt = gs,
                        trackDeg = if (o.has("trk")) o.getInt("trk") else null,
                        verticalRateFpm = if (o.has("vr")) o.getInt("vr") else null,
                        squawk = o.optString("sq", ""),
                        emergencyState = o.optInt("emg", 0),
                        hadEmergency = o.optBoolean("hadEmg", false),
                        maxSpeedKt = if (o.has("maxSpd")) o.getInt("maxSpd") else gs,
                        maxDistanceKm = maxDist,
                        registration = o.optString("reg", ""),
                        typeCode = o.optString("typeCode", ""),
                        modelName = o.optString("modelName", ""),
                        manufacturer = o.optString("manufacturer", ""),
                        operatorName = o.optString("operator", ""),
                        photoPath = if (o.has("photoPath")) o.getString("photoPath") else null,
                        photoCredit = o.optString("photoCredit", ""),
                        photoUpdatedMs = o.optLong("photoUpdatedMs", 0L),
                        routeCallsign = o.optString("routeCallsign", ""),
                        originIata = o.optString("originIata", ""),
                        originIcao = o.optString("originIcao", ""),
                        originCity = o.optString("originCity", ""),
                        originName = o.optString("originName", ""),
                        destIata = o.optString("destIata", ""),
                        destIcao = o.optString("destIcao", ""),
                        destCity = o.optString("destCity", ""),
                        destName = o.optString("destName", ""),
                        seenAtNight = o.optBoolean("seenAtNight", false),
                        wasWatchlistHit = o.optBoolean("wasWatchlistHit", false),
                        firstSeenMs = o.optLong("firstSeenMs", 0L),
                        lastSeenMs = o.optLong("lastSeenMs", 0L)
                    )
                }
                emitStateLocked()
            } catch (_: Exception) {
            }
        }
    }

    private fun saveToDiskLocked() {
        try {
            val arr = JSONArray()
            for (r in records.values) {
                val o = JSONObject().apply {
                    put("icao", r.icao)
                    put("country", r.country)
                    put("callsign", r.callsign)
                    put("seenCount", r.seenCount)
                    r.lastAltFt?.let { put("lastAltFt", it) }
                    r.minAltFt?.let { put("minAltFt", it) }
                    r.maxAltFt?.let { put("maxAltFt", it) }
                    r.lat?.let { put("lat", it) }
                    r.lon?.let { put("lon", it) }
                    r.groundSpeedKt?.let { put("gs", it) }
                    r.trackDeg?.let { put("trk", it) }
                    r.verticalRateFpm?.let { put("vr", it) }
                    if (r.squawk.isNotEmpty()) put("sq", r.squawk)
                    if (r.emergencyState > 0) put("emg", r.emergencyState)
                    if (r.hadEmergency) put("hadEmg", true)
                    r.maxSpeedKt?.let { put("maxSpd", it) }
                    r.maxDistanceKm?.let { put("maxDist", it) }
                    if (r.registration.isNotEmpty()) put("reg", r.registration)
                    if (r.typeCode.isNotEmpty()) put("typeCode", r.typeCode)
                    if (r.modelName.isNotEmpty()) put("modelName", r.modelName)
                    if (r.manufacturer.isNotEmpty()) put("manufacturer", r.manufacturer)
                    if (r.operatorName.isNotEmpty()) put("operator", r.operatorName)
                    r.photoPath?.let { put("photoPath", it) }
                    if (r.photoCredit.isNotEmpty()) put("photoCredit", r.photoCredit)
                    if (r.photoUpdatedMs > 0L) put("photoUpdatedMs", r.photoUpdatedMs)
                    if (r.routeCallsign.isNotEmpty()) put("routeCallsign", r.routeCallsign)
                    if (r.originIata.isNotEmpty()) put("originIata", r.originIata)
                    if (r.originIcao.isNotEmpty()) put("originIcao", r.originIcao)
                    if (r.originCity.isNotEmpty()) put("originCity", r.originCity)
                    if (r.originName.isNotEmpty()) put("originName", r.originName)
                    if (r.destIata.isNotEmpty()) put("destIata", r.destIata)
                    if (r.destIcao.isNotEmpty()) put("destIcao", r.destIcao)
                    if (r.destCity.isNotEmpty()) put("destCity", r.destCity)
                    if (r.destName.isNotEmpty()) put("destName", r.destName)
                    if (r.seenAtNight) put("seenAtNight", true)
                    if (r.wasWatchlistHit) put("wasWatchlistHit", true)
                    put("firstSeenMs", r.firstSeenMs)
                    put("lastSeenMs", r.lastSeenMs)
                }
                arr.put(o)
            }
            val tmp = File(appContext.filesDir, "aviodex_db.json.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            tmp.renameTo(storageFile)
        } catch (_: Exception) {
        }
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return r * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }

    private fun minOpt(a: Int?, b: Int?): Int? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private fun maxOpt(a: Int?, b: Int?): Int? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    private fun maxDoubleOpt(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    companion object {
        @Volatile
        private var instance: AvioDexRepository? = null

        fun getInstance(context: Context): AvioDexRepository {
            return instance ?: synchronized(this) {
                instance ?: AvioDexRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
