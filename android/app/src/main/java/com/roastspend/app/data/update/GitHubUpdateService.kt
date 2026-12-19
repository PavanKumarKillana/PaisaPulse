package com.roastspend.app.data.update

import com.roastspend.domain.update.UpdateMetadata
import com.roastspend.domain.update.UpdatePolicy
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
private data class GitHubAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

@Serializable
data class UpdateJsonDto(
    val versionCode: Int,
    val versionName: String,
    val minSupportedVersionCode: Int = 1,
    val apkUrl: String = "",
    val sha256: String = "",
    val fileSizeBytes: Long = 0L,
    val releaseNotes: String = ""
)

sealed interface UpdateCheckResult {
    data class Success(val metadata: UpdateMetadata, val rawJson: String) : UpdateCheckResult
    data class Error(val message: String, val isRateLimited: Boolean = false) : UpdateCheckResult
}

class GitHubUpdateService(
    private val httpClient: HttpClient = HttpClient(Android) {
        engine {
            connectTimeout = 10_000
            socketTimeout = 15_000
        }
    }
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchLatestRelease(): UpdateCheckResult {
        return try {
            val response = httpClient.get(LATEST_RELEASE_API) {
                header("Accept", "application/vnd.github+json")
                header("User-Agent", "PaisaPulse-Android")
            }
            when (response.status) {
                HttpStatusCode.OK -> parseReleaseResponse(response.bodyAsText())
                HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests -> {
                    UpdateCheckResult.Error(
                        "GitHub API rate limit reached. Please try again later.",
                        isRateLimited = true
                    )
                }
                else -> {
                    UpdateCheckResult.Error("Update check failed (HTTP ${response.status.value}).")
                }
            }
        } catch (_: IOException) {
            UpdateCheckResult.Error("No internet connection. Unable to check for updates.")
        } catch (e: Exception) {
            UpdateCheckResult.Error("Unable to check for updates: ${e.message ?: "Unknown error"}")
        }
    }

    internal suspend fun parseReleaseResponse(body: String): UpdateCheckResult {
        val release = runCatching { json.decodeFromString<GitHubReleaseDto>(body) }.getOrNull()
            ?: return UpdateCheckResult.Error("Invalid release metadata from GitHub.")

        val apkAsset = release.assets.firstOrNull { it.name == APK_ASSET_NAME }
            ?: return UpdateCheckResult.Error("Release does not contain $APK_ASSET_NAME.")

        val updateJsonAsset = release.assets.firstOrNull { it.name == UPDATE_JSON_ASSET_NAME }
            ?: return UpdateCheckResult.Error("Release does not contain $UPDATE_JSON_ASSET_NAME.")

        if (!UpdatePolicy.isTrustedApkUrl(apkAsset.browserDownloadUrl) ||
            !UpdatePolicy.isTrustedApkUrl(updateJsonAsset.browserDownloadUrl)
        ) {
            return UpdateCheckResult.Error("Untrusted release asset URL.")
        }

        val updateJsonText = try {
            val metaResp = httpClient.get(updateJsonAsset.browserDownloadUrl) {
                header("User-Agent", "PaisaPulse-Android")
            }
            if (metaResp.status != HttpStatusCode.OK) {
                return UpdateCheckResult.Error("Failed to download update metadata.")
            }
            metaResp.bodyAsText()
        } catch (_: IOException) {
            return UpdateCheckResult.Error("Network error while fetching update metadata.")
        }

        val metaDto = runCatching { json.decodeFromString<UpdateJsonDto>(updateJsonText) }.getOrNull()
            ?: return UpdateCheckResult.Error("Invalid update.json format.")

        val resolvedApkUrl = metaDto.apkUrl.ifBlank { apkAsset.browserDownloadUrl }
        val resolvedSize = if (metaDto.fileSizeBytes > 0L) metaDto.fileSizeBytes else apkAsset.size
        val resolvedNotes = metaDto.releaseNotes.ifBlank { release.body.ifBlank { release.name } }

        val metadata = UpdateMetadata(
            versionCode = metaDto.versionCode,
            versionName = metaDto.versionName.ifBlank { release.tagName.removePrefix("v") },
            minSupportedVersionCode = metaDto.minSupportedVersionCode,
            apkUrl = resolvedApkUrl,
            sha256 = metaDto.sha256,
            fileSizeBytes = resolvedSize,
            releaseNotes = resolvedNotes,
            publishedAt = release.publishedAt
        )

        if (!UpdatePolicy.isTrustedApkUrl(metadata.apkUrl) || !UpdatePolicy.isValidSha256(metadata.sha256)) {
            return UpdateCheckResult.Error("Update metadata failed security validation.")
        }

        return UpdateCheckResult.Success(metadata, updateJsonText)
    }

    companion object {
        const val LATEST_RELEASE_API =
            "https://api.github.com/repos/PavanKumarKillana/PaisaPulse/releases/latest"
        const val APK_ASSET_NAME = "app-release.apk"
        const val UPDATE_JSON_ASSET_NAME = "update.json"
    }
}
