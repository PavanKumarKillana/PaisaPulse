package com.roastspend.domain.update

data class UpdateMetadata(
    val versionCode: Int,
    val versionName: String,
    val minSupportedVersionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val fileSizeBytes: Long,
    val releaseNotes: String,
    val publishedAt: String = ""
)

sealed interface UpdateDecision {
    data object NoUpdate : UpdateDecision
    data class OptionalUpdate(val metadata: UpdateMetadata) : UpdateDecision
    data class MandatoryUpdate(val metadata: UpdateMetadata) : UpdateDecision
}

object UpdatePolicy {
    private const val TRUSTED_GITHUB_PREFIX =
        "https://github.com/PavanKumarKillana/PaisaPulse/releases/download/"
    private const val TRUSTED_OBJECTS_PREFIX =
        "https://objects.githubusercontent.com/"
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")

    fun evaluate(
        installedVersionCode: Int,
        latest: UpdateMetadata?,
        dismissedVersionCode: Int?
    ): UpdateDecision {
        if (latest == null) return UpdateDecision.NoUpdate
        if (latest.versionCode <= installedVersionCode) return UpdateDecision.NoUpdate
        if (!isTrustedApkUrl(latest.apkUrl)) return UpdateDecision.NoUpdate
        if (latest.fileSizeBytes <= 0L) return UpdateDecision.NoUpdate
        if (!isValidSha256(latest.sha256)) return UpdateDecision.NoUpdate

        if (installedVersionCode < latest.minSupportedVersionCode) {
            return UpdateDecision.MandatoryUpdate(latest)
        }
        if (dismissedVersionCode != null && dismissedVersionCode >= latest.versionCode) {
            return UpdateDecision.NoUpdate
        }
        return UpdateDecision.OptionalUpdate(latest)
    }

    fun isTrustedApkUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith(TRUSTED_GITHUB_PREFIX) ||
            trimmed.startsWith(TRUSTED_OBJECTS_PREFIX)
    }

    fun isValidSha256(hash: String): Boolean = SHA256_REGEX.matches(hash.trim())
}
