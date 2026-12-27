package com.aviodex.adsb.model

import com.aviodex.adsb.ui.AppLanguage
import com.aviodex.adsb.ui.AppLocale
import com.aviodex.adsb.ui.tr
import java.io.File
import kotlin.math.min

enum class BadgeCategory(val label: String, val labelEn: String) {
    FLEET("Flota", "Fleet"),
    MODELS("Modelos", "Models"),
    RADAR("Radar", "Radar"),
    ROUTES_WORLD("Rutas y Mundo", "Routes & World"),
    SPECIAL("Especiales", "Special");

    fun labelFor(lang: AppLanguage): String = if (lang == AppLanguage.EN) labelEn else label
}

data class SpotterRank(
    val level: Int,
    val title: String,
    val minXp: Int,
    val nextLevelXp: Int?
)

data class SpotterBadge(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progressText: String,
    val progressFraction: Float,
    val accentHex: Long,
    val category: BadgeCategory = BadgeCategory.FLEET,
    val xpReward: Int = 75
)

data class SpotterProfile(
    val xp: Int,
    val rank: SpotterRank,
    val xpInLevel: Int,
    val xpNeededForNext: Int,
    val badges: List<SpotterBadge>,
    val unlockedBadgeCount: Int,
    val maxLevel: Int = 25
)

object SpotterProgression {
    private fun ranksFor(lang: AppLanguage): List<SpotterRank> = listOf(
        // Niveles originales 1-8 conservados exactamente iguales en XP y orden
        SpotterRank(1, tr("Aprendiz de Pista", "Runway Apprentice", lang), 0, 200),
        SpotterRank(2, tr("Observador Visual", "Visual Observer", lang), 200, 500),
        SpotterRank(3, tr("Spotter Local", "Local Spotter", lang), 500, 1000),
        SpotterRank(4, tr("Operador Radar", "Radar Operator", lang), 1000, 1800),
        SpotterRank(5, tr("Controlador Aéreo", "Air Traffic Controller", lang), 1800, 3000),
        SpotterRank(6, tr("Cazador de Rutas", "Route Hunter", lang), 3000, 5000),
        SpotterRank(7, tr("Comandante AvioDex", "AvioDex Commander", lang), 5000, 8000),
        SpotterRank(8, tr("Leyenda del Aire", "Air Legend", lang), 8000, 11500),
        // Niveles ampliados 9-25
        SpotterRank(9, tr("As del Radar", "Radar Ace", lang), 11500, 15500),
        SpotterRank(10, tr("Maestro de Frecuencias", "Frequency Master", lang), 15500, 20000),
        SpotterRank(11, tr("Navegante de Altura", "High-Altitude Navigator", lang), 20000, 25000),
        SpotterRank(12, tr("Mariscal del Cielo", "Sky Marshal", lang), 25000, 31000),
        SpotterRank(13, tr("Vigilante Continental", "Continental Watcher", lang), 31000, 38000),
        SpotterRank(14, tr("Escucha Transoceánico", "Transoceanic Listener", lang), 38000, 46000),
        SpotterRank(15, tr("Arquitecto ADS-B", "ADS-B Architect", lang), 46000, 55000),
        SpotterRank(16, tr("Capitán de Espacio Aéreo", "Airspace Captain", lang), 55000, 65000),
        SpotterRank(17, tr("Cazador Estratosférico", "Stratospheric Hunter", lang), 65000, 77000),
        SpotterRank(18, tr("Centinela 1090 MHz", "1090 MHz Sentinel", lang), 77000, 90000),
        SpotterRank(19, tr("Señor de las Rutas", "Lord of Routes", lang), 90000, 105000),
        SpotterRank(20, tr("Gran Almirante Aéreo", "Grand Air Admiral", lang), 105000, 122000),
        SpotterRank(21, tr("Guardián del Horizonte", "Horizon Guardian", lang), 122000, 140000),
        SpotterRank(22, tr("Maestro de Flotas", "Fleet Master", lang), 140000, 160000),
        SpotterRank(23, tr("Oráculo del Espectro", "Spectrum Oracle", lang), 160000, 180000),
        SpotterRank(24, tr("Emperador del Radar", "Radar Emperor", lang), 180000, 200000),
        SpotterRank(25, tr("Mito Supremo AvioDex", "Supreme AvioDex Myth", lang), 200000, null)
    )

