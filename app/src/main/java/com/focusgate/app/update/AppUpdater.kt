package com.focusgate.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.focusgate.app.BuildConfig
import com.focusgate.app.diag.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val versionTag: String,
    val normalizedVersion: String,
    val releaseNotes: String,
    val apkName: String,
    val downloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val htmlUrl: String
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val latestTag: String) : UpdateCheckResult()
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class DownloadResult {
    data class Success(val apkFile: File) : DownloadResult()
    data class Error(val message: String) : DownloadResult()
}

object AppUpdater {
    const val DEFAULT_REPO = "Saminahmed7/FocusGate"

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
        }
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .protocols(listOf(Protocol.HTTP_1_1))
            .retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkForUpdate(
        repoSlug: String,
        githubToken: String = ""
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
        if (!Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$").matches(cleanRepo)) {
            return@withContext UpdateCheckResult.Error("Invalid GitHub repo format. Use owner/repo (e.g. $DEFAULT_REPO).")
        }

        val apiUrl = "https://api.github.com/repos/$cleanRepo/releases/latest"
        val reqBuilder = Request.Builder()
            .url(apiUrl)
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("User-Agent", "FocusGate-Android/${BuildConfig.VERSION_NAME}")
        val cleanToken = githubToken.replace(Regex("\\s+"), "")
        if (cleanToken.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer $cleanToken")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.Error("No published release found at $cleanRepo yet.")
                }
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub returned HTTP ${resp.code}.")
                }

                val json = JSONObject(raw)
                val tag = json.optString("tag_name").trim()
                if (tag.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Latest release has no version tag.")
                }
                val latestNorm = tag.removePrefix("v").removePrefix("V").trim()
                val currentNorm = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V").trim()

                if (compareVersions(latestNorm, currentNorm) <= 0) {
                    return@withContext UpdateCheckResult.UpToDate(currentNorm, tag)
                }

                val assets = json.optJSONArray("assets")
                var apkAsset: JSONObject? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val item = assets.optJSONObject(i) ?: continue
                        val name = item.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkAsset = item
                            break
                        }
                    }
                }
                if (apkAsset == null) {
                    return@withContext UpdateCheckResult.Error("Release $tag doesn't contain an APK file yet.")
                }

                val downloadUrl = if (cleanToken.isNotBlank()) {
                    apkAsset.optString("url").ifBlank { apkAsset.optString("browser_download_url") }
                } else {
                    apkAsset.optString("browser_download_url")
                }
                val digest = apkAsset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")

                UpdateCheckResult.Available(
                    ReleaseInfo(
                        versionTag = tag,
                        normalizedVersion = latestNorm,
                        releaseNotes = json.optString("body").trim().ifBlank { "Bug fixes and improvements." },
                        apkName = apkAsset.optString("name", "FocusGate-$tag.apk"),
                        downloadUrl = downloadUrl,
                        apkSizeBytes = apkAsset.optLong("size", 0L),
                        expectedSha256 = digest,
                        htmlUrl = json.optString("html_url")
                    )
                )
            }
        } catch (e: Exception) {
            val msg = "Update check failed: ${e.message ?: e.javaClass.simpleName}"
            DiagnosticsLogger.logError("UPDATE_CHECK_FAIL", msg)
            UpdateCheckResult.Error(msg)
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        githubToken: String = "",
        onProgress: (Float) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply {
                mkdirs()
                // Clean old cached APKs so cache stays small
                listFiles()?.forEach { runCatching { it.delete() } }
            }
            val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(updatesDir, safeName)

            val cleanToken = githubToken.replace(Regex("\\s+"), "")
            val reqBuilder = Request.Builder()
                .url(release.downloadUrl)
                .addHeader("User-Agent", "FocusGate-Android/${BuildConfig.VERSION_NAME}")
            if (cleanToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $cleanToken")
                reqBuilder.addHeader("Accept", "application/octet-stream")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext DownloadResult.Error("Download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: return@withContext DownloadResult.Error("Empty download body.")
                val totalBytes = body.contentLength().takeIf { it > 0 } ?: release.apkSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var readTotal = 0L
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            readTotal += read
                            if (totalBytes > 0) {
                                val pct = ((readTotal * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct / 100f)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                // Verify SHA-256 if GitHub Release provided a digest
                val expected = release.expectedSha256?.lowercase()
                if (!expected.isNullOrBlank()) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (actual != expected) {
                        targetFile.delete()
                        return@withContext DownloadResult.Error("Download integrity check failed (SHA-256 mismatch). Try again.")
                    }
                }

                onProgress(1f)
                DownloadResult.Success(targetFile)
            }
        } catch (e: Exception) {
            val msg = "Download failed: ${e.message ?: e.javaClass.simpleName}"
            DiagnosticsLogger.logError("UPDATE_DL_FAIL", msg, context = context)
            DownloadResult.Error(msg)
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun compareVersions(a: String, b: String): Int {
        val partsA = a.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val partsB = b.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
