package com.aviodex.adsb.model

import java.io.File
import kotlin.math.min

enum class BadgeCategory(val label: String) {
    FLEET("Flota"),
    MODELS("Modelos"),
    RADAR("Radar"),
    ROUTES_WORLD("Rutas y Mundo"),
    SPECIAL("Especiales")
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
    private val ranks = listOf(
        // Niveles originales 1-8 conservados exactamente iguales
        SpotterRank(1, "Aprendiz de Pista", 0, 200),
        SpotterRank(2, "Observador Visual", 200, 500),
        SpotterRank(3, "Spotter Local", 500, 1000),
        SpotterRank(4, "Operador Radar", 1000, 1800),
        SpotterRank(5, "Controlador Aéreo", 1800, 3000),
        SpotterRank(6, "Cazador de Rutas", 3000, 5000),
        SpotterRank(7, "Comandante AvioDex", 5000, 8000),
        SpotterRank(8, "Leyenda del Aire", 8000, 11500),
        // Niveles ampliados 9-25
        SpotterRank(9, "As del Radar", 11500, 15500),
        SpotterRank(10, "Maestro de Frecuencias", 15500, 20000),
        SpotterRank(11, "Navegante de Altura", 20000, 25000),
        SpotterRank(12, "Mariscal del Cielo", 25000, 31000),
        SpotterRank(13, "Vigilante Continental", 31000, 38000),
        SpotterRank(14, "Escucha Transoceánico", 38000, 46000),
        SpotterRank(15, "Arquitecto ADS-B", 46000, 55000),
        SpotterRank(16, "Capitán de Espacio Aéreo", 55000, 65000),
        SpotterRank(17, "Cazador Estratosférico", 65000, 77000),
        SpotterRank(18, "Centinela 1090 MHz", 77000, 90000),
        SpotterRank(19, "Señor de las Rutas", 90000, 105000),
        SpotterRank(20, "Gran Almirante Aéreo", 105000, 122000),
        SpotterRank(21, "Guardián del Horizonte", 122000, 140000),
        SpotterRank(22, "Maestro de Flotas", 140000, 160000),
        SpotterRank(23, "Oráculo del Espectro", 160000, 180000),
        SpotterRank(24, "Emperador del Radar", 180000, 200000),
        SpotterRank(25, "Mito Supremo AvioDex", 200000, null)
    )

