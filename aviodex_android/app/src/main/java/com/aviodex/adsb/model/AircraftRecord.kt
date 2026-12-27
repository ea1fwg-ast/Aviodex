package com.aviodex.adsb.model

import org.json.JSONObject

data class GeoPoint(
    val lat: Double,
    val lon: Double,
    val timestampMs: Long,
    val altFt: Int? = null
)

data class AircraftRecord(
    val icao: String,
    val country: String,
    val callsign: String,
    val seenCount: Int,
    val lastAltFt: Int?,
    val minAltFt: Int?,
    val maxAltFt: Int?,
    val lat: Double? = null,
    val lon: Double? = null,
    val groundSpeedKt: Int? = null,
    val trackDeg: Int? = null,
    val verticalRateFpm: Int? = null,
    val squawk: String = "",
    val emergencyState: Int = 0,
    val hadEmergency: Boolean = false,
    val maxSpeedKt: Int? = null,
    val maxDistanceKm: Double? = null,
    val trail: List<GeoPoint> = emptyList(),
    val registration: String = "",
    val typeCode: String = "",
    val modelName: String = "",
    val manufacturer: String = "",
    val operatorName: String = "",
    val photoPath: String? = null,
    val photoCredit: String = "",
    val photoUpdatedMs: Long = 0L,
    val routeCallsign: String = "",
    val originIata: String = "",
    val originIcao: String = "",
    val originCity: String = "",
    val originName: String = "",
    val destIata: String = "",
    val destIcao: String = "",
    val destCity: String = "",
    val destName: String = "",
    val seenAtNight: Boolean = false,
    val wasWatchlistHit: Boolean = false,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val isNewSession: Boolean = false
) {
    val isEmergency: Boolean
        get() = squawk == "7700" || squawk == "7600" || squawk == "7500" ||
            emergencyState in setOf(1, 4, 5)

    val emergencyCode: String
        get() = when {
            squawk == "7700" || squawk == "7600" || squawk == "7500" -> squawk
            emergencyState == 1 -> "7700"
            emergencyState == 4 -> "7600"
            emergencyState == 5 -> "7500"
            else -> ""
        }

    val hasCurrentRoute: Boolean
        get() = originIata.isNotEmpty() &&
            destIata.isNotEmpty() &&
            (routeCallsign.isEmpty() || callsign.isEmpty() || routeCallsign.equals(callsign, ignoreCase = true))

    val routeShort: String
        get() = if (originIata.isNotEmpty() && destIata.isNotEmpty()) "$originIata → $destIata" else ""
}

sealed class BleEvent {
    data class Packet(
        val icao: String,
        val country: String,
        val callsign: String,
        val altFt: Int?,
        val lat: Double?,
        val lon: Double?,
        val groundSpeedKt: Int?,
        val trackDeg: Int?,
        val isNewOnBoard: Boolean,
        val boardDexCount: Int,
        val batteryPct: Int,
        val verticalRateFpm: Int? = null,
        val squawk: String = "",
        val emergencyState: Int = 0
    ) : BleEvent()

    data class DexEntry(
        val icao: String,
        val country: String,
        val callsign: String,
        val count: Int,
        val altFt: Int?
    ) : BleEvent()

    data class SyncEnd(
        val boardDexCount: Int,
        val batteryPct: Int
    ) : BleEvent()
}

object BlePacketParser {
    private const val MAX_PAYLOAD_BYTES = 512
    private val ICAO_REGEX = Regex("^[0-9A-F]{6}$")
    private val CC_REGEX = Regex("^[A-Z-]{2}$")
    private val CALLSIGN_CLEAN_REGEX = Regex("[^A-Z0-9 ]")
    private val SQUAWK_REGEX = Regex("^[0-7]{4}$")

    fun parse(rawBytes: ByteArray): BleEvent? {
        if (rawBytes.isEmpty() || rawBytes.size > MAX_PAYLOAD_BYTES) return null
        val text = rawBytes.toString(Charsets.UTF_8).trim()
        if (!text.startsWith("{") || !text.endsWith("}")) return null

        return try {
            val obj = JSONObject(text)
            when (obj.optString("t", "")) {
                "pkt" -> {
                    val icao = obj.optString("icao", "").uppercase()
                    if (!ICAO_REGEX.matches(icao)) return null
                    val ccRaw = obj.optString("cc", "--").uppercase()
                    val cc = if (CC_REGEX.matches(ccRaw)) ccRaw else "--"
                    val cs = sanitizeCallsign(obj.optString("cs", ""))
                    val hasAlt = obj.optInt("has_alt", 0) == 1
                    val alt = if (hasAlt) obj.optInt("alt", 0).coerceIn(-2000, 65000) else null
                    val lat = if (obj.has("lat")) obj.optDouble("lat", Double.NaN).takeIf { it.isFinite() && it in -90.0..90.0 } else null
                    val lon = if (obj.has("lon")) obj.optDouble("lon", Double.NaN).takeIf { it.isFinite() && it in -180.0..180.0 } else null
                    val validPos = lat != null && lon != null
                    val gs = if (obj.has("gs")) obj.optInt("gs", -1).takeIf { it in 0..1500 } else null
                    val trk = if (obj.has("trk")) obj.optInt("trk", -1).takeIf { it in 0..359 } else null
                    val vr = if (obj.has("vr")) obj.optInt("vr", Int.MIN_VALUE).takeIf { it in -20000..20000 } else null
                    val sqRaw = obj.optString("sq", "").trim()
                    val sq = if (SQUAWK_REGEX.matches(sqRaw)) sqRaw else ""
                    val emg = obj.optInt("emg", 0).coerceIn(0, 6)
                    val isNew = obj.optInt("new", 0) == 1
                    val dex = obj.optInt("dex", 0).coerceIn(0, 10000)
                    val bat = obj.optInt("bat", 0).coerceIn(0, 100)
                    BleEvent.Packet(
                        icao = icao,
                        country = cc,
                        callsign = cs,
                        altFt = alt,
                        lat = if (validPos) lat else null,
                        lon = if (validPos) lon else null,
                        groundSpeedKt = gs,
                        trackDeg = trk,
                        isNewOnBoard = isNew,
                        boardDexCount = dex,
                        batteryPct = bat,
                        verticalRateFpm = vr,
                        squawk = sq,
                        emergencyState = emg
                    )
                }
                "dex" -> {
                    val icao = obj.optString("icao", "").uppercase()
                    if (!ICAO_REGEX.matches(icao)) return null
                    val ccRaw = obj.optString("cc", "--").uppercase()
                    val cc = if (CC_REGEX.matches(ccRaw)) ccRaw else "--"
                    val cs = sanitizeCallsign(obj.optString("cs", ""))
                    val cnt = obj.optInt("cnt", 1).coerceIn(1, 1_000_000)
                    val rawAlt = obj.optInt("alt", 0)
                    val alt = if (rawAlt != 0) rawAlt.coerceIn(-2000, 65000) else null
                    BleEvent.DexEntry(icao, cc, cs, cnt, alt)
                }
                "sync_end" -> {
                    val dex = obj.optInt("dex", 0).coerceIn(0, 10000)
                    val bat = obj.optInt("bat", 0).coerceIn(0, 100)
                    BleEvent.SyncEnd(dex, bat)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitizeCallsign(raw: String): String {
        return raw.uppercase()
            .replace(CALLSIGN_CLEAN_REGEX, "")
            .trim()
            .take(8)
    }
}
