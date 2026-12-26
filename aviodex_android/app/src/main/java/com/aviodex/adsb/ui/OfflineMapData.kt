package com.aviodex.adsb.ui

import android.content.Context
import java.io.BufferedInputStream
import java.io.DataInputStream

class MapPolygon(
    val minLat: Float,
    val maxLat: Float,
    val minLon: Float,
    val maxLon: Float,
    val lats: FloatArray,
    val lons: FloatArray
)

data class AirportPin(
    val code: String,
    val lat: Double,
    val lon: Double
)

object OfflineMapLoader {
    @Volatile
    private var cached: List<MapPolygon>? = null

    val airports: List<AirportPin> = listOf(
        AirportPin("MAD", 40.4719, -3.5626),
        AirportPin("BCN", 41.2974, 2.0833),
        AirportPin("PMI", 39.5517, 2.7388),
        AirportPin("AGP", 36.6749, -4.4991),
        AirportPin("ALC", 38.2822, -0.5582),
        AirportPin("VLC", 39.4893, -0.4816),
        AirportPin("SVQ", 37.4180, -5.8931),
        AirportPin("BIO", 43.3011, -2.9106),
        AirportPin("SCQ", 42.8963, -8.4151),
        AirportPin("OVD", 43.5636, -6.0346),
        AirportPin("ZAZ", 41.6662, -1.0416),
        AirportPin("GRX", 37.1887, -3.7774),
        AirportPin("IBZ", 38.8729, 1.3731),
        AirportPin("MAH", 39.8626, 4.2186),
        AirportPin("LPA", 27.9319, -15.3866),
        AirportPin("TFS", 28.0445, -16.5725),
        AirportPin("ACE", 28.9455, -13.6052),
        AirportPin("LIS", 38.7813, -9.1359),
        AirportPin("OPO", 41.2481, -8.6814),
        AirportPin("FAO", 37.0144, -7.9659),
        AirportPin("CDG", 49.0097, 2.5479),
        AirportPin("ORY", 48.7262, 2.3652),
        AirportPin("LHR", 51.4700, -0.4543),
        AirportPin("LGW", 51.1537, -0.1821),
        AirportPin("FRA", 50.0379, 8.5622),
        AirportPin("MUC", 48.3537, 11.7750),
        AirportPin("AMS", 52.3105, 4.7683),
        AirportPin("FCO", 41.8003, 12.2389),
        AirportPin("MXP", 45.6301, 8.7255),
        AirportPin("ZRH", 47.4582, 8.5555),
        AirportPin("BRU", 50.9010, 4.4844),
        AirportPin("DUB", 53.4264, -6.2499),
        AirportPin("CMN", 33.3675, -7.5899)
    )

    fun load(context: Context): List<MapPolygon> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val result = ArrayList<MapPolygon>(1200)
            try {
                context.assets.open("map_vector.bin").use { raw ->
                    DataInputStream(BufferedInputStream(raw, 16384)).use { dis ->
                        val magic = ByteArray(4)
                        dis.readFully(magic)
                        if (magic[0] != 'A'.code.toByte() || magic[1] != 'V'.code.toByte() ||
                            magic[2] != 'M'.code.toByte() || magic[3] != '1'.code.toByte()
                        ) {
                            return emptyList()
                        }
                        val polyCount = dis.readInt()
                        if (polyCount <= 0 || polyCount > 10000) return emptyList()
                        for (i in 0 until polyCount) {
                            val minLat = dis.readShort() / 100f
                            val maxLat = dis.readShort() / 100f
                            val minLon = dis.readShort() / 100f
                            val maxLon = dis.readShort() / 100f
                            val vCount = dis.readUnsignedShort()
                            if (vCount < 3 || vCount > 20000) return emptyList()
                            val lats = FloatArray(vCount)
                            val lons = FloatArray(vCount)
                            for (v in 0 until vCount) {
                                lats[v] = dis.readShort() / 100f
                                lons[v] = dis.readShort() / 100f
                            }
                            result.add(MapPolygon(minLat, maxLat, minLon, maxLon, lats, lons))
                        }
                    }
                }
            } catch (_: Exception) {
                return emptyList()
            }
            cached = result
            return result
        }
    }
}
