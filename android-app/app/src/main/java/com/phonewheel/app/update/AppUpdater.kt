package com.phonewheel.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.phonewheel.app.input.PresetCodec
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class SemVer(
    val parts: List<Int>,
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        val len = maxOf(parts.size, other.parts.size)
        for (i in 0 until len) {
            val a = parts.getOrElse(i) { 0 }
            val b = other.parts.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    companion object {
        fun parse(raw: String): SemVer? {
            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            if (trimmed.isEmpty()) return null
            val core = trimmed.substringBefore('-').substringBefore('+')
            if (core.isEmpty()) return null
            val segments = core.split('.')
            val parsed = segments.map { seg ->
                if (seg.isEmpty() || !seg.all { it.isDigit() }) return null
                seg.toIntOrNull() ?: return null
            }
            return SemVer(parsed)
        }
    }
}

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Hex: String?,
)

sealed class UpdateCheckOutcome {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckOutcome()
    data class UpToDate(val latestTag: String) : UpdateCheckOutcome()
    data class Error(val message: String) : UpdateCheckOutcome()
}

enum class UpdateStage {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    ERROR,
}

data class AppUpdateState(
    val stage: UpdateStage = UpdateStage.IDLE,
    val currentVersion: String = "1.2.6",
    val release: ReleaseInfo? = null,
    val downloadedApkPath: String? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val statusMessage: String = "Tap Check Now to look for updates",
    val errorMessage: String? = null,
)

class UpdateCancelledException : IOException("Update download cancelled")

object AppUpdater {
    const val GITHUB_RELEASES_LATEST_API =
        "https://api.github.com/repos/theonlyasdk/PhoneWheel/releases/latest"
    const val GITHUB_RELEASES_WEB_URL =
        "https://github.com/theonlyasdk/PhoneWheel/releases/latest"
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MAX_REDIRECTS = 5
    private const val BUFFER_BYTES = 16 * 1024

    fun appVersionName(context: Context): String {
        val pkgInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        return pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: "1.2.6"
    }

    fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latest = SemVer.parse(latestTag) ?: return false
        val current = SemVer.parse(currentVersion) ?: return false
        return latest > current
    }

    fun formatReleaseNotes(rawBody: String): String {
        val normalized = rawBody.replace("\r\n", "\n").replace('\r', '\n')
        val cleaned = normalized.lines().mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                ""
            } else {
                trimmed
                    .replace(Regex("^#{1,6}\\s+"), "")
                    .replace("**", "")
                    .replace("`", "")
                    .replace("\\", "")
            }
        }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        return if (cleaned.length > 900) cleaned.take(900).trimEnd() + "…" else cleaned
    }

    fun parseGitHubRelease(jsonText: String): ReleaseInfo? {
        val root = PresetCodec.parseObjectOrNull(jsonText) ?: return null
        if (root["draft"] == true || root["prerelease"] == true) return null

        val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tagName.isEmpty() || SemVer.parse(tagName) == null) return null

        val title = (root["name"] as? String)?.trim().orEmpty().ifEmpty { tagName }
        val body = formatReleaseNotes((root["body"] as? String).orEmpty())
        val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()
            .ifEmpty { GITHUB_RELEASES_WEB_URL }

        val rawAssets = (root["assets"] as? List<*>) ?: emptyList<Any?>()
        val assetMaps = rawAssets.mapNotNull { it as? Map<*, *> }
        val apkAsset = assetMaps.firstOrNull { asset ->
            val name = (asset["name"] as? String).orEmpty()
            name.startsWith("PhoneWheel", ignoreCase = true) &&
                name.endsWith(".apk", ignoreCase = true)
        } ?: assetMaps.firstOrNull { asset ->
            val name = (asset["name"] as? String).orEmpty()
            name.endsWith(".apk", ignoreCase = true)
        } ?: return null

        val apkName = (apkAsset["name"] as? String)?.trim().orEmpty()
        val downloadUrl = (apkAsset["browser_download_url"] as? String)?.trim().orEmpty()
        if (apkName.isEmpty() || downloadUrl.isEmpty()) return null

        val sizeBytes = (apkAsset["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val digestRaw = (apkAsset["digest"] as? String)?.trim().orEmpty()
        val sha256Hex = if (digestRaw.startsWith("sha256:", ignoreCase = true)) {
            digestRaw.substringAfter(':').lowercase(Locale.US).takeIf { it.length == 64 }
        } else {
            null
        }

        return ReleaseInfo(
            tagName = tagName,
            title = title,
            releaseNotes = body,
            htmlUrl = htmlUrl,
            apkName = apkName,
            downloadUrl = downloadUrl,
            sizeBytes = sizeBytes,
            sha256Hex = sha256Hex,
        )
    }

    fun fetchLatestRelease(
        currentVersion: String,
        apiUrl: String = GITHUB_RELEASES_LATEST_API,
    ): UpdateCheckOutcome {
        return try {
            val conn = openHttpGet(
                urlStr = apiUrl,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "PhoneWheel-Android/$currentVersion",
                ),
            )
            try {
                val code = conn.responseCode
                if (code == 403 || code == 429) {
                    return UpdateCheckOutcome.Error(
                        "GitHub API rate limit reached. Try again later or open Releases.",
                    )
                }
                if (code !in 200..299) {
                    return UpdateCheckOutcome.Error("Update check failed (HTTP $code).")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val release = parseGitHubRelease(body)
                    ?: return UpdateCheckOutcome.Error("No Android APK release found.")
                if (isNewerVersion(release.tagName, currentVersion)) {
                    UpdateCheckOutcome.UpdateAvailable(release)
                } else {
                    UpdateCheckOutcome.UpToDate(release.tagName)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            UpdateCheckOutcome.Error(e.message ?: "Unable to reach GitHub Releases.")
        }
    }

    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        currentVersion: String,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): File {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile) old.delete()
        }

        val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tempFile = File(updatesDir, "$safeName.part")
        val finalFile = File(updatesDir, safeName)

        val conn = openHttpGet(
            urlStr = release.downloadUrl,
            headers = mapOf(
                "Accept" to "application/octet-stream",
                "User-Agent" to "PhoneWheel-Android/$currentVersion",
            ),
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("Download failed (HTTP $code)")
            }
            val headerLen = conn.contentLengthLong.takeIf { it > 0L } ?: release.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            val buf = ByteArray(BUFFER_BYTES)

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        if (isCancelled()) {
                            throw UpdateCancelledException()
                        }
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        onProgress(downloaded, headerLen)
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L) {
                throw IOException("Downloaded APK file was empty.")
            }
            if (release.sizeBytes > 0L && downloaded != release.sizeBytes) {
                throw IOException("Downloaded APK size mismatch ($downloaded vs ${release.sizeBytes} bytes).")
            }
            val expectedSha = release.sha256Hex
            if (expectedSha != null) {
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    throw IOException("Downloaded APK integrity check (SHA-256) failed.")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            return finalFile
        } catch (t: Throwable) {
            tempFile.delete()
            finalFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun formatBytesMb(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    private fun openHttpGet(
        urlStr: String,
        headers: Map<String, String>,
    ): HttpURLConnection {
        var currentUrl = urlStr
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect without Location header (HTTP $code)")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects while fetching $urlStr")
    }
}
