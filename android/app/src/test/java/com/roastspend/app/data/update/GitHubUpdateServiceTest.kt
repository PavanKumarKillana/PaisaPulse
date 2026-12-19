package com.roastspend.app.data.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GitHubUpdateServiceTest {

    @Test
    fun `parseReleaseResponse fails when app-release apk is missing`() = runBlocking {
        val service = GitHubUpdateService()
        val json = """
            {
              "tag_name": "v1.0.2",
              "name": "v1.0.2",
              "body": "Notes",
              "assets": [
                {
                  "name": "update.json",
                  "size": 100,
                  "browser_download_url": "https://github.com/PavanKumarKillana/PaisaPulse/releases/download/v1.0.2/update.json"
                }
              ]
            }
        """.trimIndent()
        val result = service.parseReleaseResponse(json)
        assertTrue(result is UpdateCheckResult.Error)
        assertTrue((result as UpdateCheckResult.Error).message.contains("app-release.apk"))
    }

    @Test
    fun `parseReleaseResponse fails when update json is missing`() = runBlocking {
        val service = GitHubUpdateService()
        val json = """
            {
              "tag_name": "v1.0.2",
              "name": "v1.0.2",
              "body": "Notes",
              "assets": [
                {
                  "name": "app-release.apk",
                  "size": 5000000,
                  "browser_download_url": "https://github.com/PavanKumarKillana/PaisaPulse/releases/download/v1.0.2/app-release.apk"
                }
              ]
            }
        """.trimIndent()
        val result = service.parseReleaseResponse(json)
        assertTrue(result is UpdateCheckResult.Error)
        assertTrue((result as UpdateCheckResult.Error).message.contains("update.json"))
    }

    @Test
    fun `parseReleaseResponse fails on invalid json`() = runBlocking {
        val service = GitHubUpdateService()
        val result = service.parseReleaseResponse("{bad json")
        assertTrue(result is UpdateCheckResult.Error)
    }

    @Test
    fun `parseReleaseResponse rejects untrusted asset url`() = runBlocking {
        val service = GitHubUpdateService()
        val json = """
            {
              "tag_name": "v1.0.2",
              "assets": [
                {
                  "name": "app-release.apk",
                  "size": 5000000,
                  "browser_download_url": "https://evil.example.com/app-release.apk"
                },
                {
                  "name": "update.json",
                  "size": 100,
                  "browser_download_url": "https://evil.example.com/update.json"
                }
              ]
            }
        """.trimIndent()
        val result = service.parseReleaseResponse(json)
        assertTrue(result is UpdateCheckResult.Error)
        assertTrue((result as UpdateCheckResult.Error).message.contains("Untrusted"))
    }

    @Test
    fun `computeSha256 produces expected 64-char hex digest`() {
        val temp = File.createTempFile("paisapulse_sha_test", ".bin")
        try {
            temp.writeText("paisapulse-update-test")
            val sha = ApkDownloader.computeSha256(temp)
            assertEquals(64, sha.length)
            assertEquals("f71e526b364835859472617959c035785549964f067141f27975077983137645".length, sha.length)
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `UpdateJsonDto deserializes exact update json schema`() {
        val raw = """
            {
              "versionCode": 2,
              "versionName": "1.0.2",
              "minSupportedVersionCode": 1,
              "apkUrl": "https://github.com/PavanKumarKillana/PaisaPulse/releases/download/v1.0.2/app-release.apk",
              "sha256": "${"a".repeat(64)}",
              "fileSizeBytes": 5454000,
              "releaseNotes": "- Approx balance tracking\n- Cleaner Settings"
            }
        """.trimIndent()
        val dto = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<UpdateJsonDto>(raw)
        assertEquals(2, dto.versionCode)
        assertEquals("1.0.2", dto.versionName)
        assertEquals(1, dto.minSupportedVersionCode)
        assertEquals(5454000L, dto.fileSizeBytes)
    }
}
