package io.sadaftube.app.data.network

import io.sadaftube.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

data class UpdateCheckResult(
    val currentAppVersion: String,
    val latestAppVersion: String?,
    val appUpdateAvailable: Boolean,
    val apkDownloadUrl: String?,
    val releasePageUrl: String?,
    val currentExtractorVersion: String,
    val latestExtractorVersion: String?,
    val extractorUpdateAvailable: Boolean
)

/**
 * Checks GitHub Releases for both:
 * 1. Newer RedTube app APK releases (one-tap download from GitHub Releases)
 * 2. Newer upstream NewPipeExtractor releases
 */
class UpdateChecker(
    private val okHttpClient: OkHttpClient
) {
    companion object {
        const val BUNDLED_EXTRACTOR_VERSION = "v0.27.2"
        private const val APP_LATEST_RELEASE_API =
            "https://api.github.com/repos/shadowrunner12/RedTube/releases/latest"
        private const val EXTRACTOR_LATEST_RELEASE_API =
            "https://api.github.com/repos/TeamNewPipe/NewPipeExtractor/releases/latest"
    }

    suspend fun checkForUpdates(): Result<UpdateCheckResult> = withContext(Dispatchers.IO) {
        runCatching {
            val currentApp = BuildConfig.VERSION_NAME.removeSuffix("-debug")
            val appRelease = fetchReleaseJson(APP_LATEST_RELEASE_API)
            val latestAppTag = appRelease?.get("tag_name")?.jsonPrimitive?.contentOrNull
            val latestAppClean = latestAppTag?.removePrefix("v")
            val releaseHtmlUrl = appRelease?.get("html_url")?.jsonPrimitive?.contentOrNull
            val assets = appRelease?.get("assets") as? JsonArray
            val apkUrl = selectApkDownloadUrl(assets, isDebugBuild = BuildConfig.DEBUG)

            val extractorRelease = fetchReleaseJson(EXTRACTOR_LATEST_RELEASE_API)
            val latestExtractorTag = extractorRelease?.get("tag_name")?.jsonPrimitive?.contentOrNull

            UpdateCheckResult(
                currentAppVersion = "v$currentApp",
                latestAppVersion = latestAppTag,
                appUpdateAvailable = latestAppClean != null && isNewerVersion(latestAppClean, currentApp),
                apkDownloadUrl = apkUrl,
                releasePageUrl = releaseHtmlUrl,
                currentExtractorVersion = BUNDLED_EXTRACTOR_VERSION,
                latestExtractorVersion = latestExtractorTag,
                extractorUpdateAvailable = latestExtractorTag != null &&
                    isNewerVersion(
                        latestExtractorTag.removePrefix("v"),
                        BUNDLED_EXTRACTOR_VERSION.removePrefix("v")
                    )
            )
        }
    }

    private fun fetchReleaseJson(url: String): JsonObject? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "RedTube-Android")
            .build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                Json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject
            }
        }.getOrNull()
    }

    internal fun selectApkDownloadUrl(assets: JsonArray?, isDebugBuild: Boolean): String? {
        val entries = assets?.mapNotNull { it as? JsonObject } ?: return null
        val match = if (isDebugBuild) {
            entries.firstOrNull { obj ->
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith("-debug.apk")
            }
        } else {
            entries.firstOrNull { obj ->
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith(".apk") && !name.endsWith("-debug.apk") && !name.contains("unsigned")
            }
        }
        return match?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
    }

    internal fun isNewerVersion(candidate: String, current: String): Boolean {
        val a = candidate.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val b = current.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }
}
