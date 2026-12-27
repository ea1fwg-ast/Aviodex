package com.aviodex.adsb.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

data class HexDbMeta(
    val registration: String,
    val manufacturer: String,
    val typeCode: String,
    val typeName: String,
    val operatorName: String,
    val photoUrlHint: String = "",
    val photoThumbHint: String = ""
)

data class PhotoResult(
    val localPath: String,
    val credit: String,
    val updatedMs: Long = System.currentTimeMillis()
)

data class FlightRouteMeta(
    val callsign: String,
    val originIata: String,
    val originIcao: String,
    val originCity: String,
    val originName: String,
    val destIata: String,
    val destIcao: String,
    val destCity: String,
    val destName: String,
    val airlineName: String = ""
)

private data class AirportInfo(
    val iata: String,
    val icao: String,
    val city: String,
    val name: String
)

data class LiveHexIdentity(
    val callsign: String,
    val registration: String = "",
    val typeCode: String = ""
)

object AircraftEnricher {
    private val ALLOWED_HOSTS = setOf(
        "api.planespotters.net",
        "t.plnspttrs.net",
        "cdn.planespotters.net",
        "img.planespotters.net",
        "hexdb.io",
        "api.adsbdb.com",
        "api.adsb.lol",
        "api.airplanes.live",
        "airport-data.com",
        "www.airport-data.com",
        "image.airport-data.com"
    )
    private const val USER_AGENT = "AvioDex/2.7 (+https://github.com/ea1fwg-ast/Aviodex)"
    private const val MAX_JSON_BYTES = 48 * 1024
    private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_REDIRECTS = 2
    private const val MAX_AIRPORT_CACHE = 256
    private val ICAO_REGEX = Regex("^[0-9A-F]{6}$")
    private val CALLSIGN_ROUTE_REGEX = Regex("^[A-Z0-9]{3,8}$")
    private val IATA_REGEX = Regex("^[A-Z]{3}$")
    private val AIRPORT_DATA_ID_REGEX = Regex("/([0-9]{5,12})\\.jpg(?:\\?.*)?$")
    private val inFlightPhoto = ConcurrentHashMap.newKeySet<String>()
    private val inFlightRoute = ConcurrentHashMap.newKeySet<String>()
    private val airportCache = ConcurrentHashMap<String, AirportInfo>()

    fun tryBegin(icao: String): Boolean = tryBeginPhoto(icao)

    fun finish(icao: String) = finishPhoto(icao)

    fun tryBeginPhoto(icao: String): Boolean {
        if (!ICAO_REGEX.matches(icao)) return false
        return inFlightPhoto.add(icao)
    }

    fun finishPhoto(icao: String) {
        inFlightPhoto.remove(icao)
    }

    fun tryBeginRoute(key: String): Boolean {
        if (key.isBlank()) return false
        return inFlightRoute.add(key)
    }

    fun finishRoute(key: String) {
        inFlightRoute.remove(key)
    }

    suspend fun fetchHexDb(icao: String): HexDbMeta? {
        if (!ICAO_REGEX.matches(icao)) return null
        val hexMeta = fetchFromHexDbOrg(icao)
        val adsbMeta = if (
            hexMeta == null ||
            hexMeta.operatorName.isEmpty() ||
            hexMeta.typeCode.isEmpty() ||
            hexMeta.registration.isEmpty()
        ) {
            fetchFromAdsbDb(icao)
        } else {
            null
        }
        if (hexMeta == null) return adsbMeta
        if (adsbMeta == null) return hexMeta
        return HexDbMeta(
            registration = hexMeta.registration.ifEmpty { adsbMeta.registration },
            manufacturer = hexMeta.manufacturer.ifEmpty { adsbMeta.manufacturer },
            typeCode = hexMeta.typeCode.ifEmpty { adsbMeta.typeCode },
            typeName = hexMeta.typeName.ifEmpty { adsbMeta.typeName },
            operatorName = hexMeta.operatorName.ifEmpty { adsbMeta.operatorName },
            photoUrlHint = adsbMeta.photoUrlHint,
            photoThumbHint = adsbMeta.photoThumbHint
        )
    }

