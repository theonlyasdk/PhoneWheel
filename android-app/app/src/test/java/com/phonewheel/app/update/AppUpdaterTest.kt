package com.phonewheel.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun semverComparisonHandlesMultiDigitAndPrefixes() {
        assertTrue(AppUpdater.isNewerVersion("v1.2.4", "1.2.3"))
        assertTrue(AppUpdater.isNewerVersion("v1.10.0", "1.2.9"))
        assertTrue(AppUpdater.isNewerVersion("2.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.2.3", "1.2.3"))
        assertFalse(AppUpdater.isNewerVersion("v1.2.2", "1.2.3"))
        assertFalse(AppUpdater.isNewerVersion("invalid", "1.2.3"))
        assertEquals(SemVer(listOf(1, 2, 3)), SemVer.parse("v1.2.3-beta1"))
    }

    @Test
    fun parseGitHubReleaseSelectsApkAndSha256() {
        val sampleJson = """
            {
              "tag_name": "v1.3.0",
              "name": "Phone Wheel v1.3.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/theonlyasdk/PhoneWheel/releases/tag/v1.3.0",
              "body": "## What's New\n- **Auto Update:** In-app updates via `GitHub Releases`.",
              "assets": [
                {
                  "name": "PhoneWheelReceiver-v1.3.0.exe",
                  "size": 27514869,
                  "digest": "sha256:78d4c1dced2dab858db1d295ee9c62bcc0cb9c2becaca6c0e4c52209ed7750cb",
                  "browser_download_url": "https://github.com/theonlyasdk/PhoneWheel/releases/download/v1.3.0/PhoneWheelReceiver-v1.3.0.exe"
                },
                {
                  "name": "PhoneWheel-v1.3.0.apk",
                  "size": 3040659,
                  "digest": "sha256:460bff842cd690cda11315317b7bd21bc0037a72dd5fd8f29eaeb39ffce6f63e",
                  "browser_download_url": "https://github.com/theonlyasdk/PhoneWheel/releases/download/v1.3.0/PhoneWheel-v1.3.0.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdater.parseGitHubRelease(sampleJson)
        assertNotNull(info)
        assertEquals("v1.3.0", info!!.tagName)
        assertEquals("PhoneWheel-v1.3.0.apk", info.apkName)
        assertEquals(3040659L, info.sizeBytes)
        assertEquals(
            "460bff842cd690cda11315317b7bd21bc0037a72dd5fd8f29eaeb39ffce6f63e",
            info.sha256Hex,
        )
        assertTrue(info.releaseNotes.contains("What's New"))
        assertFalse(info.releaseNotes.contains("**"))
        assertFalse(info.releaseNotes.contains("`"))
    }

    @Test
    fun parseGitHubReleaseRejectsDraftPrereleaseOrMissingApk() {
        val prerelease = """
            {
              "tag_name": "v1.3.0",
              "draft": false,
              "prerelease": true,
              "assets": [{"name": "PhoneWheel-v1.3.0.apk", "browser_download_url": "https://example.com/a.apk"}]
            }
        """.trimIndent()
        assertNull(AppUpdater.parseGitHubRelease(prerelease))

        val exeOnly = """
            {
              "tag_name": "v1.3.0",
              "draft": false,
              "prerelease": false,
              "assets": [{"name": "PhoneWheelReceiver-v1.3.0.exe", "browser_download_url": "https://example.com/a.exe"}]
            }
        """.trimIndent()
        assertNull(AppUpdater.parseGitHubRelease(exeOnly))
    }
}
