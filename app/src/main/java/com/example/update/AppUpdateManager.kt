package com.example.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseNotes: String,
        val downloadUrl: String,
        val isDirectApk: Boolean
    ) : AppUpdateState
    data class Downloading(
        val latestVersion: String,
        val progressPercent: Int,
        val downloadedMb: String,
        val totalMb: String
    ) : AppUpdateState
    data class ReadyToInstall(
        val latestVersion: String,
        val apkPath: String,
        val needsInstallPermission: Boolean = false
    ) : AppUpdateState
    data class NotConfigured(val currentVersion: String) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

object AppUpdateManager {
    const val GITHUB_REPO = "sampathdevinda518-Vyra/KLYRO"

    private val REPO_PATTERN = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )
    private const val MAX_REDIRECTS = 6

    fun currentVersionName(): String = BuildConfig.VERSION_NAME.ifBlank { "1.0" }

    fun resolveGithubRepo(context: Context): String {
        val fromAsset = runCatching {
            val raw = context.assets.open("update_config.json").bufferedReader().use { it.readText() }
            JSONObject(raw).optString("githubRepo", "").trim()
        }.getOrNull()
        return if (!fromAsset.isNullOrBlank() && REPO_PATTERN.matches(fromAsset)) {
            fromAsset
        } else {
            GITHUB_REPO
        }
    }

    fun isConfigured(repo: String = GITHUB_REPO): Boolean =
        !repo.startsWith("your-github-org/") && REPO_PATTERN.matches(repo)

    suspend fun checkForUpdates(context: Context): AppUpdateState =
        checkForUpdates(resolveGithubRepo(context))

    /**
     * Queries GitHub Releases list and picks the newest release that contains an Android .apk asset.
     * Works seamlessly with both combined ("v1.0.2") and Android-only ("android-v1.0.2") releases,
     * safely ignoring Windows-only ("windows-v1.0.3") releases.
     */
    suspend fun checkForUpdates(repo: String = GITHUB_REPO): AppUpdateState {
        val currentVersion = currentVersionName()
        if (!isConfigured(repo)) {
            return AppUpdateState.NotConfigured(currentVersion)
        }

        return withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val apiUrl = URL("https://api.github.com/repos/$repo/releases?per_page=30")
                connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "KLYRO-Android/$currentVersion")
                }

                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@withContext AppUpdateState.UpToDate(currentVersion)
                }
                if (code !in 200..299) {
                    return@withContext AppUpdateState.Error("Update server returned HTTP $code.")
                }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val releases = JSONArray(body)

                var bestVersion: String? = null
                var bestApkUrl: String? = null
                var bestHtmlUrl: String? = null
                var bestNotes = ""

                for (i in 0 until releases.length()) {
                    val rel = releases.optJSONObject(i) ?: continue
                    if (rel.optBoolean("draft", false) || rel.optBoolean("prerelease", false)) continue

                    val rawTag = rel.optString("tag_name", "").trim()
                    if (rawTag.startsWith("windows-", ignoreCase = true)) continue

                    val assets = rel.optJSONArray("assets")
                    var foundApkUrl: String? = null
                    if (assets != null) {
                        for (j in 0 until assets.length()) {
                            val asset = assets.optJSONObject(j) ?: continue
                            val assetName = asset.optString("name", "").lowercase()
                            if (assetName.endsWith(".apk")) {
                                val candidate = sanitizeGithubUrl(asset.optString("browser_download_url", ""))
                                if (candidate != null) {
                                    foundApkUrl = candidate
                                    break
                                }
                            }
                        }
                    }

                    // Only consider releases that actually ship an Android APK
                    if (foundApkUrl == null) continue

                    val cleanVer = extractCleanVersion(rawTag)
                    if (cleanVer.isBlank()) continue

                    if (bestVersion == null || compareVersions(cleanVer, bestVersion) > 0) {
                        bestVersion = cleanVer
                        bestApkUrl = foundApkUrl
                        bestHtmlUrl = sanitizeGithubUrl(rel.optString("html_url", ""))
                        bestNotes = rel.optString("body", "")
                            .trim()
                            .take(400)
                            .ifBlank { "A new Android version of KLYRO is ready." }
                    }
                }

                if (bestVersion == null || bestApkUrl == null) {
                    return@withContext AppUpdateState.UpToDate(currentVersion)
                }

                if (compareVersions(bestVersion, currentVersion) <= 0) {
                    return@withContext AppUpdateState.UpToDate(currentVersion)
                }

                AppUpdateState.UpdateAvailable(
                    currentVersion = currentVersion,
                    latestVersion = bestVersion,
                    releaseNotes = bestNotes,
                    downloadUrl = bestApkUrl,
                    isDirectApk = bestApkUrl.isNotBlank() || bestHtmlUrl != null
                )
            } catch (_: Exception) {
                AppUpdateState.Error("Could not check for updates. Check your internet connection.")
            } finally {
                connection?.disconnect()
            }
        }
    }

    /**
     * Downloads the APK inside the app with live percentage progress and launches
     * the Android package installer directly via FileProvider (no browser redirect).
     */
    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        latestVersion: String,
        onProgress: (percent: Int, downloadedMb: String, totalMb: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val safeStartUrl = sanitizeGithubUrl(downloadUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Untrusted update URL."))

        val updatesDir = File(context.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
            // Clean older cached APKs
            listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk")) {
                    runCatching { old.delete() }
                }
            }
        }
        // Clean legacy externalCacheDir APKs if any exist
        context.externalCacheDir?.let { ext ->
            File(ext, "updates").listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk")) {
                    runCatching { old.delete() }
                }
            }
        }

        val safeVer = latestVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val destFile = File(updatesDir, "KLYRO-v$safeVer.apk")

        var connection: HttpURLConnection? = null
        try {
            var currentUrl = safeStartUrl
            var redirectCount = 0
            while (true) {
                connection?.disconnect()
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "KLYRO-Android/${currentVersionName()}")
                }
                val status = connection.responseCode
                if (status in listOf(
                        HttpURLConnection.HTTP_MOVED_PERM,
                        HttpURLConnection.HTTP_MOVED_TEMP,
                        HttpURLConnection.HTTP_SEE_OTHER,
                        307,
                        308
                    )
                ) {
                    val loc = connection.getHeaderField("Location") ?: ""
                    val nextUrl = sanitizeGithubUrl(loc)
                        ?: return@withContext Result.failure(SecurityException("Blocked untrusted redirect host."))
                    redirectCount++
                    if (redirectCount > MAX_REDIRECTS) {
                        return@withContext Result.failure(IllegalStateException("Too many redirects while downloading update."))
                    }
                    currentUrl = nextUrl
                    continue
                }
                if (status !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("Download failed (HTTP $status)."))
                }
                break
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L
            var lastReportedPct = -1
            val buffer = ByteArray(16 * 1024)

            connection.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        val pct = if (totalBytes > 0L) {
                            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        if (pct != lastReportedPct || (totalBytes <= 0L && downloadedBytes % (256 * 1024) == 0L)) {
                            lastReportedPct = pct
                            val dlMb = formatMb(downloadedBytes)
                            val totMb = if (totalBytes > 0L) formatMb(totalBytes) else "…"
                            onProgress(pct, dlMb, totMb)
                        }
                    }
                    output.flush()
                }
            }

            if (!destFile.exists() || destFile.length() < 100_000L) {
                runCatching { destFile.delete() }
                return@withContext Result.failure(IllegalStateException("Downloaded APK file appears incomplete."))
            }

            val validationError = validateDownloadedApk(context, destFile)
            if (validationError != null) {
                runCatching { destFile.delete() }
                return@withContext Result.failure(IllegalStateException(validationError))
            }

            onProgress(100, formatMb(destFile.length()), formatMb(destFile.length()))
            Result.success(destFile)
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Launches Android's system package installer for the downloaded APK.
     * Returns true if the installer opened, or false if the user first needs to enable
     * "Install unknown apps" permission (in which case the settings screen is opened).
     */
    fun installApk(context: Context, apkPath: String): Boolean {
        val file = File(apkPath)
        if (!file.exists()) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
            }
            return false
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("KLYRO Update", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun validateDownloadedApk(context: Context, apkFile: File): String? {
        // 1. Verify ZIP/APK magic bytes (PK\x03\x04)
        val header = ByteArray(4)
        val bytesRead = runCatching {
            FileInputStream(apkFile).use { it.read(header) }
        }.getOrDefault(0)
        if (bytesRead < 4 ||
            header[0] != 0x50.toByte() ||
            header[1] != 0x4B.toByte() ||
            header[2] != 0x03.toByte() ||
            header[3] != 0x04.toByte()
        ) {
            return "Downloaded file is not a valid Android APK. Please try again."
        }

        val pm = context.packageManager
        val sigFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(sigFlags.toLong())
            )
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, sigFlags)
        } ?: return "APK package appears damaged or unreadable. Please re-download."

        if (archiveInfo.packageName != context.packageName) {
            return "Downloaded APK belongs to a different app package (${archiveInfo.packageName})."
        }

        val installedInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(sigFlags.toLong())
                )
            } else {
                pm.getPackageInfo(context.packageName, sigFlags)
            }
        }.getOrNull()

        if (installedInfo != null) {
            val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                archiveInfo.versionCode.toLong()
            }
            val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installedInfo.longVersionCode
            } else {
                installedInfo.versionCode.toLong()
            }
            if (archiveCode < installedCode) {
                return "New release has a lower version code ($archiveCode < $installedCode). Rebuild a newer release in GitHub Actions."
            }

            val archiveSha = extractCertSha1(archiveInfo)
            val installedSha = extractCertSha1(installedInfo)
            if (!archiveSha.isNullOrBlank() && !installedSha.isNullOrBlank() && archiveSha != installedSha) {
                return "Signing key mismatch: this update was signed differently from your installed app. Uninstall the old app once, then install the new APK."
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha1(info: android.content.pm.PackageInfo): String? = runCatching {
        val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return@runCatching null
        MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    fun openUpdateLink(context: Context, url: String): Boolean {
        val safeUrl = sanitizeGithubUrl(url) ?: return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun extractCleanVersion(rawTag: String): String {
        return rawTag.trim()
            .removePrefix("android-v")
            .removePrefix("android-V")
            .removePrefix("android-")
            .removePrefix("ANDROID-V")
            .removePrefix("v")
            .removePrefix("V")
            .trim()
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    internal fun sanitizeGithubUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val uri = Uri.parse(trimmed)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if (scheme == "https" && host != null && (host in ALLOWED_HOSTS || host.endsWith(".githubusercontent.com"))) {
                trimmed
            } else {
                null
            }
        }.getOrNull()
    }

    internal fun compareVersions(a: String, b: String): Int {
        val partsA = a.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val partsB = b.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val vA = partsA.getOrElse(i) { 0 }
            val vB = partsB.getOrElse(i) { 0 }
            if (vA != vB) return vA.compareTo(vB)
        }
        return 0
    }
}