    fun compute(
        pokedex: List<AircraftRecord>,
        caughtModelTypes: Map<String, Int>,
        coverageSectorsKm: List<Double>,
        discoveredRoutes: Set<String> = emptySet(),
        discoveredAirports: Map<String, Int> = emptyMap(),
        lang: AppLanguage = AppLocale.current
    ): SpotterProfile {
        val totalAircraft = pokedex.size
        val totalModels = caughtModelTypes.size
        val totalCatalogModels = AircraftModelCatalog.models.size

        var rarePlusCount = 0
        var epicPlusCount = 0
        var legendaryCount = 0
        var quadjetCount = 0
        var widebodyCount = 0
        var bizjetCount = 0
        var heliCount = 0
        var militaryCount = 0
        var airbusModels = 0
        var boeingModels = 0

        for (typeCode in caughtModelTypes.keys) {
            val spec = AircraftModelCatalog.lookup(typeCode) ?: continue
            if (spec.rarity.ordinal >= Rarity.RARE.ordinal) rarePlusCount++
            if (spec.rarity.ordinal >= Rarity.EPIC.ordinal) epicPlusCount++
            if (spec.rarity == Rarity.LEGENDARY) legendaryCount++
            when (spec.silhouette) {
                SilhouetteType.QUADJET -> quadjetCount++
                SilhouetteType.WIDEBODY -> widebodyCount++
                SilhouetteType.BIZJET -> bizjetCount++
                SilhouetteType.HELICOPTER -> heliCount++
                SilhouetteType.MILITARY -> militaryCount++
                else -> {}
            }
            if (spec.manufacturer.equals("Airbus", ignoreCase = true)) airbusModels++
            if (spec.manufacturer.equals("Boeing", ignoreCase = true)) boeingModels++
        }

        val maxDistKm = maxOf(
            pokedex.mapNotNull { it.maxDistanceKm }.maxOrNull() ?: 0.0,
            coverageSectorsKm.maxOrNull() ?: 0.0
        )
        val activeSectors = coverageSectorsKm.count { it > 0.0 }
        val maxAltFt = pokedex.mapNotNull { it.maxAltFt }.maxOrNull() ?: 0
        val maxSpeedKt = pokedex.mapNotNull { it.maxSpeedKt }.maxOrNull() ?: 0
        val maxSeenSingle = pokedex.maxOfOrNull { it.seenCount } ?: 0
        val distinctCountries = pokedex.map { it.country }.filter { it != "--" && it.isNotEmpty() }.toSet().size
        val distinctOperators = pokedex.map { it.operatorName.trim() }.filter { it.isNotEmpty() }.toSet().size
        val emergencyCount = pokedex.count { it.hadEmergency || it.isEmergency }
        val ownPhotoCount = pokedex.count { !it.photoPath.isNullOrEmpty() && File(it.photoPath).exists() }
        val watchlistHits = pokedex.count { it.wasWatchlistHit }
        val nightFlights = pokedex.count { it.seenAtNight }
        val routeCount = discoveredRoutes.size
        val airportCount = discoveredAirports.size

        val badges = listOf(
            // --- 20 medallas originales ---
            badge("first_catch", tr("Primer Contacto", "First Contact", lang), tr("Captura tu primer avión", "Catch your first aircraft", lang), totalAircraft, 1, 0xFF38BDF8, BadgeCategory.FLEET, 75),
            badge("fleet_10", tr("Torre Activa", "Active Tower", lang), tr("Captura 10 aviones distintos", "Catch 10 distinct aircraft", lang), totalAircraft, 10, 0xFF38BDF8, BadgeCategory.FLEET, 75),
            badge("fleet_50", tr("Espacio Aéreo", "Airspace", lang), tr("Captura 50 aviones distintos", "Catch 50 distinct aircraft", lang), totalAircraft, 50, 0xFF34D399, BadgeCategory.FLEET, 75),
            badge("fleet_100", tr("Centenario", "Centurion", lang), tr("Captura 100 aviones distintos", "Catch 100 distinct aircraft", lang), totalAircraft, 100, 0xFFA78BFA, BadgeCategory.FLEET, 75),
            badge("models_5", tr("Catálogo Inicial", "Starter Catalog", lang), tr("Descubre 5 modelos distintos", "Discover 5 distinct models", lang), totalModels, 5, 0xFF34D399, BadgeCategory.MODELS, 75),
            badge("models_15", tr("Enciclopedia", "Encyclopedia", lang), tr("Descubre 15 modelos distintos", "Discover 15 distinct models", lang), totalModels, 15, 0xFFA78BFA, BadgeCategory.MODELS, 75),
            badge("models_35", tr("Maestro Pokédex", "Pokédex Master", lang), tr("Descubre 35 modelos distintos", "Discover 35 distinct models", lang), totalModels, 35, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("first_rare", tr("Cazador Raro", "Rare Hunter", lang), tr("Captura un modelo Raro o superior", "Catch a Rare or higher model", lang), rarePlusCount, 1, 0xFFA78BFA, BadgeCategory.MODELS, 75),
            badge("first_epic", tr("Caza Épica", "Epic Hunt", lang), tr("Captura un modelo Épico o superior", "Catch an Epic or higher model", lang), epicPlusCount, 1, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("first_legendary", tr("Mito en el Aire", "Sky Myth", lang), tr("Captura un modelo Legendario", "Catch a Legendary model", lang), legendaryCount, 1, 0xFFFB7185, BadgeCategory.MODELS, 75),
            badge("giants", tr("Gigantes del Cielo", "Sky Giants", lang), tr("Captura un cuatrimotor (Quadjet)", "Catch a four-engine Quadjet", lang), quadjetCount, 1, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("dist_50", tr("Horizonte 50", "Horizon 50", lang), tr("Detecta un avión a >= 50 km", "Detect an aircraft at >= 50 km", lang), maxDistKm.toInt(), 50, 0xFF22D3EE, BadgeCategory.RADAR, 75),
            badge("dist_150", tr("Ojo de Águila", "Eagle Eye", lang), tr("Detecta un avión a >= 150 km", "Detect an aircraft at >= 150 km", lang), maxDistKm.toInt(), 150, 0xFF38BDF8, BadgeCategory.RADAR, 75),
            badge("dist_250", tr("Antena DX", "DX Antenna", lang), tr("Detecta un avión a >= 250 km", "Detect an aircraft at >= 250 km", lang), maxDistKm.toInt(), 250, 0xFFA78BFA, BadgeCategory.RADAR, 75),
            badge("fl400", tr("Estratósfera", "Stratosphere", lang), tr("Capta un vuelo a >= 40.000 ft", "Log a flight at >= 40,000 ft", lang), maxAltFt, 40000, 0xFFA78BFA, BadgeCategory.RADAR, 75),
            badge("mach_club", tr("Vuelo Rápido", "High Speed", lang), tr("Capta un avión a >= 500 kt", "Log an aircraft at >= 500 kt", lang), maxSpeedKt, 500, 0xFFF59E0B, BadgeCategory.RADAR, 75),
            badge("countries_5", tr("Fronteras Abiertas", "Open Borders", lang), tr("Capta 5 países distintos", "Log 5 distinct countries", lang), distinctCountries, 5, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 75),
            badge("airbus_fan", tr("Factoría Airbus", "Airbus Factory", lang), tr("Captura 3 modelos Airbus distintos", "Catch 3 distinct Airbus models", lang), airbusModels, 3, 0xFF38BDF8, BadgeCategory.MODELS, 75),
            badge("boeing_fan", tr("Factoría Boeing", "Boeing Factory", lang), tr("Captura 3 modelos Boeing distintos", "Catch 3 distinct Boeing models", lang), boeingModels, 3, 0xFF38BDF8, BadgeCategory.MODELS, 75),
            badge("emergency_7700", tr("Código 7700", "Code 7700", lang), tr("Detecta una emergencia real (7700/7600/7500)", "Detect a real emergency (7700/7600/7500)", lang), emergencyCount, 1, 0xFFEF4444, BadgeCategory.SPECIAL, 75),

            // --- 36 nuevas medallas ---
            badge("fleet_250", tr("Flota Regional", "Regional Fleet", lang), tr("Captura 250 aviones distintos", "Catch 250 distinct aircraft", lang), totalAircraft, 250, 0xFF38BDF8, BadgeCategory.FLEET, 150),
            badge("fleet_500", tr("Escuadrón Medio", "Wing Squadron", lang), tr("Captura 500 aviones distintos", "Catch 500 distinct aircraft", lang), totalAircraft, 500, 0xFF22D3EE, BadgeCategory.FLEET, 200),
            badge("fleet_1000", tr("Club del Millar", "Thousand Club", lang), tr("Captura 1.000 aviones distintos", "Catch 1,000 distinct aircraft", lang), totalAircraft, 1000, 0xFFF59E0B, BadgeCategory.FLEET, 300),
            badge("fleet_2500", tr("Archivo Histórico", "Living Archive", lang), tr("Captura 2.500 aviones distintos", "Catch 2,500 distinct aircraft", lang), totalAircraft, 2500, 0xFFFB7185, BadgeCategory.FLEET, 500),
            badge("repeat_10", tr("Cliente Habitual", "Frequent Flyer", lang), tr("Capta el mismo avión 10 veces", "Spot the same aircraft 10 times", lang), maxSeenSingle, 10, 0xFF34D399, BadgeCategory.FLEET, 100),
            badge("repeat_50", tr("Vecino del Cielo", "Sky Neighbor", lang), tr("Capta el mismo avión 50 veces", "Spot the same aircraft 50 times", lang), maxSeenSingle, 50, 0xFFA78BFA, BadgeCategory.FLEET, 200),

            badge("models_60", tr("Curador Aéreo", "Air Curator", lang), tr("Descubre 60 modelos distintos", "Discover 60 distinct models", lang), totalModels, 60, 0xFF38BDF8, BadgeCategory.MODELS, 200),
            badge("models_90", tr("Museo del Aire", "Air Museum", lang), tr("Descubre 90 modelos distintos", "Discover 90 distinct models", lang), totalModels, 90, 0xFFF59E0B, BadgeCategory.MODELS, 350),
            badge("models_all", tr("Pokédex Completa", "Complete Pokédex", lang), tr("Descubre los $totalCatalogModels modelos", "Discover all $totalCatalogModels models", lang), totalModels, totalCatalogModels, 0xFFFB7185, BadgeCategory.MODELS, 600),
            badge("rare_5", tr("Colección Rara", "Rare Collection", lang), tr("Captura 5 modelos Raros o superiores", "Catch 5 Rare or higher models", lang), rarePlusCount, 5, 0xFFA78BFA, BadgeCategory.MODELS, 150),
            badge("epic_3", tr("Trío Épico", "Epic Trio", lang), tr("Captura 3 modelos Épicos o superiores", "Catch 3 Epic or higher models", lang), epicPlusCount, 3, 0xFFF59E0B, BadgeCategory.MODELS, 200),
            badge("legendary_3", tr("Panteón Aéreo", "Sky Pantheon", lang), tr("Captura 3 modelos Legendarios", "Catch 3 Legendary models", lang), legendaryCount, 3, 0xFFFB7185, BadgeCategory.MODELS, 400),
            badge("widebody_5", tr("Fuselaje Ancho", "Widebody Club", lang), tr("Captura 5 modelos Widebody", "Catch 5 Widebody models", lang), widebodyCount, 5, 0xFF22D3EE, BadgeCategory.MODELS, 150),
            badge("bizjet_3", tr("Aviación Ejecutiva", "Executive Jetset", lang), tr("Captura 3 modelos BizJet", "Catch 3 BizJet models", lang), bizjetCount, 3, 0xFF38BDF8, BadgeCategory.MODELS, 150),
            badge("heli_1", tr("Rotor en Vuelo", "Rotorcraft", lang), tr("Captura un helicóptero", "Catch a helicopter", lang), heliCount, 1, 0xFF34D399, BadgeCategory.MODELS, 150),
            badge("military_1", tr("Radar Táctico", "Tactical Radar", lang), tr("Captura un modelo militar", "Catch a military aircraft", lang), militaryCount, 1, 0xFFEF4444, BadgeCategory.MODELS, 200),

            badge("dist_350", tr("Propagación DX", "DX Propagation", lang), tr("Detecta un avión a >= 350 km", "Detect an aircraft at >= 350 km", lang), maxDistKm.toInt(), 350, 0xFF38BDF8, BadgeCategory.RADAR, 200),
            badge("dist_450", tr("Límite Terrestre", "Earth Horizon", lang), tr("Detecta un avión a >= 450 km", "Detect an aircraft at >= 450 km", lang), maxDistKm.toInt(), 450, 0xFFFB7185, BadgeCategory.RADAR, 350),
            badge("sectors_9", tr("Cuadrante Activo", "Active Quadrant", lang), tr("Cubre 9 sectores de tu rosa 360°", "Cover 9 sectors of your 360° rose", lang), activeSectors, 9, 0xFF34D399, BadgeCategory.RADAR, 100),
            badge("sectors_18", tr("Medio Horizonte", "Half Horizon", lang), tr("Cubre 18 sectores de tu rosa 360°", "Cover 18 sectors of your 360° rose", lang), activeSectors, 18, 0xFF22D3EE, BadgeCategory.RADAR, 150),
            badge("sectors_36", tr("Rosa 360° Completa", "Full 360° Rose", lang), tr("Cubre los 36 sectores alrededor", "Cover all 36 sectors around you", lang), activeSectors, 36, 0xFFF59E0B, BadgeCategory.RADAR, 350),
            badge("fl430", tr("Techo de Crucero", "Cruise Ceiling", lang), tr("Capta un vuelo a >= 43.000 ft", "Log a flight at >= 43,000 ft", lang), maxAltFt, 43000, 0xFFA78BFA, BadgeCategory.RADAR, 150),
            badge("mach_550", tr("Corriente en Chorro", "Jet Stream", lang), tr("Capta un avión a >= 550 kt", "Log an aircraft at >= 550 kt", lang), maxSpeedKt, 550, 0xFFF59E0B, BadgeCategory.RADAR, 150),

            badge("countries_15", tr("Pasaporte Aéreo", "Air Passport", lang), tr("Capta 15 países distintos", "Log 15 distinct countries", lang), distinctCountries, 15, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 150),
            badge("countries_30", tr("Aldea Global", "Global Village", lang), tr("Capta 30 países distintos", "Log 30 distinct countries", lang), distinctCountries, 30, 0xFFF59E0B, BadgeCategory.ROUTES_WORLD, 250),
            badge("operators_5", tr("Alianza Local", "Local Alliance", lang), tr("Identifica 5 aerolíneas distintas", "Identify 5 distinct airlines", lang), distinctOperators, 5, 0xFF38BDF8, BadgeCategory.ROUTES_WORLD, 100),
            badge("operators_20", tr("Terminal Global", "Global Terminal", lang), tr("Identifica 20 aerolíneas distintas", "Identify 20 distinct airlines", lang), distinctOperators, 20, 0xFFA78BFA, BadgeCategory.ROUTES_WORLD, 200),
            badge("routes_1", tr("Primera Ruta", "First Route", lang), tr("Descubre tu primera ruta origen-destino", "Discover your first origin-destination route", lang), routeCount, 1, 0xFF22D3EE, BadgeCategory.ROUTES_WORLD, 75),
            badge("routes_10", tr("Mapa de Rutas", "Route Map", lang), tr("Descubre 10 rutas distintas", "Discover 10 distinct routes", lang), routeCount, 10, 0xFF38BDF8, BadgeCategory.ROUTES_WORLD, 150),
            badge("routes_50", tr("Atlas Comercial", "Airline Atlas", lang), tr("Descubre 50 rutas distintas", "Discover 50 distinct routes", lang), routeCount, 50, 0xFFF59E0B, BadgeCategory.ROUTES_WORLD, 250),
            badge("airports_5", tr("Conexión Inicial", "First Hub", lang), tr("Registra 5 aeropuertos distintos", "Log 5 distinct airports", lang), airportCount, 5, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 100),
            badge("airports_25", tr("Red Internacional", "World Network", lang), tr("Registra 25 aeropuertos distintos", "Log 25 distinct airports", lang), airportCount, 25, 0xFFA78BFA, BadgeCategory.ROUTES_WORLD, 250),

            badge("photos_10", tr("Álbum Propio", "Airframe Album", lang), tr("Reúne 10 fotos exactas por matrícula", "Collect 10 exact airframe photos", lang), ownPhotoCount, 10, 0xFF38BDF8, BadgeCategory.SPECIAL, 100),
            badge("photos_50", tr("Galería Spotter", "Spotter Gallery", lang), tr("Reúne 50 fotos exactas por matrícula", "Collect 50 exact airframe photos", lang), ownPhotoCount, 50, 0xFFF59E0B, BadgeCategory.SPECIAL, 250),
            badge("watchlist_1", tr("Caza Marcada", "Watchlist Hit", lang), tr("Capta un objetivo de tu Watchlist", "Catch a model from your Watchlist", lang), watchlistHits, 1, 0xFFFBBF24, BadgeCategory.SPECIAL, 150),
            badge("night_owl_1", tr("Turno Nocturno", "Night Shift", lang), tr("Capta un vuelo entre 00:00 y 05:59", "Log a flight between 00:00 and 05:59", lang), nightFlights, 1, 0xFFA78BFA, BadgeCategory.SPECIAL, 100)
        )

        val unlockedCount = badges.count { it.unlocked }
        var aircraftXp = 0
        for (ac in pokedex) {
            val spec = AircraftModelCatalog.lookup(ac.typeCode)
            aircraftXp += when (spec?.rarity) {
                Rarity.COMMON -> 10
                Rarity.UNCOMMON -> 25
                Rarity.RARE -> 60
                Rarity.EPIC -> 150
                Rarity.LEGENDARY -> 400
                null -> 10
            }
        }
        val badgeXp = badges.filter { it.unlocked }.sumOf { it.xpReward }
        val totalXp = aircraftXp + totalModels * 100 + badgeXp + routeCount * 15 + airportCount * 20

        val ranks = ranksFor(lang)
        val currentRank = ranks.lastOrNull { totalXp >= it.minXp } ?: ranks.first()
        val nextXp = currentRank.nextLevelXp
        val xpInLevel = if (nextXp != null) (totalXp - currentRank.minXp).coerceAtLeast(0) else 0
        val xpNeeded = if (nextXp != null) (nextXp - currentRank.minXp).coerceAtLeast(1) else 1

        return SpotterProfile(
            xp = totalXp,
            rank = currentRank,
            xpInLevel = xpInLevel,
            xpNeededForNext = xpNeeded,
            badges = badges,
            unlockedBadgeCount = unlockedCount,
            maxLevel = ranks.size
        )
    }

    private fun badge(
        id: String,
        title: String,
        description: String,
        current: Int,
        target: Int,
        accentHex: Long,
        category: BadgeCategory,
        xpReward: Int
    ): SpotterBadge {
        val clamped = current.coerceAtLeast(0)
        val unlocked = clamped >= target
        val frac = if (target > 0) min(1f, clamped.toFloat() / target.toFloat()) else 1f
        return SpotterBadge(
            id = id,
            title = title,
            description = description,
            unlocked = unlocked,
            progressText = "${min(clamped, target)}/$target",
            progressFraction = frac,
            accentHex = accentHex,
            category = category,
            xpReward = xpReward
        )
    }
}
