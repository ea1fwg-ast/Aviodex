package com.aviodex.adsb.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

data class HexDbMeta(
    val registration: String,
    val manufacturer: String,
    val typeCode: String,
    val typeName: String,
    val operatorName: String,
    val photoUrlHint: String = ""
)

data class PhotoResult(
    val localPath: String,
    val credit: String
)

object AircraftEnricher {
    private val ALLOWED_HOSTS = setOf(
        "api.planespotters.net",
        "t.plnspttrs.net",
        "cdn.planespotters.net",
        "img.planespotters.net",
        "hexdb.io",
        "api.adsbdb.com",
        "image.airport-data.com",
        "airport-data.com"
    )
    private const val USER_AGENT = "AvioDex/2.1 (+https://github.com/antirez/sx1262-adsb)"
    private const val MAX_JSON_BYTES = 32 * 1024
    private const val MAX_IMAGE_BYTES = 1536 * 1024
    private val ICAO_REGEX = Regex("^[0-9A-F]{6}$")
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun tryBegin(icao: String): Boolean {
        if (!ICAO_REGEX.matches(icao)) return false
        return inFlight.add(icao)
    }

    fun finish(icao: String) {
        inFlight.remove(icao)
    }

    fun fetchHexDb(icao: String): HexDbMeta? {
        if (!ICAO_REGEX.matches(icao)) return null
        val hexMeta = fetchFromHexDbOrg(icao)
        if (hexMeta != null && hexMeta.operatorName.isNotEmpty() && hexMeta.typeCode.isNotEmpty()) {
            return hexMeta
        }
        val adsbMeta = fetchFromAdsbDb(icao)
        if (hexMeta == null) return adsbMeta
        if (adsbMeta == null) return hexMeta
        return HexDbMeta(
            registration = hexMeta.registration.ifEmpty { adsbMeta.registration },
            manufacturer = hexMeta.manufacturer.ifEmpty { adsbMeta.manufacturer },
            typeCode = hexMeta.typeCode.ifEmpty { adsbMeta.typeCode },
            typeName = hexMeta.typeName.ifEmpty { adsbMeta.typeName },
            operatorName = hexMeta.operatorName.ifEmpty { adsbMeta.operatorName },
            photoUrlHint = adsbMeta.photoUrlHint
        )
    }

