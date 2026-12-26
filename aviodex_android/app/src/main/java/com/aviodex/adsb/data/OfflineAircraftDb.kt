package com.aviodex.adsb.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.DataInputStream

data class OfflineMatch(
    val registration: String,
    val typeCode: String
)

object OfflineAircraftDb {
    private const val RECORD_BYTES = 12

    @Volatile
    private var loaded = false
    private var types: Array<String> = emptyArray()
    private var recordCount = 0
    private var table: ByteArray = ByteArray(0)

    fun preload(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                context.assets.open("aircraft_db.bin").use { raw ->
                    DataInputStream(BufferedInputStream(raw, 32768)).use { dis ->
                        val magic = ByteArray(4)
                        dis.readFully(magic)
                        if (magic[0] != 'A'.code.toByte() || magic[1] != 'V'.code.toByte() ||
                            magic[2] != 'D'.code.toByte() || magic[3] != '1'.code.toByte()
                        ) {
                            return
                        }
                        val typeCount = dis.readUnsignedShort()
                        if (typeCount <= 0 || typeCount > 65534) return
                        val typeList = Array(typeCount) { "" }
                        for (i in 0 until typeCount) {
                            val len = dis.readUnsignedByte()
                            val buf = ByteArray(len)
                            dis.readFully(buf)
                            typeList[i] = buf.toString(Charsets.US_ASCII)
                        }
                        val count = dis.readInt()
                        if (count <= 0 || count > 2_000_000) return
                        val bytes = ByteArray(count * RECORD_BYTES)
                        dis.readFully(bytes)
                        types = typeList
                        recordCount = count
                        table = bytes
                        loaded = true
                    }
                }
            } catch (_: Exception) {
                loaded = false
            }
        }
    }

    fun lookup(icaoHex: String): OfflineMatch? {
        if (!loaded || recordCount == 0 || icaoHex.length != 6) return null
        val target = icaoHex.toIntOrNull(16) ?: return null
        var lo = 0
        var hi = recordCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val off = mid * RECORD_BYTES
            val icao = ((table[off].toInt() and 0xFF) shl 16) or
                ((table[off + 1].toInt() and 0xFF) shl 8) or
                (table[off + 2].toInt() and 0xFF)
            when {
                icao < target -> lo = mid + 1
                icao > target -> hi = mid - 1
                else -> {
                    val tIdx = ((table[off + 3].toInt() and 0xFF) shl 8) or
                        (table[off + 4].toInt() and 0xFF)
                    val tCode = if (tIdx in types.indices) types[tIdx] else ""
                    var regLen = 0
                    while (regLen < 7 && table[off + 5 + regLen].toInt() != 0) regLen++
                    val reg = String(table, off + 5, regLen, Charsets.US_ASCII)
                    return OfflineMatch(registration = reg, typeCode = tCode)
                }
            }
        }
        return null
    }
}
