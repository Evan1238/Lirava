package com.lirava.music.data.update

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.lirava.music.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI

@Immutable
data class AppReleaseInfo(
    val versionName: String,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long?,
    val publishedAt: String?,
)

@Immutable
data class AppUpdateUiState(
    val availableUpdate: AppReleaseInfo? = null,
    val isChecking: Boolean = false,
    val isUpToDateNotice: Boolean = false,
    val downloadProgress: Float? = null,
    val errorMessage: String? = null,
    val dismissedTag: String? = null,
)

/**
 * Checks GitHub public Releases for newer Lirava builds, streams APK downloads over HTTPS,
 * and hands the cached APK to Android's package installer via FileProvider.
 */
class AppUpdateManager(
    context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var noticeJob: Job? = null

    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    fun checkForUpdates(manual: Boolean = false) {
        if (checkJob?.isActive == true) return
        noticeJob?.cancel()
        checkJob = scope.launch {
            _state.update {
                it.copy(
                    isChecking = true,
                    isUpToDateNotice = false,
                    errorMessage = if (manual) null else it.errorMessage,
                )
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url(LATEST_RELEASE_API_URL)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "Lirava-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (resp.code == 404) {
                            return@use null
                        }
                        if (!resp.isSuccessful) {
                            throw IOException("GitHub API HTTP ${resp.code}")
                        }
                        val body = resp.body.string()
                        parseLatestReleaseJson(body, BuildConfig.VERSION_NAME)
                    }
                }
            }
            result.fold(
                onSuccess = { release ->
                    if (release != null) {
                        _state.update {
                            it.copy(
                                availableUpdate = release,
                                isChecking = false,
                                isUpToDateNotice = false,
                                errorMessage = null,
                                dismissedTag = if (manual) null else it.dismissedTag,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                availableUpdate = null,
                                isChecking = false,
                                isUpToDateNotice = manual,
                                errorMessage = null,
                            )
                        }
                        if (manual) {
                            noticeJob = scope.launch {
                                delay(4000L)
                                _state.update { it.copy(isUpToDateNotice = false) }
                            }
                        }
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(
                            isChecking = false,
                            errorMessage = if (manual) (err.message ?: "Failed to check for updates") else it.errorMessage,
                        )
                    }
                },
            )
        }
    }

    fun dismissUpdate() {
        _state.update { it.copy(dismissedTag = it.availableUpdate?.tagName) }
    }

    fun openReleasePage(context: Context, release: AppReleaseInfo) {
        if (!isTrustedUpdateDownloadUrl(release.htmlUrl)) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(release.htmlUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun downloadAndInstallUpdate(context: Context, release: AppReleaseInfo) {
        if (downloadJob?.isActive == true) return
        val downloadUrl = release.apkDownloadUrl?.takeIf { isTrustedUpdateDownloadUrl(it) }
        if (downloadUrl == null) {
            openReleasePage(context, release)
            return
        }

        downloadJob = scope.launch {
            _state.update { it.copy(downloadProgress = 0f, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(appContext.cacheDir, "updates").apply {
                        mkdirs()
                        listFiles()?.forEach { old -> old.delete() }
                    }
                    val safeName = sanitizeApkFileName(release.apkFileName ?: "Lirava-${release.versionName}.apk")
                    val targetFile = File(dir, safeName)

                    val req = Request.Builder()
                        .url(downloadUrl)
                        .header("User-Agent", "Lirava-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()

                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("Failed to download APK (HTTP ${resp.code})")
                        }
                        val body = resp.body
                        val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes ?: -1L
                        val buf = ByteArray(16 * 1024)
                        var copied = 0L
                        var lastEmit = -1
                        body.byteStream().use { input ->
                            FileOutputStream(targetFile).use { output ->
                                while (true) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    copied += read
                                    if (totalBytes > 0L) {
                                        val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                        if (pct != lastEmit) {
                                            lastEmit = pct
                                            _state.update { it.copy(downloadProgress = pct / 100f) }
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }
                    }
                    targetFile
                }
            }

            result.fold(
                onSuccess = { apkFile ->
                    _state.update { it.copy(downloadProgress = 1f) }
                    withContext(Dispatchers.Main) {
                        val launched = runCatching {
                            val uri = FileProvider.getUriForFile(
                                appContext,
                                "${appContext.packageName}.fileprovider",
                                apkFile,
                            )
                            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(installIntent)
                        }.isSuccess
                        _state.update {
                            it.copy(
                                downloadProgress = null,
                                errorMessage = if (launched) null else "Could not open the APK installer. Use Open on GitHub.",
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(
                            downloadProgress = null,
                            errorMessage = err.message ?: "Failed to download update. Try Open on GitHub.",
                        )
                    }
                },
            )
        }
    }

    companion object {
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/Evan1238/Lirava/releases/latest"

        private val json = Json { ignoreUnknownKeys = true }
        private val TRUSTED_UPDATE_HOSTS = setOf("github.com", "githubusercontent.com")

        fun compareSemVer(remoteVersion: String, currentVersion: String): Int {
            val remoteParts = parseNumericVersionParts(remoteVersion)
            val currentParts = parseNumericVersionParts(currentVersion)
            val len = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until len) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r.compareTo(c)
            }
            return 0
        }

        private fun parseNumericVersionParts(raw: String): List<Int> {
            val clean = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (clean.isEmpty()) return listOf(0)
            return clean.split('.').map { seg -> seg.toIntOrNull() ?: 0 }
        }

        fun isTrustedUpdateDownloadUrl(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank()) return false
            val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
            if (!parsed.scheme.equals("https", ignoreCase = true)) return false
            val host = parsed.host?.lowercase()?.trimEnd('.') ?: return false
            return TRUSTED_UPDATE_HOSTS.any { allowed ->
                host == allowed || host.endsWith(".$allowed")
            }
        }

        fun parseLatestReleaseJson(rawJson: String, currentVersion: String): AppReleaseInfo? {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
            if (root["draft"]?.jsonPrimitive?.booleanOrNull == true) return null
            if (root["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return null

            val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (tagName.isEmpty()) return null
            val cleanVersion = tagName.removePrefix("v").removePrefix("V")
            if (compareSemVer(cleanVersion, currentVersion) <= 0) return null

            val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!isTrustedUpdateDownloadUrl(htmlUrl)) return null

            val title = root["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Lirava $tagName"
            val notes = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val publishedAt = root["published_at"]?.jsonPrimitive?.contentOrNull?.trim()

            val assets = root["assets"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }
            val apkAsset = pickBestApkAsset(assets)
            val apkUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
                ?.takeIf { isTrustedUpdateDownloadUrl(it) }
            val apkName = apkAsset?.get("name")?.jsonPrimitive?.contentOrNull
            val apkSize = apkAsset?.get("size")?.jsonPrimitive?.longOrNull

            return AppReleaseInfo(
                versionName = cleanVersion,
                tagName = tagName,
                title = title,
                releaseNotes = notes,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                publishedAt = publishedAt,
            )
        }

        private fun pickBestApkAsset(assets: List<JsonObject>): JsonObject? {
            val apkAssets = assets.filter { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull
                name.endsWith(".apk", ignoreCase = true) && isTrustedUpdateDownloadUrl(url)
            }
            if (apkAssets.isEmpty()) return null
            return apkAssets.firstOrNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                !name.contains("debug") && !name.contains("benchmark")
            } ?: apkAssets.first()
        }

        private fun sanitizeApkFileName(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .ifBlank { "lirava-update.apk" }
            return if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
        }
    }
}