    fun compute(
        pokedex: List<AircraftRecord>,
        caughtModelTypes: Map<String, Int>,
        coverageSectorsKm: List<Double>,
        discoveredRoutes: Set<String> = emptySet(),
        discoveredAirports: Map<String, Int> = emptyMap()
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
            // --- 20 medallas originales (mismos IDs, títulos, umbrales y 75 XP) ---
            badge("first_catch", "Primer Contacto", "Captura tu primer avión", totalAircraft, 1, 0xFF38BDF8, BadgeCategory.FLEET, 75),
            badge("fleet_10", "Torre Activa", "Captura 10 aviones distintos", totalAircraft, 10, 0xFF38BDF8, BadgeCategory.FLEET, 75),
            badge("fleet_50", "Espacio Aéreo", "Captura 50 aviones distintos", totalAircraft, 50, 0xFF34D399, BadgeCategory.FLEET, 75),
            badge("fleet_100", "Centenario", "Captura 100 aviones distintos", totalAircraft, 100, 0xFFA78BFA, BadgeCategory.FLEET, 75),
            badge("models_5", "Catálogo Inicial", "Descubre 5 modelos distintos", totalModels, 5, 0xFF34D399, BadgeCategory.MODELS, 75),
            badge("models_15", "Enciclopedia", "Descubre 15 modelos distintos", totalModels, 15, 0xFFA78BFA, BadgeCategory.MODELS, 75),
            badge("models_35", "Maestro Pokédex", "Descubre 35 modelos distintos", totalModels, 35, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("first_rare", "Cazador Raro", "Captura un modelo Raro o superior", rarePlusCount, 1, 0xFFA78BFA, BadgeCategory.MODELS, 75),
            badge("first_epic", "Caza Épica", "Captura un modelo Épico o superior", epicPlusCount, 1, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("first_legendary", "Mito en el Aire", "Captura un modelo Legendario", legendaryCount, 1, 0xFFFB7185, BadgeCategory.MODELS, 75),
            badge("giants", "Gigantes del Cielo", "Captura un cuatrimotor (Quadjet)", quadjetCount, 1, 0xFFF59E0B, BadgeCategory.MODELS, 75),
            badge("dist_50", "Horizonte 50", "Detecta un avión a >= 50 km", maxDistKm.toInt(), 50, 0xFF22D3EE, BadgeCategory.RADAR, 75),
            badge("dist_150", "Ojo de Águila", "Detecta un avión a >= 150 km", maxDistKm.toInt(), 150, 0xFF38BDF8, BadgeCategory.RADAR, 75),
            badge("dist_250", "Antena DX", "Detecta un avión a >= 250 km", maxDistKm.toInt(), 250, 0xFFA78BFA, BadgeCategory.RADAR, 75),
            badge("fl400", "Estratósfera", "Capta un vuelo a >= 40.000 ft", maxAltFt, 40000, 0xFFA78BFA, BadgeCategory.RADAR, 75),
            badge("mach_club", "Vuelo Rápido", "Capta un avión a >= 500 kt", maxSpeedKt, 500, 0xFFF59E0B, BadgeCategory.RADAR, 75),
            badge("countries_5", "Fronteras Abiertas", "Capta 5 países distintos", distinctCountries, 5, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 75),
            badge("airbus_fan", "Factoría Airbus", "Captura 3 modelos Airbus distintos", airbusModels, 3, 0xFF38BDF8, BadgeCategory.MODELS, 75),
            badge("boeing_fan", "Factoría Boeing", "Captura 3 modelos Boeing distintos", boeingModels, 3, 0xFF38BDF8, BadgeCategory.MODELS, 75),
            badge("emergency_7700", "Código 7700", "Detecta una emergencia real (7700/7600/7500)", emergencyCount, 1, 0xFFEF4444, BadgeCategory.SPECIAL, 75),

            // --- 36 nuevas medallas por categorías (total 56) ---
            // Flota (6)
            badge("fleet_250", "Flota Regional", "Captura 250 aviones distintos", totalAircraft, 250, 0xFF38BDF8, BadgeCategory.FLEET, 150),
            badge("fleet_500", "Escuadrón Medio", "Captura 500 aviones distintos", totalAircraft, 500, 0xFF22D3EE, BadgeCategory.FLEET, 200),
            badge("fleet_1000", "Club del Millar", "Captura 1.000 aviones distintos", totalAircraft, 1000, 0xFFF59E0B, BadgeCategory.FLEET, 300),
            badge("fleet_2500", "Archivo Histórico", "Captura 2.500 aviones distintos", totalAircraft, 2500, 0xFFFB7185, BadgeCategory.FLEET, 500),
            badge("repeat_10", "Cliente Habitual", "Capta el mismo avión 10 veces", maxSeenSingle, 10, 0xFF34D399, BadgeCategory.FLEET, 100),
            badge("repeat_50", "Vecino del Cielo", "Capta el mismo avión 50 veces", maxSeenSingle, 50, 0xFFA78BFA, BadgeCategory.FLEET, 200),

            // Modelos (10)
            badge("models_60", "Curador Aéreo", "Descubre 60 modelos distintos", totalModels, 60, 0xFF38BDF8, BadgeCategory.MODELS, 200),
            badge("models_90", "Museo del Aire", "Descubre 90 modelos distintos", totalModels, 90, 0xFFF59E0B, BadgeCategory.MODELS, 350),
            badge("models_all", "Pokédex Completa", "Descubre los $totalCatalogModels modelos", totalModels, totalCatalogModels, 0xFFFB7185, BadgeCategory.MODELS, 600),
            badge("rare_5", "Colección Rara", "Captura 5 modelos Raros o superiores", rarePlusCount, 5, 0xFFA78BFA, BadgeCategory.MODELS, 150),
            badge("epic_3", "Trío Épico", "Captura 3 modelos Épicos o superiores", epicPlusCount, 3, 0xFFF59E0B, BadgeCategory.MODELS, 200),
            badge("legendary_3", "Panteón Aéreo", "Captura 3 modelos Legendarios", legendaryCount, 3, 0xFFFB7185, BadgeCategory.MODELS, 400),
            badge("widebody_5", "Fuselaje Ancho", "Captura 5 modelos Widebody", widebodyCount, 5, 0xFF22D3EE, BadgeCategory.MODELS, 150),
            badge("bizjet_3", "Aviación Ejecutiva", "Captura 3 modelos BizJet", bizjetCount, 3, 0xFF38BDF8, BadgeCategory.MODELS, 150),
            badge("heli_1", "Rotor en Vuelo", "Captura un helicóptero", heliCount, 1, 0xFF34D399, BadgeCategory.MODELS, 150),
            badge("military_1", "Radar Táctico", "Captura un modelo militar", militaryCount, 1, 0xFFEF4444, BadgeCategory.MODELS, 200),

            // Radar (7)
            badge("dist_350", "Propagación DX", "Detecta un avión a >= 350 km", maxDistKm.toInt(), 350, 0xFF38BDF8, BadgeCategory.RADAR, 200),
            badge("dist_450", "Límite Terrestre", "Detecta un avión a >= 450 km", maxDistKm.toInt(), 450, 0xFFFB7185, BadgeCategory.RADAR, 350),
            badge("sectors_9", "Cuadrante Activo", "Cubre 9 sectores de tu rosa 360°", activeSectors, 9, 0xFF34D399, BadgeCategory.RADAR, 100),
            badge("sectors_18", "Medio Horizonte", "Cubre 18 sectores de tu rosa 360°", activeSectors, 18, 0xFF22D3EE, BadgeCategory.RADAR, 150),
            badge("sectors_36", "Rosa 360° Completa", "Cubre los 36 sectores alrededor", activeSectors, 36, 0xFFF59E0B, BadgeCategory.RADAR, 350),
            badge("fl430", "Techo de Crucero", "Capta un vuelo a >= 43.000 ft", maxAltFt, 43000, 0xFFA78BFA, BadgeCategory.RADAR, 150),
            badge("mach_550", "Corriente en Chorro", "Capta un avión a >= 550 kt", maxSpeedKt, 550, 0xFFF59E0B, BadgeCategory.RADAR, 150),

            // Rutas y Mundo (9)
            badge("countries_15", "Pasaporte Aéreo", "Capta 15 países distintos", distinctCountries, 15, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 150),
            badge("countries_30", "Aldea Global", "Capta 30 países distintos", distinctCountries, 30, 0xFFF59E0B, BadgeCategory.ROUTES_WORLD, 250),
            badge("operators_5", "Alianza Local", "Identifica 5 aerolíneas distintas", distinctOperators, 5, 0xFF38BDF8, BadgeCategory.ROUTES_WORLD, 100),
            badge("operators_20", "Terminal Global", "Identifica 20 aerolíneas distintas", distinctOperators, 20, 0xFFA78BFA, BadgeCategory.ROUTES_WORLD, 200),
            badge("routes_1", "Primera Ruta", "Descubre tu primera ruta origen-destino", routeCount, 1, 0xFF22D3EE, BadgeCategory.ROUTES_WORLD, 75),
            badge("routes_10", "Mapa de Rutas", "Descubre 10 rutas distintas", routeCount, 10, 0xFF38BDF8, BadgeCategory.ROUTES_WORLD, 150),
            badge("routes_50", "Atlas Comercial", "Descubre 50 rutas distintas", routeCount, 50, 0xFFF59E0B, BadgeCategory.ROUTES_WORLD, 250),
            badge("airports_5", "Conexión Inicial", "Registra 5 aeropuertos distintos", airportCount, 5, 0xFF34D399, BadgeCategory.ROUTES_WORLD, 100),
            badge("airports_25", "Red Internacional", "Registra 25 aeropuertos distintos", airportCount, 25, 0xFFA78BFA, BadgeCategory.ROUTES_WORLD, 250),

            // Especiales (4)
            badge("photos_10", "Álbum Propio", "Reúne 10 fotos exactas por matrícula", ownPhotoCount, 10, 0xFF38BDF8, BadgeCategory.SPECIAL, 100),
            badge("photos_50", "Galería Spotter", "Reúne 50 fotos exactas por matrícula", ownPhotoCount, 50, 0xFFF59E0B, BadgeCategory.SPECIAL, 250),
            badge("watchlist_1", "Caza Marcada", "Capta un objetivo de tu Watchlist", watchlistHits, 1, 0xFFFBBF24, BadgeCategory.SPECIAL, 150),
            badge("night_owl_1", "Turno Nocturno", "Capta un vuelo entre 00:00 y 05:59", nightFlights, 1, 0xFFA78BFA, BadgeCategory.SPECIAL, 100)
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
