package com.audiopro.djmrec.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.audiopro.djmrec.BuildConfig
import com.audiopro.djmrec.R
import com.audiopro.djmrec.diagnostics.RemoteDiagnostics
import com.audiopro.djmrec.ui.components.Unfolding
import com.audiopro.djmrec.ui.theme.TextSecondary
import com.audiopro.djmrec.update.AppUpdate
import com.audiopro.djmrec.update.UpdateCheckResult
import com.audiopro.djmrec.update.UpdateChecker
import com.audiopro.djmrec.update.UpdateInstaller
import kotlinx.coroutines.launch

/** [mayInstall] is off while something runs that an update would cut short. [updatePrompt] is a new version to ask about; the update itself runs in the App card, for as long as this screen is open. */
@Composable
fun SettingsScreen(viewModel: MainViewModel, mayInstall: Boolean, updatePrompt: AppUpdate?, onUpdatePromptClosed: () -> Unit) {
    val waveform by viewModel.waveformEnabled.collectAsState()
    val smooth by viewModel.smoothWaveform.collectAsState()
    val keepScreen by viewModel.keepScreenOn.collectAsState()
    val confirm by viewModel.confirmStop.collectAsState()
    val trimSilence by viewModel.trimLeadingSilence.collectAsState()
    val limiter by viewModel.safetyLimiter.collectAsState()
    val preRecord by viewModel.preRecord.collectAsState()
    val autoStopMinutes by viewModel.silenceAutoStopMinutes.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val diagnostics by RemoteDiagnostics.enabled.collectAsState()
    val diagnosticsProblem by RemoteDiagnostics.status.collectAsState()
    var availableUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var pendingPermissionUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var installRequest by remember { mutableStateOf<AppUpdate?>(null) }
    var updateBusy by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateError by remember { mutableStateOf(false) }
    val unknownSourcesPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val update = pendingPermissionUpdate
        pendingPermissionUpdate = null
        if (update != null && context.packageManager.canRequestPackageInstalls()) {
            installRequest = update
        } else if (update != null) {
            updateError = true
            updateStatus = resources.getString(R.string.settings_update_permission_denied)
        }
    }

    LaunchedEffect(installRequest?.tag) {
        val update = installRequest ?: return@LaunchedEffect
        updateBusy = true
        updateError = false
        updateStatus = resources.getString(R.string.settings_update_downloading, update.version)
        runCatching { UpdateInstaller.download(context.applicationContext, update) }
            .onSuccess { apk ->
                updateStatus = resources.getString(R.string.settings_update_verified)
                runCatching { UpdateInstaller.install(context, apk) }
                    .onFailure { error ->
                        updateError = true
                        Log.w("Settings", "Opening the installer failed", error)
                        updateStatus = resources.getString(R.string.settings_update_installer_failed)
                    }
            }
            .onFailure { error ->
                updateError = true
                Log.w("Settings", "Update download failed", error)
                updateStatus = resources.getString(R.string.settings_update_download_failed)
            }
        updateBusy = false
        installRequest = null
    }

    fun checkForUpdates() {
        scope.launch {
            updateBusy = true
            updateError = false
            updateStatus = resources.getString(R.string.settings_update_checking)
            when (val result = UpdateChecker.checkNow(context.applicationContext)) {
                is UpdateCheckResult.Available -> {
                    availableUpdate = result.update
                    updateStatus = resources.getString(R.string.settings_update_available, result.update.version)
                }
                UpdateCheckResult.Current -> {
                    availableUpdate = null
                    updateStatus = resources.getString(R.string.settings_update_current)
                }
                UpdateCheckResult.Failed -> {
                    updateError = true
                    updateStatus = resources.getString(R.string.settings_update_check_failed)
                }
            }
            updateBusy = false
        }
    }

    fun requestInstall(update: AppUpdate) {
        if (context.packageManager.canRequestPackageInstalls()) {
            installRequest = update
        } else {
            pendingPermissionUpdate = update
            updateError = false
            updateStatus = resources.getString(R.string.settings_update_allow_install)
            unknownSourcesPermission.launch(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }

    updatePrompt?.let { update ->
        val later = { UpdateChecker.defer(context, update.tag); onUpdatePromptClosed() }
        AlertDialog(onDismissRequest = later,
            title = { Text(stringResource(R.string.main_update_title, update.version)) },
            confirmButton = {
                Button(onClick = {
                    onUpdatePromptClosed()
                    availableUpdate = update
                    requestInstall(update)
                    // The App card is the last one: that is where the download shows.
                    scope.launch { scroll.animateScrollTo(scroll.maxValue) }
                }) { Text(stringResource(R.string.main_update_install)) }
            },
            dismissButton = { TextButton(onClick = later) { Text(stringResource(R.string.main_update_later)) } })
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EditorSection(stringResource(R.string.settings_sound)) { RecordingSetupControls(viewModel) }
        EditorSection(stringResource(R.string.settings_recording)) {
            SwitchRow(stringResource(R.string.settings_limiter), stringResource(R.string.settings_limiter_detail), limiter, onChange = viewModel::setSafetyLimiter)
            SwitchRow(stringResource(R.string.settings_pre_record), stringResource(R.string.settings_pre_record_detail), preRecord, onChange = viewModel::setPreRecord)
            SwitchRow(stringResource(R.string.settings_trim_silence), null, trimSilence, onChange = viewModel::setTrimLeadingSilence)
            SwitchRow(stringResource(R.string.settings_confirm_stop), null, confirm, onChange = viewModel::setConfirmStop)
            Choices(stringResource(R.string.settings_auto_stop), listOf(0, 5, 10, 20, 30), autoStopMinutes,
                { if (it == 0) stringResource(R.string.settings_auto_stop_off) else stringResource(R.string.settings_auto_stop_minutes, it) },
                viewModel::setSilenceAutoStopMinutes)
        }
        EditorSection(stringResource(R.string.settings_display)) {
            SwitchRow(stringResource(R.string.settings_live_waveform), null, waveform, onChange = viewModel::setWaveformEnabled)
            SwitchRow(stringResource(R.string.settings_smooth_waveform), null, smooth, onChange = viewModel::setSmoothWaveform)
            SwitchRow(stringResource(R.string.settings_keep_awake), null, keepScreen, onChange = viewModel::setKeepScreenOn)
        }
        EditorSection(stringResource(R.string.settings_app)) {
            LanguageSetting()
            ActionRow(stringResource(R.string.settings_background), AnnotatedString(stringResource(R.string.settings_background_detail)),
                Icons.AutoMirrored.Filled.OpenInNew) { context.openAppSettings() }
            SwitchRow(stringResource(R.string.settings_auto_diagnostics), stringResource(diagnosticsProblem ?: R.string.settings_auto_diagnostics_detail),
                diagnostics, onChange = RemoteDiagnostics::setEnabled)
            Column {
                ActionRow(stringResource(R.string.settings_check_updates),
                    AnnotatedString(updateStatus ?: stringResource(R.string.settings_installed_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)),
                    Icons.Filled.Refresh, if (updateError) MaterialTheme.colorScheme.error else TextSecondary, !updateBusy, ::checkForUpdates)
                AnimatedVisibility(updateBusy) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp)) }
                Unfolding(availableUpdate) { update ->
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { requestInstall(update) }, enabled = mayInstall && !updateBusy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.main_update_install))
                        }
                        if (!mayInstall) Text(stringResource(R.string.settings_update_wait), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            ActionRow(stringResource(R.string.action_buy_coffee), null, Icons.Filled.Coffee) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://buymeacoffee.com/p2gr")))
            }
        }
    }
}

