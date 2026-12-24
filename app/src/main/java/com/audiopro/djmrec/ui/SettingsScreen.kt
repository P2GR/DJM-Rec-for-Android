package com.audiopro.djmrec.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.audiopro.djmrec.BuildConfig
import com.audiopro.djmrec.R
import com.audiopro.djmrec.ui.components.Unfolding
import com.audiopro.djmrec.ui.theme.TextSecondary
import com.audiopro.djmrec.update.AppUpdate
import com.audiopro.djmrec.update.UpdateCheckResult
import com.audiopro.djmrec.update.UpdateChecker
import com.audiopro.djmrec.update.UpdateInstaller
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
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
    val diagnostics by com.audiopro.djmrec.diagnostics.RemoteDiagnostics.enabled.collectAsState()
    val diagnosticsStatus by com.audiopro.djmrec.diagnostics.RemoteDiagnostics.status.collectAsState()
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
                        updateStatus = error.message ?: resources.getString(R.string.settings_update_installer_failed)
                    }
            }
            .onFailure { error ->
                updateError = true
                updateStatus = error.message ?: resources.getString(R.string.settings_update_download_failed)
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
                is UpdateCheckResult.Failed -> {
                    updateError = true
                    updateStatus = result.message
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
            updateStatus = resources.getString(R.string.settings_update_allow_install)
            unknownSourcesPermission.launch(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LanguageSetting()
        Text(stringResource(R.string.settings_capture), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.settings_capture_detail), color = TextSecondary)
        PreferenceSwitch(stringResource(R.string.settings_limiter), stringResource(R.string.settings_limiter_detail), limiter, viewModel::setSafetyLimiter)
        PreferenceSwitch(stringResource(R.string.settings_pre_record), stringResource(R.string.settings_pre_record_detail), preRecord, viewModel::setPreRecord)
        SilenceAutoStopPreference(autoStopMinutes, viewModel::setSilenceAutoStopMinutes)
        PreferenceSwitch(stringResource(R.string.settings_trim_silence), stringResource(R.string.settings_trim_silence_detail), trimSilence, viewModel::setTrimLeadingSilence)
        PreferenceSwitch(stringResource(R.string.settings_confirm_stop), stringResource(R.string.settings_confirm_stop_detail), confirm, viewModel::setConfirmStop)
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { RecordingSetupControls(viewModel) }
        }
        Text(stringResource(R.string.settings_diagnostics), style = MaterialTheme.typography.titleLarge)
        PreferenceSwitch(stringResource(R.string.settings_auto_diagnostics), stringResource(R.string.settings_auto_diagnostics_detail),
            diagnostics, com.audiopro.djmrec.diagnostics.RemoteDiagnostics::setEnabled)
        Text(stringResource(diagnosticsStatus), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(stringResource(R.string.settings_display), style = MaterialTheme.typography.titleLarge)
        PreferenceSwitch(stringResource(R.string.settings_live_waveform), stringResource(R.string.settings_live_waveform_detail), waveform, viewModel::setWaveformEnabled)
        PreferenceSwitch(stringResource(R.string.settings_smooth_waveform), stringResource(R.string.settings_smooth_waveform_detail), smooth, viewModel::setSmoothWaveform)
        PreferenceSwitch(stringResource(R.string.settings_keep_awake), stringResource(R.string.settings_keep_awake_detail), keepScreen, viewModel::setKeepScreenOn)
        Text(stringResource(R.string.settings_background), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.settings_background_detail), color = TextSecondary)
        AppSettingsButton()
        Text(stringResource(R.string.settings_updates), style = MaterialTheme.typography.titleLarge)
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.brand_name), style = MaterialTheme.typography.titleMedium)
                // What unfolds holds its own gap, so the button under it does not jump.
                Column {
                    Text(
                        stringResource(R.string.settings_installed_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Unfolding(updateStatus) { status ->
                        Text(
                            status,
                            modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateError) MaterialTheme.colorScheme.error else TextSecondary
                        )
                    }
                    AnimatedVisibility(updateBusy) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp)) }
                }
                Column {
                    OutlinedButton(
                        onClick = ::checkForUpdates,
                        enabled = !updateBusy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(if (updateBusy) R.string.settings_please_wait else R.string.settings_check_updates)) }
                    Unfolding(availableUpdate) { update ->
                        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { requestInstall(update) },
                                enabled = !updateBusy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) { Text(stringResource(R.string.settings_download_install, update.version)) }
                            Text(
                                stringResource(R.string.settings_download_verified_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.settings_support), style = MaterialTheme.typography.titleLarge)
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.settings_support_detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://buymeacoffee.com/p2gr")))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.Coffee, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_buy_coffee))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SilenceAutoStopPreference(minutes: Int, onChange: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_auto_stop), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.settings_auto_stop_detail),
                style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 5, 10, 20, 30).forEach { option ->
                    FilterChip(
                        selected = minutes == option,
                        onClick = { onChange(option) },
                        label = { Text(if (option == 0) stringResource(R.string.settings_auto_stop_off) else stringResource(R.string.settings_auto_stop_minutes, option)) }
                    )
                }
            }
        }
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

/** Runs what needs the mixer's sound once Android allows it; after a refusal it says why and where to turn it on. */
@Composable
internal fun rememberMicrophoneAccess(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.invoke() else refused = true
        pending = null
    }
    if (refused) AlertDialog(onDismissRequest = { refused = false },
        title = { Text(stringResource(R.string.onboarding_microphone_title)) },
        text = { Text(stringResource(R.string.onboarding_microphone_detail)) },
        confirmButton = { TextButton(onClick = { refused = false; context.openAppSettings() }) { Text(stringResource(R.string.settings_android_app_settings)) } },
        dismissButton = { TextButton(onClick = { refused = false }) { Text(stringResource(R.string.action_cancel)) } })
    return { action ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else {
            pending = action
            request.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
private fun PreferenceSwitch(title: String, detail: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
        Row(Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = onChange).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(value, null)
        }
    }
}