    private suspend fun fetchFromHexDbOrg(icao: String): HexDbMeta? {
        val jsonText = httpsGetText("https://hexdb.io/api/v1/aircraft/$icao") ?: return null
        return try {
            val obj = JSONObject(jsonText)
            val reg = sanitizeText(obj.optString("Registration", ""), 12)
            val mfr = sanitizeText(obj.optString("Manufacturer", ""), 40)
            val tCode = sanitizeText(obj.optString("ICAOTypeCode", ""), 8).uppercase(Locale.ROOT)
            val tName = sanitizeText(obj.optString("Type", ""), 48)
            val owner = sanitizeText(obj.optString("RegisteredOwners", ""), 48)
            if (reg.isEmpty() && tCode.isEmpty() && tName.isEmpty()) null
            else HexDbMeta(reg, mfr, tCode, tName, owner)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchFromAdsbDb(icao: String): HexDbMeta? {
        val jsonText = httpsGetText("https://api.adsbdb.com/v0/aircraft/$icao") ?: return null
        return try {
            val root = JSONObject(jsonText)
            val ac = root.optJSONObject("response")?.optJSONObject("aircraft") ?: return null
            val reg = sanitizeText(ac.optString("registration", ""), 12)
            val mfr = sanitizeText(ac.optString("manufacturer", ""), 40)
            val tCode = sanitizeText(ac.optString("icao_type", ""), 8).uppercase(Locale.ROOT)
            val tName = sanitizeText(ac.optString("type", ""), 48)
            val owner = sanitizeText(ac.optString("registered_owner", ""), 48)
            val photoFull = ac.optString("url_photo", "").trim().takeIf { it.startsWith("https://") } ?: ""
            val photoThumb = ac.optString("url_photo_thumbnail", "").trim().takeIf { it.startsWith("https://") } ?: ""
            if (reg.isEmpty() && tCode.isEmpty() && tName.isEmpty() && photoFull.isEmpty() && photoThumb.isEmpty()) null
            else HexDbMeta(reg, mfr, tCode, tName, owner, photoFull, photoThumb)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchPhoto(
        context: Context,
        icao: String,
        typeCode: String?,
        registration: String = "",
        fallbackUrls: List<String> = emptyList(),
        forceRefresh: Boolean = false
    ): PhotoResult? {
        if (!ICAO_REGEX.matches(icao)) return null
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val localFile = File(photosDir, "$icao.jpg")
        if (!forceRefresh && localFile.exists() && localFile.length() > 1024) {
            return PhotoResult(localFile.absolutePath, "", localFile.lastModified())
        }

        // 1. Planespotters by ICAO hex (exact airframe)
        var result = tryPlanespottersUrl(
            "https://api.planespotters.net/pub/photos/hex/$icao",
            photosDir,
            localFile,
            typeCode,
            context
        )

        // 2. Planespotters by registration (exact airframe)
        if (result == null && registration.isNotBlank()) {
            val cleanReg = registration.trim().uppercase(Locale.ROOT)
            val encoded = URLEncoder.encode(cleanReg, "UTF-8")
            result = tryPlanespottersUrl(
                "https://api.planespotters.net/pub/photos/reg/$encoded",
                photosDir,
                localFile,
                typeCode,
                context
            )
        }

        // 3. ADSBdb hints (full-res image.airport-data.com first, then thumbnail)
        val candidateUrls = fallbackUrls.filter { it.startsWith("https://") }.toMutableList()
        if (result == null && candidateUrls.isEmpty()) {
            val adsb = fetchFromAdsbDb(icao)
            if (adsb != null) {
                if (adsb.photoUrlHint.isNotEmpty()) candidateUrls.add(adsb.photoUrlHint)
                if (adsb.photoThumbHint.isNotEmpty() && adsb.photoThumbHint != adsb.photoUrlHint) {
                    candidateUrls.add(adsb.photoThumbHint)
                }
            }
        }
        if (result == null) {
            for (url in candidateUrls.distinct()) {
                val imgBytes = httpsGetBytes(url, MAX_IMAGE_BYTES)
                if (imgBytes != null) {
                    val savedMs = saveValidJpeg(imgBytes, photosDir, localFile, typeCode, context)
                    if (savedMs != null) {
                        result = PhotoResult(localFile.absolutePath, "Airport-Data.com", savedMs)
                        break
                    }
                }
            }
        }

        // 4. Airport-Data direct API (tries derived full-res image first, then thumbnail)
        if (result == null) {
            result = tryAirportDataDirect(icao, photosDir, localFile, typeCode, context)
        }

        return result
    }

    private suspend fun tryPlanespottersUrl(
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
            val savedMs = saveValidJpeg(imgBytes, photosDir, localFile, typeCode, context) ?: return null
            PhotoResult(localFile.absolutePath, credit, savedMs)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryAirportDataDirect(
        icao: String,
        photosDir: File,
        localFile: File,
        typeCode: String?,
        context: Context
    ): PhotoResult? {
        val apiText = httpsGetText("https://airport-data.com/api/ac_thumb.json?m=$icao&n=1") ?: return null
        return try {
            val root = JSONObject(apiText)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val first = data.getJSONObject(0)
            val thumbUrl = first.optString("image", "").trim()
            val photographer = sanitizeText(first.optString("photographer", ""), 40)
            val credit = if (photographer.isNotEmpty()) "$photographer · Airport-Data.com" else "Airport-Data.com"

            val urlsToTry = mutableListOf<String>()
            val idMatch = AIRPORT_DATA_ID_REGEX.find(thumbUrl)
            if (idMatch != null) {
                urlsToTry.add("https://image.airport-data.com/aircraft/${idMatch.groupValues[1]}.jpg")
            }
            if (thumbUrl.startsWith("https://")) {
                urlsToTry.add(thumbUrl)
            }
            for (u in urlsToTry) {
                val imgBytes = httpsGetBytes(u, MAX_IMAGE_BYTES) ?: continue
                val savedMs = saveValidJpeg(imgBytes, photosDir, localFile, typeCode, context)
                if (savedMs != null) {
                    return PhotoResult(localFile.absolutePath, credit, savedMs)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchLiveCallsignByHex(icao: String): LiveHexIdentity? {
        if (!ICAO_REGEX.matches(icao)) return null
        val lower = icao.lowercase(Locale.ROOT)
        val fromLol = parseLiveHexJson(
            httpsGetText("https://api.adsb.lol/v2/hex/$lower", connectTimeoutMs = 4000, readTimeoutMs = 4500)
        )
        if (fromLol != null) return fromLol
        return parseLiveHexJson(
            httpsGetText("https://api.airplanes.live/v2/hex/$lower", connectTimeoutMs = 4000, readTimeoutMs = 4500)
        )
    }

    private fun parseLiveHexJson(jsonText: String?): LiveHexIdentity? {
        if (jsonText.isNullOrBlank()) return null
        return try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("ac") ?: return null
            if (arr.length() == 0) return null
            val ac = arr.getJSONObject(0)
            val rawFlight = optCleanString(ac, "flight", 12).uppercase(Locale.ROOT).replace(" ", "")
            if (!CALLSIGN_ROUTE_REGEX.matches(rawFlight)) return null
            val letters = rawFlight.count { it in 'A'..'Z' }
            val digits = rawFlight.count { it in '0'..'9' }
            if (letters < 2 || (letters < 3 && digits == 0)) return null
            val reg = optCleanString(ac, "r", 12).uppercase(Locale.ROOT)
            val tCode = optCleanString(ac, "t", 8).uppercase(Locale.ROOT)
            LiveHexIdentity(callsign = rawFlight, registration = reg, typeCode = tCode)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchRoute(callsign: String): FlightRouteMeta? {
        val clean = callsign.trim().uppercase(Locale.ROOT).replace(" ", "")
        if (!CALLSIGN_ROUTE_REGEX.matches(clean)) return null
        // Must contain at least 3 letters (airline/callsign prefix) or mix of letters & digits
        val letters = clean.count { it in 'A'..'Z' }
        val digits = clean.count { it in '0'..'9' }
        if (letters < 2 || (letters < 3 && digits == 0)) return null

        val primary = fetchRouteFromAdsbDb(clean)
        if (primary != null) return primary
        return fetchRouteFromHexDb(clean)
    }

    private suspend fun fetchRouteFromAdsbDb(callsign: String): FlightRouteMeta? {
        val jsonText = httpsGetText("https://api.adsbdb.com/v0/callsign/$callsign", connectTimeoutMs = 4500, readTimeoutMs = 5000) ?: return null
        return try {
            val root = JSONObject(jsonText)
            val fr = root.optJSONObject("response")?.optJSONObject("flightroute") ?: return null
            val origin = fr.optJSONObject("origin") ?: return null
            val dest = fr.optJSONObject("destination") ?: return null
            val airline = fr.optJSONObject("airline")

            val oIata = optCleanString(origin, "iata_code", 4).uppercase(Locale.ROOT)
            val oIcao = optCleanString(origin, "icao_code", 4).uppercase(Locale.ROOT)
            val oCity = optCleanString(origin, "municipality", 32)
            val oName = optCleanString(origin, "name", 64)

            val dIata = optCleanString(dest, "iata_code", 4).uppercase(Locale.ROOT)
            val dIcao = optCleanString(dest, "icao_code", 4).uppercase(Locale.ROOT)
            val dCity = optCleanString(dest, "municipality", 32)
            val dName = optCleanString(dest, "name", 64)

            val opName = if (airline != null) optCleanString(airline, "name", 48) else ""
            if (oIata.isEmpty() || dIata.isEmpty()) return null
            FlightRouteMeta(
                callsign = callsign,
                originIata = oIata,
                originIcao = oIcao,
                originCity = oCity,
                originName = oName,
                destIata = dIata,
                destIcao = dIcao,
                destCity = dCity,
                destName = dName,
                airlineName = opName
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchRouteFromHexDb(callsign: String): FlightRouteMeta? {
        val jsonText = httpsGetText("https://hexdb.io/api/v1/route/iata/$callsign", connectTimeoutMs = 4500, readTimeoutMs = 5000) ?: return null
        return try {
            val obj = JSONObject(jsonText)
            val routeStr = sanitizeText(obj.optString("route", ""), 24).uppercase(Locale.ROOT)
            val parts = routeStr.split('-').map { it.trim() }
            if (parts.size < 2) return null
            val oIata = parts.first()
            val dIata = parts.last()
            if (!IATA_REGEX.matches(oIata) || !IATA_REGEX.matches(dIata)) return null
            val oInfo = resolveAirportCached(oIata)
            val dInfo = resolveAirportCached(dIata)
            FlightRouteMeta(
                callsign = callsign,
                originIata = oIata,
                originIcao = oInfo?.icao ?: "",
                originCity = oInfo?.city ?: "",
                originName = oInfo?.name ?: "",
                destIata = dIata,
                destIcao = dInfo?.icao ?: "",
                destCity = dInfo?.city ?: "",
                destName = dInfo?.name ?: ""
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun resolveAirportCached(iata: String): AirportInfo? {
        if (!IATA_REGEX.matches(iata)) return null
        airportCache[iata]?.let { return it }
        val jsonText = httpsGetText("https://hexdb.io/api/v1/airport/iata/$iata", connectTimeoutMs = 4500, readTimeoutMs = 5000) ?: return null
        return try {
            val o = JSONObject(jsonText)
            val info = AirportInfo(
                iata = iata,
                icao = sanitizeText(o.optString("icao", ""), 4).uppercase(Locale.ROOT),
                city = sanitizeText(o.optString("region_name", ""), 32).substringBefore(','),
                name = sanitizeText(o.optString("airport", ""), 64)
            )
            if (airportCache.size >= MAX_AIRPORT_CACHE) {
                airportCache.clear()
            }
            airportCache[iata] = info
            info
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
    ): Long? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        val nowMs = System.currentTimeMillis()
        val tmp = File(photosDir, "${localFile.name}.tmp")
        tmp.writeBytes(imgBytes)
        if (!tmp.renameTo(localFile)) {
            localFile.writeBytes(imgBytes)
            tmp.delete()
        }
        localFile.setLastModified(nowMs)

        if (!typeCode.isNullOrBlank()) {
            val cleanType = typeCode.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]"), "")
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
        return nowMs
    }

    private suspend fun httpsGetText(
        urlStr: String,
        connectTimeoutMs: Int = 6000,
        readTimeoutMs: Int = 7000
    ): String? {
        val bytes = httpsGetBytes(urlStr, MAX_JSON_BYTES, connectTimeoutMs, readTimeoutMs) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private suspend fun httpsGetBytes(
        urlStr: String,
        maxBytes: Int,
        connectTimeoutMs: Int = 6000,
        readTimeoutMs: Int = 7000
    ): ByteArray? {
        for (attempt in 0..1) {
            if (!NetworkGate.isOpen()) return null
            val outcome = httpsGetBytesOnce(urlStr, maxBytes, connectTimeoutMs, readTimeoutMs)
            if (outcome.bytes != null) return outcome.bytes
            if (!outcome.retryable || attempt == 1) return null
            delay(250L)
        }
        return null
    }

    private data class FetchOutcome(val bytes: ByteArray?, val retryable: Boolean)

    private fun httpsGetBytesOnce(
        startUrl: String,
        maxBytes: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): FetchOutcome {
        var currentUrl = validateAllowedUrl(startUrl) ?: return FetchOutcome(null, false)
        for (hop in 0..MAX_REDIRECTS) {
            if (!NetworkGate.isOpen()) return FetchOutcome(null, false)
            var conn: HttpsURLConnection? = null
            try {
                conn = (currentUrl.openConnection() as? HttpsURLConnection)
                    ?: return FetchOutcome(null, false)
                conn.instanceFollowRedirects = false
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "application/json,image/jpeg,*/*")
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty() || hop == MAX_REDIRECTS) {
                        return FetchOutcome(null, false)
                    }
                    val resolved = URL(currentUrl, location).toString()
                    currentUrl = validateAllowedUrl(resolved) ?: return FetchOutcome(null, false)
                    continue
                }
                if (code == 502 || code == 503 || code == 504) {
                    Log.w("AvioDexEnrich", "HTTP $code (retryable) for $currentUrl")
                    return FetchOutcome(null, true)
                }
                if (code != 200) {
                    Log.w("AvioDexEnrich", "HTTP $code for $currentUrl")
                    return FetchOutcome(null, false)
                }
                val contentLen = conn.contentLength
                if (contentLen > maxBytes) return FetchOutcome(null, false)
                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > maxBytes) return FetchOutcome(null, false)
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                }
                return FetchOutcome(bytes, false)
            } catch (e: IOException) {
                Log.w("AvioDexEnrich", "IO ERR $currentUrl: ${e.javaClass.simpleName}: ${e.message}")
                return FetchOutcome(null, true)
            } catch (e: Exception) {
                Log.w("AvioDexEnrich", "ERR $currentUrl: ${e.javaClass.simpleName}: ${e.message}")
                return FetchOutcome(null, false)
            } finally {
                conn?.disconnect()
            }
        }
        return FetchOutcome(null, false)
    }

    private fun validateAllowedUrl(rawUrl: String): URL? {
        return try {
            val url = URL(rawUrl)
            if (!url.protocol.equals("https", ignoreCase = true)) return null
            if (url.userInfo != null) return null
            if (url.host.lowercase(Locale.ROOT) !in ALLOWED_HOSTS) {
                Log.w("AvioDexEnrich", "BLOCKED non-allowlisted host: ${url.host}")
                return null
            }
            url
        } catch (_: Exception) {
            null
        }
    }

    private fun optCleanString(obj: JSONObject, key: String, maxLen: Int): String {
        if (obj.isNull(key)) return ""
        val raw = obj.optString(key, "")
        if (raw.equals("null", ignoreCase = true)) return ""
        return sanitizeText(raw, maxLen)
    }

    private fun sanitizeText(raw: String, maxLen: Int): String {
        return raw.replace(Regex("[\\p{Cntrl}]"), "").trim().take(maxLen)
    }
}
