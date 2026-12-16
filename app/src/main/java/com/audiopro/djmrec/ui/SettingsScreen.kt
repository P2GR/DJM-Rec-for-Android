package com.audiopro.djmrec.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.BuildConfig
import com.audiopro.djmrec.R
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
        ProLinkSettings(viewModel.djLink)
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
        OutlinedButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_android_app_settings)) }
        Text(stringResource(R.string.settings_updates), style = MaterialTheme.typography.titleLarge)
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.brand_name), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_installed_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                updateStatus?.let { status ->
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateError) MaterialTheme.colorScheme.error else TextSecondary
                    )
                }
                if (updateBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = ::checkForUpdates,
                    enabled = !updateBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text(stringResource(if (updateBusy) R.string.settings_please_wait else R.string.settings_check_updates)) }
                availableUpdate?.let { update ->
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

/** Now-playing from the CDJs, for automatic track markers and the livestream banner. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProLinkSettings(client: com.audiopro.djmrec.prolink.ProLinkClient) {
    val state by client.state.collectAsState()
    val options by client.options.collectAsState()
    var networks by remember { mutableStateOf(client.networks()) }
    var selected by remember { mutableStateOf(networks.firstOrNull()?.id) }
    var mac by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val linked = state.status == com.audiopro.djmrec.prolink.LinkStatus.CONNECTED ||
        state.status == com.audiopro.djmrec.prolink.LinkStatus.DISCOVERING
    Text(stringResource(R.string.settings_prolink), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.settings_prolink_detail),
        color = TextSecondary)
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            if (!linked) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    networks.forEach { network ->
                        FilterChip(selected == network.id, { selected = network.id }, label = { Text(network.label) })
                    }
                }
                if (networks.isEmpty()) Text(stringResource(R.string.settings_prolink_no_network), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                OutlinedButton(onClick = {
                    networks = client.networks()
                    if (networks.none { it.id == selected }) selected = networks.firstOrNull()?.id
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.settings_prolink_refresh)) }
                TextButton(onClick = { advanced = !advanced }) { Text(stringResource(R.string.settings_prolink_mac)) }
                if (advanced) OutlinedTextField(mac, { mac = it.take(17) }, label = { Text(stringResource(R.string.settings_prolink_mac_label)) },
                    supportingText = { Text(stringResource(R.string.settings_prolink_mac_hint)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { networks.find { it.id == selected }?.let { client.connect(it, mac) } },
                    enabled = networks.any { it.id == selected }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.settings_prolink_connect)) }
            } else OutlinedButton(onClick = client::disconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.settings_prolink_disconnect)) }
            state.decks.forEach { deck ->
                val track = deck.metadata?.label
                    ?: if (deck.track == null) stringResource(R.string.settings_prolink_no_track) else deck.metadataMessage
                val motion = stringResource(if (deck.playing) R.string.settings_prolink_playing else R.string.settings_prolink_stopped)
                val status = when (deck.onAir) {
                    true -> stringResource(R.string.settings_prolink_on_air, motion)
                    false -> stringResource(R.string.settings_prolink_off_air, motion)
                    null -> motion
                }
                Text(stringResource(R.string.settings_prolink_deck, deck.number, track, status), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    PreferenceSwitch(stringResource(R.string.settings_prolink_markers), stringResource(R.string.settings_prolink_markers_detail),
        options.automaticMarkers) { client.setOptions(options.copy(automaticMarkers = it)) }
    PreferenceSwitch(stringResource(R.string.settings_prolink_on_air_only), stringResource(R.string.settings_prolink_on_air_only_detail),
        options.requireOnAir) { client.setOptions(options.copy(requireOnAir = it)) }
    PreferenceSwitch(stringResource(R.string.settings_prolink_banner), stringResource(R.string.settings_prolink_banner_detail),
        options.bannerEnabled) { client.setOptions(options.copy(bannerEnabled = it)) }
    if (options.bannerEnabled) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.audiopro.djmrec.prolink.BannerPosition.entries.forEach { position ->
                FilterChip(options.position == position, { client.setOptions(options.copy(position = position)) },
                    label = { Text(stringResource(if (position == com.audiopro.djmrec.prolink.BannerPosition.TOP) R.string.settings_prolink_top else R.string.settings_prolink_bottom)) })
            }
        }
        OutlinedTextField(options.prefix, { client.setOptions(options.copy(prefix = it)) }, label = { Text(stringResource(R.string.settings_prolink_prefix)) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        PreferenceSwitch(stringResource(R.string.settings_prolink_show_artist), stringResource(R.string.settings_prolink_show_artist_detail), options.showArtist) { client.setOptions(options.copy(showArtist = it)) }
        PreferenceSwitch(stringResource(R.string.settings_prolink_light), stringResource(R.string.settings_prolink_light_detail), options.lightBackground) { client.setOptions(options.copy(lightBackground = it)) }
        Text(options.text(state).ifEmpty { stringResource(R.string.settings_prolink_banner_hidden) },
            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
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
