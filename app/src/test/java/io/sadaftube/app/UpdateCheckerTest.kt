package io.sadaftube.app

import io.sadaftube.app.data.network.UpdateChecker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `selectApkDownloadUrl matches debug build to debug apk and release build to signed release apk`() {
        val checker = UpdateChecker(OkHttpClient())
        val assets = Json.parseToJsonElement(
            """
            [
              { "name": "RedTube-v1.2.1-debug.apk", "browser_download_url": "https://example.com/debug.apk" },
              { "name": "RedTube-v1.2.1.apk", "browser_download_url": "https://example.com/release.apk" }
            ]
            """.trimIndent()
        ) as JsonArray

        assertEquals("https://example.com/debug.apk", checker.selectApkDownloadUrl(assets, isDebugBuild = true))
        assertEquals("https://example.com/release.apk", checker.selectApkDownloadUrl(assets, isDebugBuild = false))
    }

    @Test
    fun `selectApkDownloadUrl never offers debug or unsigned apk to a release install`() {
        val checker = UpdateChecker(OkHttpClient())
        val assets = Json.parseToJsonElement(
            """
            [
              { "name": "RedTube-v1.2.1-debug.apk", "browser_download_url": "https://example.com/debug.apk" },
              { "name": "RedTube-v1.2.1-release-unsigned.apk", "browser_download_url": "https://example.com/unsigned.apk" }
            ]
            """.trimIndent()
        ) as JsonArray

        assertEquals("https://example.com/debug.apk", checker.selectApkDownloadUrl(assets, isDebugBuild = true))
        assertNull(checker.selectApkDownloadUrl(assets, isDebugBuild = false))
    }
}
