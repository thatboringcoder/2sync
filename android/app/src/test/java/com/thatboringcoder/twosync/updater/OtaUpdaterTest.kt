package com.thatboringcoder.twosync.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaUpdaterTest {

    @Test
    fun `semantic version comparisons work accurately`() {
        assertTrue(OtaUpdater.isNewerVersion("v1.2.0", "1.1.0"))
        assertTrue(OtaUpdater.isNewerVersion("1.1.1", "1.1.0"))
        assertTrue(OtaUpdater.isNewerVersion("v1.10.0", "1.2.0"))
        assertTrue(OtaUpdater.isNewerVersion("2.0.0", "1.9.9"))

        assertFalse(OtaUpdater.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(OtaUpdater.isNewerVersion("1.0.9", "1.1.0"))
        assertFalse(OtaUpdater.isNewerVersion("v0.9.5", "1.0.0"))
    }

    @Test
    fun `parses GitHub release JSON with APK asset`() {
        val sample = """
            {
              "tag_name": "v1.2.0",
              "name": "2sync v1.2.0",
              "body": "- Polished Material You UI\n- Added OTA updates",
              "html_url": "https://github.com/thatboringcoder/2sync/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "README.txt",
                  "browser_download_url": "https://example.com/README.txt",
                  "size": 100
                },
                {
                  "name": "2sync-v1.2.0.apk",
                  "browser_download_url": "https://example.com/2sync-v1.2.0.apk",
                  "size": 17500000
                }
              ]
            }
        """.trimIndent()

        val parsed = OtaUpdater.parseReleaseJson(sample)
        assertNotNull(parsed)
        assertEquals("1.2.0", parsed!!.versionName)
        assertEquals("2sync-v1.2.0.apk", parsed.apkName)
        assertEquals("https://example.com/2sync-v1.2.0.apk", parsed.apkDownloadUrl)
        assertEquals(17500000L, parsed.apkSizeBytes)
    }
}
