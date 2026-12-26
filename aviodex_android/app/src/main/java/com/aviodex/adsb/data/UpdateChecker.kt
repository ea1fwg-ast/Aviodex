package com.aviodex.adsb.data

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersion: String,
    val releaseUrl: String
)

object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/ea1fwg-ast/Aviodex/releases/latest"
    private const val ALLOWED_RELEASE_PREFIX = "https://github.com/ea1fwg-ast/Aviodex/releases/"
    private const val MAX_RESPONSE_BYTES = 32 * 1024

    fun checkLatestRelease(context: Context): UpdateInfo? {
        if (!NetworkGate.isOpen()) return null
        val installed = getInstalledVersion(context) ?: return null
        return try {
            val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AvioDex-Android")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = BufferedInputStream(conn.inputStream).use { input ->
                    val buf = ByteArray(MAX_RESPONSE_BYTES + 1)
                    var total = 0
                    while (total < buf.size) {
                        val r = input.read(buf, total, buf.size - total)
                        if (r <= 0) break
                        total += r
                    }
                    if (total > MAX_RESPONSE_BYTES) return null
                    String(buf, 0, total, Charsets.UTF_8)
                }
                val json = JSONObject(body)
                if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                    return null
                }
                val tag = json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                val htmlUrl = json.optString("html_url", "").trim()
                if (tag.isEmpty() || !htmlUrl.startsWith(ALLOWED_RELEASE_PREFIX)) return null
                if (isNewerSemver(tag, installed)) {
                    UpdateInfo(latestVersion = tag, releaseUrl = htmlUrl)
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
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

    @Suppress("DEPRECATION")
    private fun getInstalledVersion(context: Context): String? {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName?.trim()?.removePrefix("v")?.removePrefix("V")
        } catch (_: Exception) {
            null
        }
    }
}
