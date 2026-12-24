package dev.stow.backup.engine

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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
    val digest: String? = null,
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
    val apkSizeBytes: Long,
    /** Published SHA-256; without it Stow only links to the release page and never installs. */
    val apkSha256: String? = null,
    val checksumsUrl: String? = null
)

class UpdateChecker(private val context: Context) {

    suspend fun checkForUpdate(currentVersion: String): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Stow-Android/$currentVersion")
            }
            val raw = try {
                val code = conn.responseCode
                if (code == 404) return@runCatching null // No releases published yet
                if (code !in 200..299) throw IOException("GitHub returned HTTP $code")
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val update = parseRelease(raw, currentVersion) ?: return@runCatching null
            if (update.apkSha256 != null || update.apkFileName == null || update.checksumsUrl == null) return@runCatching update
            // Older releases carry no digest of their own; use the published checksum list instead.
            val sums = runCatching {
                openFollowingRedirects(update.checksumsUrl).let { c ->
                    try {
                        c.inputStream.bufferedReader().use { it.readText() }
                    } finally {
                        c.disconnect()
                    }
                }
            }.getOrDefault("")
            update.copy(apkSha256 = VerifiedDownload.findInSums(sums, update.apkFileName))
        }
    }

    /** Downloads the APK, or returns the copy already here, and proves it is the published Stow build. */
    suspend fun downloadApk(
        update: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val url = update.apkDownloadUrl
            val sha = update.apkSha256
            if (url == null || sha == null) throw IOException("This release has no verifiable APK.")
            val dir = File(context.cacheDir, "stow_updates").apply { mkdirs() }
            val dest = File(dir, "Stow-${update.latestVersion}.apk")
            dir.listFiles()?.filter { it != dest }?.forEach { it.delete() }
            if (!VerifiedDownload.matches(dest, sha)) {
                val conn = openFollowingRedirects(url)
                try {
                    var lastEmit = 0L
                    conn.inputStream.use { input ->
                        VerifiedDownload.save(input, dest, update.apkSizeBytes, sha) { done ->
                            ensureActive()
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                onProgress(done, update.apkSizeBytes)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
            val actual = ApkInstaller.fromSingleApk(dest, context.packageManager).packageName
            if (actual != context.packageName) {
                dest.delete()
                throw IOException("The downloaded file is not Stow.")
            }
            Result.success(dest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun openFollowingRedirects(urlStr: String, depth: Int = 0): HttpURLConnection {
        require(urlStr.startsWith("https://")) { "Refusing an insecure download address." }
        require(depth < 6) { "Too many HTTP redirects while downloading update." }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 30_000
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

        private val json = Json { ignoreUnknownKeys = true }

        /** The update described by GitHub's release JSON, or null when there is nothing newer. */
        fun parseRelease(raw: String, currentVersion: String): AppUpdateInfo? {
            val release = json.decodeFromString<GitHubReleaseJson>(raw)
            if (release.draft || release.prerelease || release.tagName.isBlank()) return null
            if (!isNewerVersion(currentVersion, release.tagName)) return null
            // Android refuses unsigned APKs, so one is never offered.
            val apk = release.assets
                .filter { it.name.endsWith(".apk", ignoreCase = true) && !it.name.contains("unsigned", ignoreCase = true) }
                .sortedByDescending { it.name.contains("release", ignoreCase = true) }
                .firstOrNull()
            return AppUpdateInfo(
                currentVersion = currentVersion.trim().removePrefix("v"),
                latestVersion = normalizeVersion(release.tagName),
                tagName = release.tagName,
                title = release.name.ifBlank { "Stow ${release.tagName}" },
                releaseNotes = release.body.trim(),
                releasePageUrl = release.htmlUrl.takeIf { it.startsWith("https://github.com/") } ?: RELEASES_PAGE_URL,
                apkDownloadUrl = apk?.downloadUrl,
                apkFileName = apk?.name,
                apkSizeBytes = apk?.size ?: 0L,
                apkSha256 = VerifiedDownload.parseDigest(apk?.digest),
                checksumsUrl = release.assets.firstOrNull { it.name == "SHA256SUMS.txt" }?.downloadUrl
            )
        }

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
            // 1.2.0 is newer than 1.2.0-beta.1.
            return '-' in current && '-' !in candidate
        }

        private fun parseVersionParts(raw: String): List<Int> =
            normalizeVersion(raw).split('.').map { part ->
                part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
    }
}