/** A row that does something when tapped, with [icon] at the end where the other rows have their switch. */
@Composable
internal fun ActionRow(title: String, hint: AnnotatedString?, icon: ImageVector, hintColor: Color = TextSecondary,
                       enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = hintColor)
        }
        Icon(icon, contentDescription = null, tint = TextSecondary)
    }
}

/** Android's page for this app, the only place to turn on a permission that was refused twice. */
private fun Context.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

@Composable
internal fun AppSettingsButton() {
    val context = LocalContext.current
    OutlinedButton(onClick = { context.openAppSettings() }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_android_app_settings))
    }
}

/** Runs what needs the mixer's sound once Android allows it. */
@Composable
internal fun rememberMicrophoneAccess(): (() -> Unit) -> Unit =
    rememberAccess(Manifest.permission.RECORD_AUDIO, R.string.onboarding_microphone_title, R.string.onboarding_microphone_detail)

/** Runs what needs [permission] once Android allows it; after a refusal it says why and where to turn it on. */
@Composable
internal fun rememberAccess(permission: String, @StringRes title: Int, @StringRes detail: Int): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.invoke() else refused = true
        pending = null
    }
    if (refused) AlertDialog(onDismissRequest = { refused = false },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(detail)) },
        confirmButton = { TextButton(onClick = { refused = false; context.openAppSettings() }) { Text(stringResource(R.string.settings_android_app_settings)) } },
        dismissButton = { TextButton(onClick = { refused = false }) { Text(stringResource(R.string.action_cancel)) } })
    return { action ->
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) action()
        else {
            pending = action
            request.launch(permission)
        }
    }
}