    private fun fetchFromHexDbOrg(icao: String): HexDbMeta? {
        val jsonText = httpsGetText("https://hexdb.io/api/v1/aircraft/$icao") ?: return null
        return try {
            val obj = JSONObject(jsonText)
            val reg = sanitizeText(obj.optString("Registration", ""), 12)
            val mfr = sanitizeText(obj.optString("Manufacturer", ""), 40)
            val tCode = sanitizeText(obj.optString("ICAOTypeCode", ""), 8).uppercase()
            val tName = sanitizeText(obj.optString("Type", ""), 48)
            val owner = sanitizeText(obj.optString("RegisteredOwners", ""), 48)
            if (reg.isEmpty() && tCode.isEmpty() && tName.isEmpty()) null
            else HexDbMeta(reg, mfr, tCode, tName, owner)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFromAdsbDb(icao: String): HexDbMeta? {
        val jsonText = httpsGetText("https://api.adsbdb.com/v0/aircraft/$icao") ?: return null
        return try {
            val root = JSONObject(jsonText)
            val ac = root.optJSONObject("response")?.optJSONObject("aircraft") ?: return null
            val reg = sanitizeText(ac.optString("registration", ""), 12)
            val mfr = sanitizeText(ac.optString("manufacturer", ""), 40)
            val tCode = sanitizeText(ac.optString("icao_type", ""), 8).uppercase()
            val tName = sanitizeText(ac.optString("type", ""), 48)
            val owner = sanitizeText(ac.optString("registered_owner", ""), 48)
            val photoThumb = ac.optString("url_photo_thumbnail", "")
            val photoFull = ac.optString("url_photo", "")
            val hint = photoThumb.ifEmpty { photoFull }.let { if (it.startsWith("https://")) it else "" }
            if (reg.isEmpty() && tCode.isEmpty() && tName.isEmpty()) null
            else HexDbMeta(reg, mfr, tCode, tName, owner, hint)
        } catch (_: Exception) {
            null
        }
    }

    fun fetchPhoto(
        context: Context,
        icao: String,
        typeCode: String?,
        registration: String = "",
        fallbackUrl: String = ""
    ): PhotoResult? {
        if (!ICAO_REGEX.matches(icao)) return null
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val localFile = File(photosDir, "$icao.jpg")
        if (localFile.exists() && localFile.length() > 1024) {
            return PhotoResult(localFile.absolutePath, "Planespotters.net")
        }

        // 1. Try Planespotters by hex
        var result = tryPlanespottersUrl(
            "https://api.planespotters.net/pub/photos/hex/$icao",
            photosDir,
            localFile,
            typeCode,
            context
        )
        // 2. Fallback: Planespotters by registration
        if (result == null && registration.isNotBlank()) {
            val cleanReg = registration.trim().uppercase()
            val encoded = URLEncoder.encode(cleanReg, "UTF-8")
            result = tryPlanespottersUrl(
                "https://api.planespotters.net/pub/photos/reg/$encoded",
                photosDir,
                localFile,
                typeCode,
                context
            )
        }
        // 3. Fallback: Airport-Data URL from adsbdb.com
        if (result == null && fallbackUrl.startsWith("https://")) {
            val imgBytes = httpsGetBytes(fallbackUrl, MAX_IMAGE_BYTES)
            if (imgBytes != null && saveValidJpeg(imgBytes, photosDir, localFile, typeCode, context)) {
                result = PhotoResult(localFile.absolutePath, "Airport-Data.com")
            }
        }
        return result
    }

    private fun tryPlanespottersUrl(
        apiUrl: String,
        photosDir: File,
        localFile: File,
        typeCode: String?,
        context: Context
    ): PhotoResult? {
        val apiText = httpsGetText(apiUrl) ?: return null
        return try {
            val root = JSONObject(apiText)
            val arr = root.optJSONArray("photos") ?: return null
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            val thumbLarge = first.optJSONObject("thumbnail_large")?.optString("src", "") ?: ""
            val thumbSmall = first.optJSONObject("thumbnail")?.optString("src", "") ?: ""
            val imgUrl = thumbLarge.ifEmpty { thumbSmall }
            val photographer = sanitizeText(first.optString("photographer", ""), 40)
            val credit = if (photographer.isNotEmpty()) "$photographer · Planespotters.net" else "Planespotters.net"
            val imgBytes = httpsGetBytes(imgUrl, MAX_IMAGE_BYTES) ?: return null
            if (!saveValidJpeg(imgBytes, photosDir, localFile, typeCode, context)) return null
            PhotoResult(localFile.absolutePath, credit)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveValidJpeg(
        imgBytes: ByteArray,
        photosDir: File,
        localFile: File,
        typeCode: String?,
        context: Context
    ): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return false

        val tmp = File(photosDir, "${localFile.name}.tmp")
        tmp.writeBytes(imgBytes)
        if (!tmp.renameTo(localFile)) {
            localFile.writeBytes(imgBytes)
            tmp.delete()
        }

        if (!typeCode.isNullOrBlank()) {
            val cleanType = typeCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
            if (cleanType.isNotEmpty()) {
                val modelDir = File(context.filesDir, "model_photos").apply { mkdirs() }
                val modelFile = File(modelDir, "$cleanType.jpg")
                if (!modelFile.exists()) {
                    try {
                        modelFile.writeBytes(imgBytes)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return true
    }

    private fun httpsGetText(urlStr: String): String? {
        val bytes = httpsGetBytes(urlStr, MAX_JSON_BYTES) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun httpsGetBytes(urlStr: String, maxBytes: Int): ByteArray? {
        if (!NetworkGate.isOpen()) return null
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL(urlStr)
            if (url.protocol != "https" || url.host.lowercase() !in ALLOWED_HOSTS) return null
            conn = (url.openConnection() as? HttpsURLConnection) ?: return null
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json,image/jpeg,*/*")
            if (conn.responseCode != 200) {
                Log.w("AvioDexEnrich", "HTTP ${conn.responseCode} for $urlStr")
                return null
            }
            val contentLen = conn.contentLength
            if (contentLen > maxBytes) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    total += r
                    if (total > maxBytes) return null
                    out.write(buf, 0, r)
                }
                out.toByteArray()
            }
        } catch (e: Exception) {
            Log.w("AvioDexEnrich", "ERR $urlStr: ${e.javaClass.simpleName}: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun sanitizeText(raw: String, maxLen: Int): String {
        return raw.replace(Regex("[\\p{Cntrl}]"), "").trim().take(maxLen)
    }
}
