package com.aviodex.adsb.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.aviodex.adsb.ui.tr
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class UpdateInfo(
    val latestVersion: String,
    val releaseUrl: String,
    val apkAssetName: String = "",
    val apkDownloadUrl: String = "",
    val apkSizeBytes: Long = 0L,
    val expectedSha256: String = "",
    val sha256AssetUrl: String = ""
)

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(val progressPct: Int) : UpdateDownloadState()
    data object Verifying : UpdateDownloadState()
    data class ReadyToInstall(
        val apkFile: File,
        val needsUnknownSourcesPermission: Boolean = false
    ) : UpdateDownloadState()
    data class Error(val message: String) : UpdateDownloadState()
}

enum class InstallLaunchResult {
    LAUNCHED_INSTALLER,
    NEEDS_UNKNOWN_SOURCES_PERMISSION,
    FAILED
}

object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/ea1fwg-ast/Aviodex/releases/latest"
    private const val ALLOWED_RELEASE_PREFIX = "https://github.com/ea1fwg-ast/Aviodex/releases/"
    private const val ALLOWED_DOWNLOAD_PREFIX = "https://github.com/ea1fwg-ast/Aviodex/releases/download/"
    private val ALLOWED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )
    private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
    private const val MAX_RESPONSE_BYTES = 64 * 1024
    private const val MAX_SHA_FILE_BYTES = 8 * 1024
    private const val MAX_APK_BYTES = 25L * 1024L * 1024L
    private const val MIN_APK_BYTES = 100_000L
    private const val MAX_REDIRECTS = 3
    private const val UPDATES_SUBDIR = "updates"

    fun checkLatestRelease(
        context: Context,
        overrideInstalledVersion: String? = null
    ): UpdateInfo? {
        if (!NetworkGate.isOpen()) return null
        val installed = overrideInstalledVersion?.trim()?.removePrefix("v")?.removePrefix("V")
            ?: getInstalledVersion(context)
            ?: return null
        return try {
            val conn = openAllowedHttps(API_URL, connectTimeoutMs = 5_000, readTimeoutMs = 5_000, accept = "application/vnd.github+json")
            try {
                val body = readBoundedUtf8(conn, MAX_RESPONSE_BYTES) ?: return null
                val json = JSONObject(body)
                if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                    return null
                }
                val tag = json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                val htmlUrl = json.optString("html_url", "").trim()
                if (tag.isEmpty() || !htmlUrl.startsWith(ALLOWED_RELEASE_PREFIX)) return null
                if (!isNewerSemver(tag, installed)) {
                    cleanupOldUpdates(context)
                    return null
                }

                var apkName = ""
                var apkUrl = ""
                var apkSize = 0L
                var apkDigestSha256 = ""
                var sha256AssetUrl = ""

                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "").trim()
                        val downloadUrl = asset.optString("browser_download_url", "").trim()
                        val size = asset.optLong("size", 0L)
                        if (!downloadUrl.startsWith(ALLOWED_DOWNLOAD_PREFIX)) continue

                        if (name.equals("SHA256SUMS.txt", ignoreCase = true) && size in 1..MAX_SHA_FILE_BYTES) {
                            sha256AssetUrl = downloadUrl
                        } else if (
                            apkUrl.isEmpty() &&
                            name.startsWith("AvioDex-", ignoreCase = true) &&
                            name.endsWith("-release.apk", ignoreCase = true) &&
                            !name.contains("unsigned", ignoreCase = true) &&
                            !name.contains("debug", ignoreCase = true) &&
                            size in MIN_APK_BYTES..MAX_APK_BYTES
                        ) {
                            apkName = name
                            apkUrl = downloadUrl
                            apkSize = size
                            val rawDigest = asset.optString("digest", "").trim()
                            if (rawDigest.startsWith("sha256:", ignoreCase = true)) {
                                val candidate = rawDigest.substring(7).trim()
                                if (SHA256_REGEX.matches(candidate)) {
                                    apkDigestSha256 = candidate.lowercase(Locale.ROOT)
                                }
                            }
                        }
                    }
                }

                UpdateInfo(
                    latestVersion = tag,
                    releaseUrl = htmlUrl,
                    apkAssetName = apkName,
                    apkDownloadUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    expectedSha256 = apkDigestSha256,
                    sha256AssetUrl = sha256AssetUrl
                )
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun downloadAndVerifyApk(
        context: Context,
        update: UpdateInfo,
        enforceSameSignature: Boolean = true,
        enforceVersionUpgrade: Boolean = true,
        onProgress: (Int) -> Unit = {},
        onVerifying: () -> Unit = {}
    ): Result<File> {
        if (!NetworkGate.isOpen()) {
            return Result.failure(IllegalStateException(tr("Puerta de red cerrada", "Network gate closed")))
        }
        if (!update.apkDownloadUrl.startsWith(ALLOWED_DOWNLOAD_PREFIX)) {
            return Result.failure(SecurityException(tr("URL de descarga no permitida", "Download URL not allowed")))
        }

        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR)
        cleanupOldUpdates(context)
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return Result.failure(IOException(tr("No se pudo crear caché temporal", "Failed to create temporary cache")))
        }

        val tmpFile = File(updatesDir, "aviodex_update.apk.tmp")
        var finalFile: File? = null
        return try {
            val expectedHex = resolveExpectedSha256(update)
                ?: return Result.failure(SecurityException(tr("Falta suma SHA-256 de verificación", "Missing SHA-256 verification checksum")))

            val conn = openAllowedHttps(update.apkDownloadUrl, connectTimeoutMs = 10_000, readTimeoutMs = 30_000)
            val digest = MessageDigest.getInstance("SHA-256")
            var totalDownloaded = 0L
            try {
                val contentLen = conn.contentLengthLong.takeIf { it > 0L } ?: update.apkSizeBytes.takeIf { it > 0L } ?: -1L
                var lastReportedPct = -2
                if (contentLen <= 0L) {
                    onProgress(-1)
                    lastReportedPct = -1
                } else {
                    onProgress(0)
                    lastReportedPct = 0
                }

                BufferedInputStream(conn.inputStream).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalDownloaded += read
                            if (totalDownloaded > MAX_APK_BYTES) {
                                throw SecurityException("El APK supera el límite de 25 MB")
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            if (contentLen > 0L) {
                                val pct = ((totalDownloaded * 100L) / contentLen).toInt().coerceIn(0, 100)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (totalDownloaded < MIN_APK_BYTES) {
                tmpFile.delete()
                return Result.failure(IOException("Descarga incompleta ($totalDownloaded bytes)"))
            }

            onVerifying()
            val actualHex = digest.digest().toHexLower()
            if (!actualHex.equals(expectedHex, ignoreCase = true)) {
                tmpFile.delete()
                return Result.failure(SecurityException(tr("Error de integridad SHA-256", "SHA-256 integrity error")))
            }

            val safeVersion = update.latestVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
            val target = File(updatesDir, "AvioDex-v$safeVersion-release.apk")
            if (target.exists()) target.delete()
            if (!tmpFile.renameTo(target)) {
                tmpFile.copyTo(target, overwrite = true)
                tmpFile.delete()
            }
            finalFile = target

            val pm = context.packageManager
            val archiveInfo = getArchivePackageInfo(pm, target.absolutePath)
                ?: return failAndDelete(target, tr("No se pudo leer el paquete APK", "Failed to parse APK package"))
            if (archiveInfo.packageName != context.packageName) {
                return failAndDelete(target, tr("El paquete APK no coincide con AvioDex", "APK package does not match AvioDex"))
            }

            if (enforceVersionUpgrade) {
                val installedInfo = getInstalledPackageInfo(pm, context.packageName, withSigning = false)
                    ?: return failAndDelete(target, tr("No se pudo consultar la versión instalada", "Failed to query installed version"))
                val archiveCode = extractVersionCode(archiveInfo)
                val installedCode = extractVersionCode(installedInfo)
                if (archiveCode <= installedCode) {
                    return failAndDelete(target, tr("Versión inválida o downgrade bloqueado ($archiveCode ≤ $installedCode)", "Invalid version or downgrade blocked ($archiveCode ≤ $installedCode)"))
                }
            }

            if (enforceSameSignature) {
                val installedInfo = getInstalledPackageInfo(pm, context.packageName, withSigning = true)
                    ?: return failAndDelete(target, tr("No se pudo consultar la firma instalada", "Failed to query installed signature"))
                val installedSigners = extractSignerSha256Set(installedInfo)
                val archiveSigners = extractSignerSha256Set(archiveInfo)
                if (installedSigners.isEmpty() || archiveSigners.isEmpty() || installedSigners != archiveSigners) {
                    return failAndDelete(target, tr("La firma digital del APK no coincide con la app instalada", "APK signing certificate does not match installed app"))
                }
            }

            Result.success(target)
        } catch (e: Exception) {
            tmpFile.delete()
            finalFile?.delete()
            Result.failure(e)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || !apkFile.isFile) return InstallLaunchResult.FAILED
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
                return InstallLaunchResult.NEEDS_UNKNOWN_SOURCES_PERMISSION
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallLaunchResult.LAUNCHED_INSTALLER
        } catch (_: Exception) {
            InstallLaunchResult.FAILED
        }
    }

    fun cleanupOldUpdates(context: Context) {
        try {
            val dir = File(context.cacheDir, UPDATES_SUBDIR)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }

    private fun resolveExpectedSha256(update: UpdateInfo): String? {
        if (SHA256_REGEX.matches(update.expectedSha256)) {
            return update.expectedSha256.lowercase(Locale.ROOT)
        }
        val shaUrl = update.sha256AssetUrl
        if (!shaUrl.startsWith(ALLOWED_DOWNLOAD_PREFIX)) return null
        val conn = openAllowedHttps(shaUrl, connectTimeoutMs = 5_000, readTimeoutMs = 10_000)
        val content = try {
            readBoundedUtf8(conn, MAX_SHA_FILE_BYTES)
        } finally {
            conn.disconnect()
        } ?: return null

        var fallbackApkHash: String? = null
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].trim()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (!SHA256_REGEX.matches(hash)) continue
            if (update.apkAssetName.isNotEmpty() && fileName.equals(update.apkAssetName, ignoreCase = true)) {
                return hash.lowercase(Locale.ROOT)
            }
            if (fallbackApkHash == null && fileName.endsWith(".apk", ignoreCase = true)) {
                fallbackApkHash = hash.lowercase(Locale.ROOT)
            }
        }
        return fallbackApkHash
    }

    private fun openAllowedHttps(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        accept: String? = null
    ): HttpURLConnection {
        var currentUrl = validateAllowedUrl(startUrl)
        for (hop in 0..MAX_REDIRECTS) {
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "AvioDex-Android")
                if (accept != null) {
                    setRequestProperty("Accept", accept)
                }
            }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in 200..299) {
                return conn
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrEmpty()) {
                    throw IOException("Redirección sin destino (HTTP $code)")
                }
                if (hop == MAX_REDIRECTS) {
                    throw SecurityException("Demasiadas redirecciones HTTPS")
                }
                val resolved = URL(currentUrl, location).toString()
                currentUrl = validateAllowedUrl(resolved)
                continue
            }
            conn.disconnect()
            throw IOException("HTTP $code")
        }
        throw SecurityException("Demasiadas redirecciones HTTPS")
    }

    private fun validateAllowedUrl(rawUrl: String): URL {
        val parsed = URL(rawUrl)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw SecurityException("Solo se permite HTTPS")
        }
        if (parsed.userInfo != null) {
            throw SecurityException("Credenciales en URL no permitidas")
        }
        val host = parsed.host.lowercase(Locale.ROOT)
        if (host !in ALLOWED_DOWNLOAD_HOSTS) {
            throw SecurityException("Host de descarga no autorizado: $host")
        }
        return parsed
    }

    private fun readBoundedUtf8(conn: HttpURLConnection, maxBytes: Int): String? {
        return BufferedInputStream(conn.inputStream).use { input ->
            val buf = ByteArray(maxBytes + 1)
            var total = 0
            while (total < buf.size) {
                val r = input.read(buf, total, buf.size - total)
                if (r <= 0) break
                total += r
            }
            if (total > maxBytes) return null
            String(buf, 0, total, Charsets.UTF_8)
        }
    }

    private fun failAndDelete(file: File, message: String): Result<File> {
        file.delete()
        return Result.failure(SecurityException(message))
    }

    fun isNewerSemver(latest: String, current: String): Boolean {
        val a = parseSemver(latest) ?: return false
        val b = parseSemver(current) ?: return false
        for (i in 0 until 3) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    private fun parseSemver(raw: String): IntArray? {
        val clean = raw.substringBefore('-').trim()
        val parts = clean.split('.')
        if (parts.isEmpty() || parts.size > 3) return null
        val out = IntArray(3)
        for (i in parts.indices) {
            out[i] = parts[i].toIntOrNull() ?: return null
        }
        return out
    }

    private fun getInstalledVersion(context: Context): String? {
        return try {
            val info = getInstalledPackageInfo(context.packageManager, context.packageName, withSigning = false)
            info?.versionName?.trim()?.removePrefix("v")?.removePrefix("V")
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun getInstalledPackageInfo(pm: PackageManager, pkg: String, withSigning: Boolean): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = if (withSigning) PackageManager.GET_SIGNING_CERTIFICATES.toLong() else 0L
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val flags = if (withSigning) PackageManager.GET_SIGNING_CERTIFICATES else 0
            pm.getPackageInfo(pkg, flags)
        } else {
            val flags = if (withSigning) PackageManager.GET_SIGNATURES else 0
            pm.getPackageInfo(pkg, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun getArchivePackageInfo(pm: PackageManager, apkPath: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkPath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).toHexLower()
        }.toSet()
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        val hex = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
