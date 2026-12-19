package com.roastspend.app.data.update

import android.content.Context
import android.os.StatFs
import com.roastspend.domain.update.UpdateMetadata
import com.roastspend.domain.update.UpdatePolicy
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float
    ) : DownloadState
    data object Verifying : DownloadState
    data class Ready(val apkFile: File) : DownloadState
    data class Error(val message: String) : DownloadState
}

class ApkDownloader(
    private val context: Context,
    private val httpClient: HttpClient = HttpClient(Android) {
        engine {
            connectTimeout = 15_000
            socketTimeout = 30_000
        }
    }
) {
    fun downloadApk(metadata: UpdateMetadata): Flow<DownloadState> = flow {
        if (!UpdatePolicy.isTrustedApkUrl(metadata.apkUrl)) {
            emit(DownloadState.Error("Untrusted download URL."))
            return@flow
        }
        if (!UpdatePolicy.isValidSha256(metadata.sha256)) {
            emit(DownloadState.Error("Invalid checksum in update metadata."))
            return@flow
        }

        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val availableBytes = StatFs(updatesDir.absolutePath).availableBytes
        val requiredBytes = metadata.fileSizeBytes + 5_000_000L
        if (availableBytes < requiredBytes) {
            emit(DownloadState.Error("Not enough storage space to download update."))
            return@flow
        }

        val tempFile = File(updatesDir, "app-release.apk.tmp")
        val targetFile = File(updatesDir, "app-release.apk")
        tempFile.delete()

        try {
            httpClient.prepareGet(metadata.apkUrl).execute { response ->
                if (response.status != HttpStatusCode.OK) {
                    emit(DownloadState.Error("Download failed (HTTP ${response.status.value})."))
                    return@execute
                }

                val channel = response.bodyAsChannel()
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                val total = metadata.fileSizeBytes

                FileOutputStream(tempFile).use { output ->
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val progress = if (total > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        emit(DownloadState.Downloading(downloaded, total, progress))
                    }
                }

                emit(DownloadState.Verifying)

                if (total > 0L && tempFile.length() != total) {
                    tempFile.delete()
                    emit(DownloadState.Error("Downloaded file size mismatch."))
                    return@execute
                }

                val actualSha256 = computeSha256(tempFile)
                if (!actualSha256.equals(metadata.sha256.trim(), ignoreCase = true)) {
                    tempFile.delete()
                    emit(DownloadState.Error("Checksum verification failed. Update discarded."))
                    return@execute
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                emit(DownloadState.Ready(targetFile))
            }
        } catch (e: Exception) {
            tempFile.delete()
            emit(DownloadState.Error("Download interrupted: ${e.message ?: "Network error"}"))
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
