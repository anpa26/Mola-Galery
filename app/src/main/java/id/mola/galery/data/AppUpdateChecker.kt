package id.mola.galery.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object AppUpdateChecker {
    data class UpdateInfo(
        val version: String,
        val releaseUrl: String,
        val apkUrl: String?,
        val apkSha256: String?,
        val apkSize: Long?,
        val notes: String?
    )

    data class WhatsNewInfo(
        val version: String,
        val notes: String?
    )

    sealed interface DownloadState {
        data object Idle : DownloadState
        data class Downloading(val fraction: Float) : DownloadState
        data class Ready(val file: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    private const val RELEASES_URL =
        "https://api.github.com/repos/Mola-Open-Source/Mola-Galery/releases?per_page=30"
    private const val CACHE_SUBDIR = "updates"
    private const val LAST_SEEN_VERSION_KEY = "last_seen_version"
    private const val CACHE_ETAG_KEY = "update_cache_etag"
    private const val CACHE_VERSION_KEY = "update_cache_version"
    private const val CACHE_URL_KEY = "update_cache_url"
    private const val CACHE_APK_URL_KEY = "update_cache_apk_url"
    private const val CACHE_APK_SHA_KEY = "update_cache_apk_sha"
    private const val CACHE_APK_SIZE_KEY = "update_cache_apk_size"
    private const val CACHE_NOTES_KEY = "update_cache_notes"
    private const val CACHE_CURRENT_NOTES_VERSION_KEY = "update_cache_current_notes_version"
    private const val CACHE_CURRENT_NOTES_KEY = "update_cache_current_notes"
    private const val CACHE_CHECKED_AT_KEY = "update_cache_checked_at"
    private const val CACHE_MAX_AGE_MS = 10L * 60L * 1000L

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available = _available.asStateFlow()

    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download = _download.asStateFlow()

    private val _whatsNew = MutableStateFlow<WhatsNewInfo?>(null)
    val whatsNew = _whatsNew.asStateFlow()

    private val checking = AtomicBoolean(false)

    @Volatile
    private var downloadCancelled = false

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    suspend fun check(context: Context) = withContext(Dispatchers.IO) {
        if (!checking.compareAndSet(false, true)) return@withContext
        try {
            runCatching {
                val packageInfo = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }.getOrNull()
                val currentVersion = packageInfo?.versionName
                    ?.takeIf { it.isNotBlank() } ?: "1.3"
                val preferences = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                val lastSeenVersion = preferences.getString(LAST_SEEN_VERSION_KEY, null)
                val updatedInstall = packageInfo != null &&
                    packageInfo.lastUpdateTime > packageInfo.firstInstallTime + 60_000L
                val showWhatsNew = when {
                    lastSeenVersion == null -> updatedInstall
                    isNewer(currentVersion, lastSeenVersion) -> true
                    else -> {
                        if (lastSeenVersion != currentVersion) {
                            preferences.edit()
                                .putString(LAST_SEEN_VERSION_KEY, currentVersion)
                                .apply()
                        }
                        false
                    }
                }
                val cached = loadCachedUpdate(preferences, currentVersion)
                if (cached != null) {
                    _available.value = cached
                } else if (_download.value is DownloadState.Idle ||
                    _download.value is DownloadState.Failed
                ) {
                    _available.value = null
                }
                val cachedCurrentNotes = preferences
                    .getString(CACHE_CURRENT_NOTES_KEY, null)
                    ?.takeIf {
                        preferences.getString(CACHE_CURRENT_NOTES_VERSION_KEY, null) == currentVersion
                    }
                val response = requestReleases(preferences.getString(CACHE_ETAG_KEY, null))
                if (response == null && cached == null &&
                    (_download.value is DownloadState.Idle ||
                        _download.value is DownloadState.Failed)
                ) {
                    clearCachedUpdate(preferences)
                    _available.value = null
                }
                if (response?.first == 304) {
                    preferences.edit()
                        .putLong(CACHE_CHECKED_AT_KEY, System.currentTimeMillis())
                        .apply()
                }
                if (response == null || response.first == 304) {
                    if (showWhatsNew && cachedCurrentNotes != null) {
                        _whatsNew.value = WhatsNewInfo(currentVersion, cachedCurrentNotes)
                    } else if (response?.first == 304 && showWhatsNew) {
                        _whatsNew.value = WhatsNewInfo(currentVersion, null)
                    } else if (lastSeenVersion == null && !updatedInstall) {
                        preferences.edit()
                            .putString(LAST_SEEN_VERSION_KEY, currentVersion)
                            .apply()
                    }
                    return@runCatching
                }
                val body = response.second ?: return@runCatching
                val releases = JSONArray(body)
                var newest: UpdateInfo? = null
                var currentNotes: String? = null
                for (index in 0 until releases.length()) {
                    val release = releases.optJSONObject(index) ?: continue
                    if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
                    val tag = release.optString("tag_name").trim()
                    val version = tag.removePrefix("v").removePrefix("V")
                    if (!isVersionTag(version)) continue
                    if (version == currentVersion) {
                        currentNotes = release.optString("body").trim()
                            .takeIf { it.isNotBlank() }
                    }
                    if (!isNewer(version, currentVersion)) continue
                    val existing = newest
                    if (existing != null && !isNewer(version, existing.version)) continue
                    val asset = selectUpdateApk(release)
                    newest = UpdateInfo(
                        version = version,
                        releaseUrl = release.optString("html_url"),
                        apkUrl = asset?.optString("browser_download_url")?.takeIf { it.isNotBlank() },
                        apkSha256 = asset?.optString("digest")
                            ?.removePrefix("sha256:")
                            ?.takeIf { it.length == 64 },
                        apkSize = asset?.optLong("size")?.takeIf { it > 0L },
                        notes = release.optString("body").trim().takeIf { it.isNotBlank() }
                    )
                }
                saveCachedUpdate(preferences, response.third, newest, currentVersion, currentNotes)
                _available.value = newest
                if (showWhatsNew) {
                    _whatsNew.value = WhatsNewInfo(currentVersion, currentNotes)
                } else if (lastSeenVersion == null) {
                    preferences.edit()
                        .putString(LAST_SEEN_VERSION_KEY, currentVersion)
                        .apply()
                }
            }
        } finally {
            checking.set(false)
        }
    }

    private fun loadCachedUpdate(
        preferences: android.content.SharedPreferences,
        currentVersion: String
    ): UpdateInfo? {
        val checkedAt = preferences.getLong(CACHE_CHECKED_AT_KEY, 0L)
        val ageMs = System.currentTimeMillis() - checkedAt
        if (checkedAt <= 0L || ageMs > CACHE_MAX_AGE_MS) return null
        val version = preferences.getString(CACHE_VERSION_KEY, null) ?: return null
        if (!isNewer(version, currentVersion)) return null
        return UpdateInfo(
            version = version,
            releaseUrl = preferences.getString(CACHE_URL_KEY, null).orEmpty(),
            apkUrl = preferences.getString(CACHE_APK_URL_KEY, null),
            apkSha256 = preferences.getString(CACHE_APK_SHA_KEY, null),
            apkSize = preferences.getLong(CACHE_APK_SIZE_KEY, 0L).takeIf { it > 0L },
            notes = preferences.getString(CACHE_NOTES_KEY, null)
        )
    }

    private fun saveCachedUpdate(
        preferences: android.content.SharedPreferences,
        etag: String?,
        newest: UpdateInfo?,
        currentVersion: String,
        currentNotes: String?
    ) {
        preferences.edit().apply {
            putLong(CACHE_CHECKED_AT_KEY, System.currentTimeMillis())
            if (etag.isNullOrBlank()) remove(CACHE_ETAG_KEY) else putString(CACHE_ETAG_KEY, etag)
            if (newest == null) {
                remove(CACHE_VERSION_KEY)
                remove(CACHE_URL_KEY)
                remove(CACHE_APK_URL_KEY)
                remove(CACHE_APK_SHA_KEY)
                remove(CACHE_APK_SIZE_KEY)
                remove(CACHE_NOTES_KEY)
            } else {
                putString(CACHE_VERSION_KEY, newest.version)
                putString(CACHE_URL_KEY, newest.releaseUrl)
                if (newest.apkUrl == null) remove(CACHE_APK_URL_KEY)
                else putString(CACHE_APK_URL_KEY, newest.apkUrl)
                if (newest.apkSha256 == null) remove(CACHE_APK_SHA_KEY)
                else putString(CACHE_APK_SHA_KEY, newest.apkSha256)
                putLong(CACHE_APK_SIZE_KEY, newest.apkSize ?: 0L)
                if (newest.notes == null) remove(CACHE_NOTES_KEY)
                else putString(CACHE_NOTES_KEY, newest.notes)
            }
            putString(CACHE_CURRENT_NOTES_VERSION_KEY, currentVersion)
            if (currentNotes == null) remove(CACHE_CURRENT_NOTES_KEY)
            else putString(CACHE_CURRENT_NOTES_KEY, currentNotes)
        }.apply()
    }

    private fun clearCachedUpdate(preferences: android.content.SharedPreferences) {
        preferences.edit()
            .remove(CACHE_ETAG_KEY)
            .remove(CACHE_VERSION_KEY)
            .remove(CACHE_URL_KEY)
            .remove(CACHE_APK_URL_KEY)
            .remove(CACHE_APK_SHA_KEY)
            .remove(CACHE_APK_SIZE_KEY)
            .remove(CACHE_NOTES_KEY)
            .remove(CACHE_CHECKED_AT_KEY)
            .apply()
    }

    fun dismissWhatsNew(context: Context) {
        val info = _whatsNew.value ?: return
        context.getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
            .putString(LAST_SEEN_VERSION_KEY, info.version)
            .apply()
        _whatsNew.value = null
    }

    suspend fun downloadApk(context: Context): Unit = withContext(Dispatchers.IO) {
        val info = _available.value ?: return@withContext
        val url = info.apkUrl ?: return@withContext
        if (_download.value is DownloadState.Downloading) return@withContext
        downloadCancelled = false
        _download.value = DownloadState.Downloading(0f)
        runCatching {
            val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val target = File(dir, "Mola-Galery-" + info.version + ".apk")
            val digest = MessageDigest.getInstance("SHA-256")
            var readTotal = 0L
            val connection = openConnection(url)
            activeConnection = connection
            try {
                val code = connection.responseCode
                check(code in 200..299) { "Download failed: HTTP " + code }
                val total = connection.contentLengthLong.takeIf { it > 0L } ?: info.apkSize
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (downloadCancelled) {
                                target.delete()
                                _download.value = DownloadState.Idle
                                return@withContext
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            readTotal += read
                            total?.let {
                                _download.value = DownloadState.Downloading(
                                    (readTotal.toFloat() / it.toFloat()).coerceIn(0f, 1f)
                                )
                            }
                        }
                    }
                }
            } finally {
                activeConnection = null
                connection.disconnect()
            }
            if (downloadCancelled) {
                target.delete()
                _download.value = DownloadState.Idle
                return@withContext
            }
            val actual = digest.digest().joinToString("") {
                "%02x".format(java.util.Locale.ROOT, it)
            }
            val failure = when {
                info.apkSize != null && readTotal != info.apkSize ->
                    "Downloaded APK size does not match the release"
                info.apkSha256 != null && !info.apkSha256.equals(actual, ignoreCase = true) ->
                    "Downloaded APK failed its SHA-256 check"
                else -> null
            }
            if (failure != null) {
                target.delete()
                error(failure)
            }
            val archive = runCatching {
                context.packageManager.getPackageArchiveInfo(target.absolutePath, 0)
            }.getOrNull()
            if (archive?.packageName != context.packageName) {
                target.delete()
                error("Downloaded APK is not " + context.packageName)
            }
            _download.value = DownloadState.Ready(target)
        }.onFailure { error ->
            _download.value = if (downloadCancelled) {
                DownloadState.Idle
            } else {
                DownloadState.Failed(error.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload() {
        downloadCancelled = true
        activeConnection?.disconnect()
    }

    fun resetDownload() {
        if (_download.value !is DownloadState.Downloading) {
            _download.value = DownloadState.Idle
        }
    }

    fun installApk(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val opened = runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
            if (opened) return
        }
        val archive = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull()
        if (archive?.packageName != context.packageName) {
            file.delete()
            _download.value = DownloadState.Failed("Downloaded APK is not " + context.packageName)
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file
            )
            context.startActivity(
                Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                    .putExtra(Intent.EXTRA_RETURN_RESULT, true)
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_ACTIVITY_NEW_TASK
                    )
            )
        }.onFailure { error ->
            _download.value = DownloadState.Failed(error.message ?: "Could not open installer")
        }
    }

    private fun requestReleases(etag: String?): Triple<Int, String?, String?>? {
        val connection = openConnection(RELEASES_URL)
        if (!etag.isNullOrBlank()) {
            connection.setRequestProperty("If-None-Match", etag)
        }
        return try {
            val code = connection.responseCode
            when {
                code == 304 -> Triple(code, null, etag)
                code in 200..299 -> Triple(
                    code,
                    connection.inputStream.bufferedReader().use { it.readText() },
                    connection.getHeaderField("ETag")
                )
                else -> null
            }
        } catch (error: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Mola-Galery")
        }
    }

    private fun selectUpdateApk(release: JSONObject): JSONObject? {
        val assets = release.optJSONArray("assets") ?: return null
        var fallback: JSONObject? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (asset.optString("state") != "uploaded") continue
            if (name.equals("Mola-Galery.apk", ignoreCase = true)) return asset
            if (fallback == null) fallback = asset
        }
        return fallback
    }

    private fun isVersionTag(version: String): Boolean {
        val base = version.substringBefore('-').substringBefore('+')
        val parts = base.split('.')
        return parts.size in 2..4 && parts.all { part ->
            part.isNotEmpty() && part.all { it.isDigit() }
        }
    }

    private data class ParsedVersion(val parts: List<Int>, val isPreRelease: Boolean)

    private fun parseVersion(raw: String): ParsedVersion {
        val clean = raw.removePrefix("v").removePrefix("V")
        val dash = clean.indexOf('-')
        val base = (if (dash >= 0) clean.substring(0, dash) else clean).substringBefore('+')
        return ParsedVersion(base.split('.').map { it.toIntOrNull() ?: 0 }, dash >= 0)
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val next = parseVersion(latest)
        val installed = parseVersion(current)
        for (index in 0 until maxOf(next.parts.size, installed.parts.size)) {
            val a = next.parts.getOrElse(index) { 0 }
            val b = installed.parts.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return installed.isPreRelease && !next.isPreRelease
    }
}
