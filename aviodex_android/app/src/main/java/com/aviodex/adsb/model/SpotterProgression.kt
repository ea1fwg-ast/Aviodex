package com.aviodex.adsb.model

import kotlin.math.min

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
    val accentHex: Long
)

data class SpotterProfile(
    val xp: Int,
    val rank: SpotterRank,
    val xpInLevel: Int,
    val xpNeededForNext: Int,
    val badges: List<SpotterBadge>,
    val unlockedBadgeCount: Int
)

object SpotterProgression {
    private val ranks = listOf(
        SpotterRank(1, "Aprendiz de Pista", 0, 200),
        SpotterRank(2, "Observador Visual", 200, 500),
        SpotterRank(3, "Spotter Local", 500, 1000),
        SpotterRank(4, "Operador Radar", 1000, 1800),
        SpotterRank(5, "Controlador Aéreo", 1800, 3000),
        SpotterRank(6, "Cazador de Rutas", 3000, 5000),
        SpotterRank(7, "Comandante AvioDex", 5000, 8000),
        SpotterRank(8, "Leyenda del Aire", 8000, null)
    )

    fun compute(
        pokedex: List<AircraftRecord>,
        caughtModelTypes: Map<String, Int>,
        coverageSectorsKm: List<Double>
    ): SpotterProfile {
        val totalAircraft = pokedex.size
        val totalModels = caughtModelTypes.size

        var rarePlusCount = 0
        var epicPlusCount = 0
        var legendaryCount = 0
        var quadjetCount = 0
        var airbusModels = 0
        var boeingModels = 0

        for (typeCode in caughtModelTypes.keys) {
            val spec = AircraftModelCatalog.lookup(typeCode) ?: continue
            if (spec.rarity.ordinal >= Rarity.RARE.ordinal) rarePlusCount++
            if (spec.rarity.ordinal >= Rarity.EPIC.ordinal) epicPlusCount++
            if (spec.rarity == Rarity.LEGENDARY) legendaryCount++
            if (spec.silhouette == SilhouetteType.QUADJET) quadjetCount++
            if (spec.manufacturer.equals("Airbus", ignoreCase = true)) airbusModels++
            if (spec.manufacturer.equals("Boeing", ignoreCase = true)) boeingModels++
        }

        val maxDistKm = maxOf(
            pokedex.mapNotNull { it.maxDistanceKm }.maxOrNull() ?: 0.0,
            coverageSectorsKm.maxOrNull() ?: 0.0
        )
        val maxAltFt = pokedex.mapNotNull { it.maxAltFt }.maxOrNull() ?: 0
        val maxSpeedKt = pokedex.mapNotNull { it.maxSpeedKt }.maxOrNull() ?: 0
        val distinctCountries = pokedex.map { it.country }.filter { it != "--" && it.isNotEmpty() }.toSet().size
        val emergencyCount = pokedex.count { it.hadEmergency || it.isEmergency }

        val badges = listOf(
            badge("first_catch", "Primer Contacto", "Captura tu primer avión", totalAircraft, 1, 0xFF38BDF8),
            badge("fleet_10", "Torre Activa", "Captura 10 aviones distintos", totalAircraft, 10, 0xFF38BDF8),
            badge("fleet_50", "Espacio Aéreo", "Captura 50 aviones distintos", totalAircraft, 50, 0xFF34D399),
            badge("fleet_100", "Centenario", "Captura 100 aviones distintos", totalAircraft, 100, 0xFFA78BFA),
            badge("models_5", "Catálogo Inicial", "Descubre 5 modelos distintos", totalModels, 5, 0xFF34D399),
            badge("models_15", "Enciclopedia", "Descubre 15 modelos distintos", totalModels, 15, 0xFFA78BFA),
            badge("models_35", "Maestro Pokédex", "Descubre 35 modelos distintos", totalModels, 35, 0xFFF59E0B),
            badge("first_rare", "Cazador Raro", "Captura un modelo Raro o superior", rarePlusCount, 1, 0xFFA78BFA),
            badge("first_epic", "Caza Épica", "Captura un modelo Épico o superior", epicPlusCount, 1, 0xFFF59E0B),
            badge("first_legendary", "Mito en el Aire", "Captura un modelo Legendario", legendaryCount, 1, 0xFFFB7185),
            badge("giants", "Gigantes del Cielo", "Captura un cuatrimotor (Quadjet)", quadjetCount, 1, 0xFFF59E0B),
            badge("dist_50", "Horizonte 50", "Detecta un avión a >= 50 km", maxDistKm.toInt(), 50, 0xFF22D3EE),
            badge("dist_150", "Ojo de Águila", "Detecta un avión a >= 150 km", maxDistKm.toInt(), 150, 0xFF38BDF8),
            badge("dist_250", "Antena DX", "Detecta un avión a >= 250 km", maxDistKm.toInt(), 250, 0xFFA78BFA),
            badge("fl400", "Estratósfera", "Capta un vuelo a >= 40.000 ft", maxAltFt, 40000, 0xFFA78BFA),
            badge("mach_club", "Vuelo Rápido", "Capta un avión a >= 500 kt", maxSpeedKt, 500, 0xFFF59E0B),
            badge("countries_5", "Fronteras Abiertas", "Capta 5 países distintos", distinctCountries, 5, 0xFF34D399),
            badge("airbus_fan", "Factoría Airbus", "Captura 3 modelos Airbus distintos", airbusModels, 3, 0xFF38BDF8),
            badge("boeing_fan", "Factoría Boeing", "Captura 3 modelos Boeing distintos", boeingModels, 3, 0xFF38BDF8),
            badge("emergency_7700", "Código 7700", "Detecta una emergencia real (7700/7600/7500)", emergencyCount, 1, 0xFFEF4444)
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
        val totalXp = aircraftXp + totalModels * 100 + unlockedCount * 75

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
            unlockedBadgeCount = unlockedCount
        )
    }

    private fun badge(
        id: String,
        title: String,
        description: String,
        current: Int,
        target: Int,
        accentHex: Long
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
            accentHex = accentHex
        )
    }
}
