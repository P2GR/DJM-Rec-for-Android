package com.audiopro.djmrec.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.R
import com.audiopro.djmrec.diagnostics.LogExporter
import com.audiopro.djmrec.diagnostics.RemoteDiagnostics
import com.audiopro.djmrec.ui.components.Unfolding
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.AccentRed
import com.audiopro.djmrec.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DiagnosticsScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var description by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.main_nav_support), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.diagnostics_intro),
            color = TextSecondary
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    Icons.Filled.BugReport,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(stringResource(R.string.diagnostics_bug_report), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it; sent = false; error = null },
                    label = { Text(stringResource(R.string.diagnostics_what_went_wrong)) },
                    supportingText = {
                        Text(stringResource(if (description.isBlank()) R.string.diagnostics_required else R.string.diagnostics_include))
                    },
                    isError = description.isBlank() && error != null,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.diagnostics_report_contents),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Button(
                    enabled = !sending && !exporting && description.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    onClick = {
                        sending = true
                        sent = false
                        error = null
                        scope.launch {
                            val report = withContext(Dispatchers.IO) {
                                "USER DESCRIPTION:\n${description.trim()}\n\n" +
                                    LogExporter.collectDiagnosticReport(context)
                            }
                            RemoteDiagnostics.sendManualReport(description, report) { ok ->
                                sending = false
                                if (ok) sent = true
                                else error = resources.getString(R.string.diagnostics_send_failed)
                            }
                        }
                    }
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(24.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(R.string.diagnostics_send))
                    }
                }
                Column {
                    Text(
                        when {
                            sending -> stringResource(R.string.diagnostics_sending)
                            sent -> stringResource(R.string.diagnostics_sent)
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sent) AccentGreen else TextSecondary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    Unfolding(error) { message ->
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentRed,
                            modifier = Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                }
                OutlinedButton(
                    enabled = !exporting && !sending,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        exporting = true
                        scope.launch {
                            runCatching {
                                val file = withContext(Dispatchers.IO) {
                                    val report = LogExporter.collectDiagnosticReport(context)
                                    LogExporter.writeReportToFile(context, report)
                                }
                                LogExporter.shareReport(context, file)
                            }.onFailure {
                                error = resources.getString(R.string.diagnostics_export_failed, it.message ?: resources.getString(R.string.diagnostics_unknown_error))
                            }
                            exporting = false
                        }
                    }
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.height(18.dp))
                    Text(" " + stringResource(R.string.diagnostics_export))
                }
            }
        }
    }
}
