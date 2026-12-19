package com.roastspend.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {

    private val validSha = "a".repeat(64)
    private val validUrl = "https://github.com/PavanKumarKillana/PaisaPulse/releases/download/v1.0.2/app-release.apk"

    private fun sampleMetadata(
        versionCode: Int = 2,
        minSupportedVersionCode: Int = 1,
        apkUrl: String = validUrl,
        sha256: String = validSha,
        fileSizeBytes: Long = 5_000_000L
    ) = UpdateMetadata(
        versionCode = versionCode,
        versionName = "1.0.$versionCode",
        minSupportedVersionCode = minSupportedVersionCode,
        apkUrl = apkUrl,
        sha256 = sha256,
        fileSizeBytes = fileSizeBytes,
        releaseNotes = "Bug fixes"
    )

    @Test
    fun `returns NoUpdate when installed version equals latest`() {
        val decision = UpdatePolicy.evaluate(2, sampleMetadata(versionCode = 2), null)
        assertEquals(UpdateDecision.NoUpdate, decision)
    }

    @Test
    fun `returns OptionalUpdate when newer version available and not dismissed`() {
        val meta = sampleMetadata(versionCode = 3, minSupportedVersionCode = 1)
        val decision = UpdatePolicy.evaluate(2, meta, dismissedVersionCode = 2)
        assertEquals(UpdateDecision.OptionalUpdate(meta), decision)
    }

    @Test
    fun `returns NoUpdate when optional update was dismissed`() {
        val meta = sampleMetadata(versionCode = 3, minSupportedVersionCode = 1)
        val decision = UpdatePolicy.evaluate(2, meta, dismissedVersionCode = 3)
        assertEquals(UpdateDecision.NoUpdate, decision)
    }

    @Test
    fun `returns MandatoryUpdate even if dismissed when below minSupportedVersionCode`() {
        val meta = sampleMetadata(versionCode = 3, minSupportedVersionCode = 2)
        val decision = UpdatePolicy.evaluate(1, meta, dismissedVersionCode = 3)
        assertEquals(UpdateDecision.MandatoryUpdate(meta), decision)
    }

    @Test
    fun `rejects untrusted apk url`() {
        val meta = sampleMetadata(apkUrl = "https://evil.example.com/app-release.apk")
        assertEquals(UpdateDecision.NoUpdate, UpdatePolicy.evaluate(1, meta, null))
        assertFalse(UpdatePolicy.isTrustedApkUrl("https://evil.example.com/app-release.apk"))
    }

    @Test
    fun `rejects invalid sha256`() {
        val meta = sampleMetadata(sha256 = "not-a-sha")
        assertEquals(UpdateDecision.NoUpdate, UpdatePolicy.evaluate(1, meta, null))
        assertTrue(UpdatePolicy.isValidSha256(validSha))
        assertFalse(UpdatePolicy.isValidSha256("1234"))
    }
}
