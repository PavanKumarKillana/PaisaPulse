package com.roastspend.app.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roastspend.app.BuildConfig
import com.roastspend.app.data.update.DownloadState
import com.roastspend.domain.update.UpdateMetadata
import java.io.File

@Composable
fun UpdateDialog(
    metadata: UpdateMetadata,
    isMandatory: Boolean,
    downloadState: DownloadState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (File) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {
            if (!isMandatory && downloadState !is DownloadState.Downloading) {
                onDismiss()
            }
        },
        title = {
            Text(
                text = if (isMandatory) "Required Update Available" else "Update Available",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "New version ${metadata.versionName} (Current: ${BuildConfig.VERSION_NAME})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (metadata.releaseNotes.isNotBlank()) {
                    Text(
                        text = metadata.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                when (downloadState) {
                    is DownloadState.Idle -> Unit
                    is DownloadState.Downloading -> {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        val percent = (downloadState.progress * 100).toInt()
                        Text(
                            text = "Downloading... $percent%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    is DownloadState.Verifying -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Verifying package checksum...",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    is DownloadState.Ready -> {
                        Text(
                            text = "Update downloaded and verified. Ready to install.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    is DownloadState.Error -> {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (downloadState) {
                is DownloadState.Idle, is DownloadState.Error -> {
                    Button(onClick = onStartDownload) {
                        Text(if (downloadState is DownloadState.Error) "Retry" else "Update Now")
                    }
                }
                is DownloadState.Downloading -> {
                    OutlinedButton(onClick = onCancelDownload) {
                        Text("Cancel")
                    }
                }
                is DownloadState.Verifying -> {
                    Button(onClick = {}, enabled = false) {
                        Text("Verifying...")
                    }
                }
                is DownloadState.Ready -> {
                    Button(onClick = { onInstallApk(downloadState.apkFile) }) {
                        Text("Install Update")
                    }
                }
            }
        },
        dismissButton = {
            if (!isMandatory && downloadState !is DownloadState.Downloading && downloadState !is DownloadState.Verifying) {
                TextButton(onClick = onDismiss) {
                    Text("Later")
                }
            }
        }
    )
}
