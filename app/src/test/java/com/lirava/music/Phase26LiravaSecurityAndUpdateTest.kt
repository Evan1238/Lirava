package com.lirava.music

import com.lirava.music.data.security.SecretVault
import com.lirava.music.data.update.AppUpdateManager
import com.lirava.music.ui.sync.isTrustedGoogleAuthUrl
import com.lirava.music.ui.sync.isYoutubeMusicOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase26LiravaSecurityAndUpdateTest {

    @Test
    fun compareSemVerHandlesMajorMinorPatchAndPrefixes() {
        assertTrue(AppUpdateManager.compareSemVer("v2.1.1", "2.1.0") > 0)
        assertTrue(AppUpdateManager.compareSemVer("2.2.0", "2.1.9") > 0)
        assertEquals(0, AppUpdateManager.compareSemVer("v2.1.0", "2.1.0"))
        assertTrue(AppUpdateManager.compareSemVer("2.0.9", "2.1.0") < 0)
    }

    @Test
    fun parseLatestReleaseJsonAcceptsPublicReleaseAndRejectsDraftOrPrerelease() {
        val publicJson = """
            {
              "tag_name": "v2.2.0",
              "name": "Lirava v2.2.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/Evan1238/Lirava/releases/tag/v2.2.0",
              "published_at": "2026-12-10T10:00:00Z",
              "body": "- Improved poster speed\n- Bug fixes",
              "assets": [
                {
                  "name": "Lirava-v2.2.0-debug.apk",
                  "size": 12000000,
                  "browser_download_url": "https://github.com/Evan1238/Lirava/releases/download/v2.2.0/Lirava-v2.2.0-debug.apk"
                },
                {
                  "name": "Lirava-v2.2.0-release.apk",
                  "size": 48500000,
                  "browser_download_url": "https://github.com/Evan1238/Lirava/releases/download/v2.2.0/Lirava-v2.2.0-release.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseLatestReleaseJson(publicJson, "2.1.0")
        assertNotNull(parsed)
        assertEquals("2.2.0", parsed!!.versionName)
        assertEquals("Lirava-v2.2.0-release.apk", parsed.apkFileName)
        assertEquals(48500000L, parsed.apkSizeBytes)

        assertNull(AppUpdateManager.parseLatestReleaseJson(publicJson, "2.2.0"))
        assertNull(AppUpdateManager.parseLatestReleaseJson(publicJson.replace("\"draft\": false", "\"draft\": true"), "2.1.0"))
        assertNull(AppUpdateManager.parseLatestReleaseJson(publicJson.replace("\"prerelease\": false", "\"prerelease\": true"), "2.1.0"))
    }

    @Test
    fun parseLatestReleaseJsonRejectsUntrustedHttpLinks() {
        val insecureJson = """
            {
              "tag_name": "v2.2.0",
              "draft": false,
              "prerelease": false,
              "html_url": "http://github.com/Evan1238/Lirava/releases/tag/v2.2.0",
              "assets": []
            }
        """.trimIndent()

        assertNull(AppUpdateManager.parseLatestReleaseJson(insecureJson, "2.1.0"))
        assertFalse(AppUpdateManager.isTrustedUpdateDownloadUrl("https://evil.example.com/app.apk"))
        assertTrue(AppUpdateManager.isTrustedUpdateDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/123.apk"))
    }

    @Test
    fun secretVaultReadsLegacyPlaintextTransparently() {
        assertEquals("legacy-token", SecretVault.decrypt("legacy-token"))
        assertNull(SecretVault.decrypt(null))
        assertFalse(SecretVault.isEncrypted("legacy-token"))
        assertTrue(SecretVault.isEncrypted("enc:v1:abc"))
    }

    @Test
    fun googleAuthWebViewAllowlistRejectsPhishingAndNonHttps() {
        assertTrue(isTrustedGoogleAuthUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F"))
        assertTrue(isTrustedGoogleAuthUrl("https://music.youtube.com/"))
        assertTrue(isYoutubeMusicOrigin("https://music.youtube.com/library"))

        assertFalse(isTrustedGoogleAuthUrl("http://accounts.google.com/"))
        assertFalse(isTrustedGoogleAuthUrl("file:///etc/passwd"))
        assertFalse(isTrustedGoogleAuthUrl("https://accounts.google.com.evil.com/"))
        assertFalse(isYoutubeMusicOrigin("https://music.youtube.com.evil.com/"))
    }
}
