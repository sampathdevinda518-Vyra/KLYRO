package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
    data class NotConfigured(val currentVersion: String) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

object AppUpdateManager {
    /**
     * Free GitHub Releases repository ("owner/repo") hosting both Android APK
     * and Windows installer releases. Replace with your public GitHub repo to
     * enable live zero-cost update checks for all users.
     */
    const val GITHUB_REPO = "sampathdevinda518-Vyra/KLYRO"

    private val REPO_PATTERN = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val ALLOWED_HOSTS = setOf("github.com", "objects.githubusercontent.com")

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

    suspend fun checkForUpdates(repo: String = GITHUB_REPO): AppUpdateState {
        val currentVersion = currentVersionName()
        if (!isConfigured(repo)) {
            return AppUpdateState.NotConfigured(currentVersion)
        }

        return withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val apiUrl = URL("https://api.github.com/repos/$repo/releases/latest")
                connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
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
                val json = JSONObject(body)
                val rawTag = json.optString("tag_name", "").trim()
                val latestVersion = rawTag.removePrefix("v").removePrefix("V").trim()
                if (latestVersion.isBlank()) {
                    return@withContext AppUpdateState.UpToDate(currentVersion)
                }

                if (compareVersions(latestVersion, currentVersion) <= 0) {
                    return@withContext AppUpdateState.UpToDate(currentVersion)
                }

                val htmlUrl = sanitizeGithubUrl(json.optString("html_url", ""))
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "").lowercase()
                        if (name.endsWith(".apk")) {
                            val candidate = sanitizeGithubUrl(asset.optString("browser_download_url", ""))
                            if (candidate != null) {
                                apkUrl = candidate
                                break
                            }
                        }
                    }
                }

                val targetUrl = apkUrl ?: htmlUrl
                if (targetUrl == null) {
                    return@withContext AppUpdateState.Error("Release found, but no verified HTTPS download link.")
                }

                val notes = json.optString("body", "")
                    .trim()
                    .take(400)
                    .ifBlank { "A new version of KLYRO is ready." }

                AppUpdateState.UpdateAvailable(
                    currentVersion = currentVersion,
                    latestVersion = latestVersion,
                    releaseNotes = notes,
                    downloadUrl = targetUrl,
                    isDirectApk = apkUrl != null
                )
            } catch (_: Exception) {
                AppUpdateState.Error("Could not check for updates. Check your internet connection.")
            } finally {
                connection?.disconnect()
            }
        }
    }

    /**
     * Opens the verified HTTPS GitHub Release APK/page using the system browser
     * or installer prompt (Play-Policy compliant — requires zero restricted permissions).
     */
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

    internal fun sanitizeGithubUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val uri = Uri.parse(trimmed)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if (scheme == "https" && host != null && host in ALLOWED_HOSTS) {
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
