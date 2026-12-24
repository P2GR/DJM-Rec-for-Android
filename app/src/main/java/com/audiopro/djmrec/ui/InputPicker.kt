package com.audiopro.djmrec.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.audio.RecordingState
import com.audiopro.djmrec.ui.components.SlidingSheet
import com.audiopro.djmrec.usb.UsbAudioDeviceInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputPicker(viewModel: MainViewModel, onDismiss: () -> Unit) {
    val inputs by viewModel.usbInputs.collectAsState()
    val device by viewModel.deviceState.collectAsState()
    val notice by viewModel.connectionNotice.collectAsState()
    val state by viewModel.recordingState.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val live by viewModel.liveStreamState.collectAsState()
    val locked = saving || live.isActive || state is RecordingState.Recording ||
        state is RecordingState.Paused || state is RecordingState.Preparing
    LaunchedEffect(Unit) { viewModel.rescanUsbDevices() }
    SlidingSheet(onDismiss) { close ->
        LazyColumn(Modifier.fillMaxWidth().animateContentSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.input_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = viewModel::refreshInputs) { Icon(Icons.Default.Refresh, stringResource(R.string.input_refresh)) }
                }
                Text(stringResource(if (locked) R.string.input_locked else R.string.input_choose),
                    style = MaterialTheme.typography.bodyMedium)
            }
            // What goes away is gone at once, so the rows that take its place do not slide through it.
            notice?.let { message -> item(key = "notice") { Text(message, Modifier.animateItem(fadeOutSpec = null), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            if (inputs.isEmpty()) item(key = "none") {
                Text(stringResource(R.string.input_none), Modifier.animateItem(fadeOutSpec = null))
            }
            items(inputs, key = { it.deviceName }) { input ->
                val selected = input.deviceName == device?.deviceName
                Surface(Modifier.animateItem(fadeOutSpec = null), shape = RoundedCornerShape(16.dp), tonalElevation = if (selected) 4.dp else 1.dp) {
                    Row(Modifier.fillMaxWidth().clickable(enabled = !locked && input.captureCandidate && !selected) {
                        viewModel.selectInput(input.deviceName)
                        close()
                    }.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.Usb, null)
                        Column(Modifier.weight(1f)) {
                            Text(input.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(when {
                                selected -> profileText(device!!)
                                !input.captureCandidate -> stringResource(R.string.input_no_audio)
                                !input.hasPermission -> stringResource(R.string.input_tap_allow)
                                else -> stringResource(R.string.input_tap_inspect)
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            device?.let { input -> item(key = "profile") {
                Column(Modifier.animateItem(fadeOutSpec = null)) {
                    Text(profileText(input), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(input.allInOneProfile?.setupHint ?: R.string.input_generic_hint),
                        style = MaterialTheme.typography.bodySmall)
                }
            } }
            item(key = "done") { Button(onClick = close, modifier = Modifier.animateItem().fillMaxWidth()) { Text(stringResource(R.string.action_done)) } }
        }
    }
}

/** [UsbAudioDeviceInfo.profileDescription] in the app language; diagnostics keep the English one. */
@Composable
private fun profileText(device: UsbAudioDeviceInfo): String = when {
    device.pioneerMixerProfile?.isHardwareConfirmed == true -> stringResource(R.string.input_profile_confirmed)
    device.pioneerMixerProfile != null -> stringResource(R.string.input_profile_pending)
    else -> device.allInOneProfile?.let { stringResource(R.string.input_profile_all_in_one, it.displayName) }
        ?: stringResource(R.string.input_profile_automatic)
}
