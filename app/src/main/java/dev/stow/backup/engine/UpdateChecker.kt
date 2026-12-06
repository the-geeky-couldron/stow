package dev.stow.backup.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Serializable
private data class GitHubReleaseJson(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetJson> = emptyList()
)

@Serializable
private data class GitHubAssetJson(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val downloadUrl: String = ""
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long
)

class UpdateChecker(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(currentVersion: String): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Stow-Android/$currentVersion")
            }
            try {
                val code = conn.responseCode
                if (code == 404) return@runCatching null // No releases published yet
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub returned HTTP $code")
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val release = json.decodeFromString<GitHubReleaseJson>(raw)
                if (release.draft || release.tagName.isBlank()) return@runCatching null

                val latestClean = normalizeVersion(release.tagName)
                if (!isNewerVersion(currentVersion, latestClean)) {
                    return@runCatching null
                }

                // Prefer signed release APK, fallback to installable debug APK (avoid unsigned APK which Android won't install)
                val apks = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
                val chosenApk = apks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) && it.name.contains("release", ignoreCase = true) }
                    ?: apks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) }
                    ?: apks.firstOrNull()

                AppUpdateInfo(
                    currentVersion = normalizeVersion(currentVersion),
                    latestVersion = latestClean,
                    tagName = release.tagName,
                    title = release.name.ifBlank { "Stow ${release.tagName}" },
                    releaseNotes = release.body.trim().ifBlank { "New improvements and bug fixes." },
                    releasePageUrl = release.htmlUrl.ifBlank { RELEASES_PAGE_URL },
                    apkDownloadUrl = chosenApk?.downloadUrl,
                    apkFileName = chosenApk?.name,
                    apkSizeBytes = chosenApk?.size ?: 0L
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        update: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val urlStr = update.apkDownloadUrl ?: throw IllegalStateException("No APK download link in this release.")
            val dir = File(context.cacheDir, "stow_updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val fileName = update.apkFileName?.takeIf { it.endsWith(".apk", true) } ?: "Stow-${update.latestVersion}.apk"
            val dest = File(dir, fileName)

            val conn = openFollowingRedirects(urlStr)
            try {
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: update.apkSizeBytes
                var downloaded = 0L
                var lastEmit = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L || (total > 0L && downloaded >= total)) {
                                lastEmit = now
                                onProgress(downloaded, total)
                            }
                        }
                        out.flush()
                    }
                }
                dest
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun openFollowingRedirects(urlStr: String, depth: Int = 0): HttpURLConnection {
        require(depth < 6) { "Too many HTTP redirects while downloading update." }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "Stow-Android-Updater")
        }
        val code = conn.responseCode
        if (code in 300..399) {
            val loc = conn.getHeaderField("Location")
            conn.disconnect()
            if (loc.isNullOrBlank()) throw IllegalStateException("Redirect without Location header")
            return openFollowingRedirects(loc, depth + 1)
        }
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("Download failed with HTTP $code")
        }
        return conn
    }

    companion object {
        const val REPO_SLUG = "the-geeky-couldron/stow"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_SLUG/releases/latest"
        const val RELEASES_PAGE_URL = "https://github.com/$REPO_SLUG/releases"

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')

        fun isNewerVersion(current: String, candidate: String): Boolean {
            val curParts = parseVersionParts(current)
            val candParts = parseVersionParts(candidate)
            val maxLen = maxOf(curParts.size, candParts.size)
            for (i in 0 until maxLen) {
                val c = curParts.getOrElse(i) { 0 }
                val n = candParts.getOrElse(i) { 0 }
                if (n > c) return true
                if (n < c) return false
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int> =
            normalizeVersion(raw).split('.').map { part ->
                part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
    }
}
