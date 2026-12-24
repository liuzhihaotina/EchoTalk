package com.echotalk.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.echotalk.BuildConfig
import com.echotalk.update.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * State for the "check → download → install" update flow.
 *
 * One instance is created in MainScreen and shared with SettingsScreen, so
 * the startup auto-check and the manual "Check for updates" button both feed
 * the same UI.
 */
@Stable
class UpdateUiState internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var available by mutableStateOf<UpdateChecker.CheckResult.UpdateAvailable?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var showReleasesLink by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf<Float?>(null)
        private set
    var downloadError by mutableStateOf<String?>(null)
        private set
    var awaitingInstallPermission by mutableStateOf(false)
        private set

    /** Manual check triggered from Settings. Surfaces status text for every outcome. */
    fun checkNow() = runCheck(manual = true)

    /**
     * Silent check meant for app startup. Throttled to once per
     * [UpdateChecker.AUTO_CHECK_INTERVAL_MS] and only shows UI when an update
     * actually exists.
     */
    fun autoCheckIfDue(enabled: Boolean) {
        if (!enabled || checking) return
        val sinceLast = System.currentTimeMillis() - UpdateChecker.lastCheckAt(context)
        if (sinceLast < UpdateChecker.AUTO_CHECK_INTERVAL_MS) return
        runCheck(manual = false)
    }

    private fun runCheck(manual: Boolean) {
        if (checking) return
        checking = true
        if (manual) {
            statusMessage = null
            showReleasesLink = false
        }
        scope.launch {
            val result = UpdateChecker.check()
            checking = false
            val reachable = result !is UpdateChecker.CheckResult.NetworkUnreachable &&
                result !is UpdateChecker.CheckResult.Error
            if (reachable) UpdateChecker.markChecked(context)
            when (result) {
                is UpdateChecker.CheckResult.UpdateAvailable -> available = result
                is UpdateChecker.CheckResult.UpToDate ->
                    if (manual) statusMessage =
                        "You're on the latest version (v${BuildConfig.VERSION_NAME})."
                is UpdateChecker.CheckResult.NoReleaseAvailable ->
                    if (manual) statusMessage = "No release has been published yet."
                is UpdateChecker.CheckResult.NoApkAsset ->
                    if (manual) statusMessage =
                        "Release ${result.tagName} exists but has no APK attached."
                is UpdateChecker.CheckResult.Forbidden -> if (manual) {
                    statusMessage =
                        "GitHub is rate-limiting or blocking this network. Open the releases page to download manually."
                    showReleasesLink = true
                }
                is UpdateChecker.CheckResult.NetworkUnreachable ->
                    if (manual) statusMessage =
                        "Couldn't reach GitHub. Check your connection and try again."
                is UpdateChecker.CheckResult.Error ->
                    if (manual) statusMessage = "Update check failed: ${result.message}"
            }
        }
    }

    /** Starts downloading the available update, then launches the installer. */
    fun startDownload() {
        val update = available ?: return
        if (downloadProgress != null) return
        downloadError = null
        downloadProgress = 0f
        scope.launch {
            val result = UpdateChecker.download(context, update.apkUrl, update.versionName) { p ->
                downloadProgress = p
            }
            when (result) {
                is UpdateChecker.DownloadResult.Success -> {
                    downloadProgress = null
                    if (UpdateChecker.canInstall(context)) {
                        if (UpdateChecker.installApk(context, result.file)) {
                            available = null
                        } else {
                            downloadError = "Couldn't launch the system installer."
                        }
                    } else {
                        // User needs to grant "install unknown apps". The file
                        // stays staged; onResume() resumes the install once
                        // the permission is granted.
                        awaitingInstallPermission = true
                    }
                }
                is UpdateChecker.DownloadResult.Error -> {
                    downloadProgress = null
                    downloadError = result.message
                }
            }
        }
    }

    fun openInstallSettings() = UpdateChecker.openInstallPermissionSettings(context)

    /**
     * Called on ON_RESUME. If the user just granted the install permission
     * (or the Activity was recreated mid-flow), fire the pending installer
     * without making them navigate the dialog again.
     */
    fun onResume() {
        if (!UpdateChecker.canInstall(context)) return
        awaitingInstallPermission = false
        val pendingFile = UpdateChecker.resumablePendingFile(context) ?: return
        if (UpdateChecker.installApk(context, pendingFile)) {
            available = null
            downloadProgress = null
            downloadError = null
        }
    }

    fun dismissDialog() {
        if (downloadProgress != null) return
        available = null
        downloadError = null
        awaitingInstallPermission = false
    }
}

@Composable
fun rememberUpdateUiState(): UpdateUiState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { UpdateUiState(context, scope) }
}

/**
 * Renders the "update available" dialog while [UpdateUiState.available] is
 * set. Place once at the root of the screen tree.
 */
@Composable
fun UpdateDialogHost(state: UpdateUiState) {
    val update = state.available ?: return
    AlertDialog(
        onDismissRequest = { state.dismissDialog() },
        title = {
            Column {
                Text("Update available")
                Text(
                    "v${BuildConfig.VERSION_NAME} \u2192 v${update.versionName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (update.changelog.isNotBlank()) {
                    Text(
                        "WHAT'S NEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = update.changelog.replace("**", ""),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    )
                }
                val progress = state.downloadProgress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Downloading\u2026 ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.downloadError?.let { err ->
                    Text(
                        "Download failed: $err",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.awaitingInstallPermission) {
                    Text(
                        "Allow EchoTalk to install apps, then come back \u2014 installation continues automatically.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (state.awaitingInstallPermission) {
                Button(onClick = { state.openInstallSettings() }) {
                    Text("Open settings")
                }
            } else {
                Button(
                    onClick = { state.startDownload() },
                    enabled = state.downloadProgress == null,
                ) {
                    if (state.downloadProgress != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.5.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Downloading\u2026")
                        }
                    } else {
                        Text("Update now")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { state.dismissDialog() },
                enabled = state.downloadProgress == null,
            ) {
                Text("Later")
            }
        },
    )
}
