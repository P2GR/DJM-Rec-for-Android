package com.audiopro.djmrec.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.audiopro.djmrec.DjmRecApplication
import com.audiopro.djmrec.R
import com.audiopro.djmrec.ui.theme.AccentAmber
import com.audiopro.djmrec.ui.theme.AccentGreen
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.rememberReducedMotion
import com.audiopro.djmrec.ui.theme.SurfaceDark
import com.audiopro.djmrec.ui.theme.SurfaceVariantDark
import com.audiopro.djmrec.ui.theme.TextPrimary
import com.audiopro.djmrec.ui.theme.TextSecondary

/**
 * First-run setup stepper. Collects every permission DJM REC needs (microphone, notifications,
 * camera), the two special-access grants that only Android Settings can give (Do Not Disturb
 * access and battery-optimisation exclusion for background capture), and finally the per-device
 * USB access prompt for the mixer.
 *
 * The stepper is hand-rolled on Material 3 to match the app's existing dark styling; each step
 * is either `required` (Continue stays disabled until granted, with "Skip for now" as the escape
 * hatch) or recommended. Progress persists via MainViewModel so this screen never shows twice.
 */
private enum class OnboardingStep(
    @StringRes val title: Int,
    @StringRes val detail: Int,
    val icon: ImageVector,
    val required: Boolean,
    @StringRes val actionLabel: Int?
) {
    WELCOME(
        title = R.string.onboarding_welcome_title,
        detail = R.string.onboarding_welcome_detail,
        icon = Icons.Filled.GraphicEq,
        required = false,
        actionLabel = null
    ),
    MICROPHONE(
        title = R.string.onboarding_microphone_title,
        detail = R.string.onboarding_microphone_detail,
        icon = Icons.Filled.Mic,
        required = true,
        actionLabel = R.string.onboarding_microphone_action
    ),
    NOTIFICATIONS(
        title = R.string.onboarding_notifications_title,
        detail = R.string.onboarding_notifications_detail,
        icon = Icons.Filled.Notifications,
        required = true,
        actionLabel = R.string.onboarding_notifications_action
    ),
    CAMERA(
        title = R.string.onboarding_camera_title,
        detail = R.string.onboarding_camera_detail,
        icon = Icons.Filled.Videocam,
        required = false,
        actionLabel = R.string.onboarding_camera_action
    ),
    DND(
        title = R.string.onboarding_dnd_title,
        detail = R.string.onboarding_dnd_detail,
        icon = Icons.Filled.DoNotDisturbOn,
        required = false,
        actionLabel = R.string.onboarding_dnd_action
    ),
    BACKGROUND(
        title = R.string.onboarding_background_title,
        detail = R.string.onboarding_background_detail,
        icon = Icons.Filled.BatterySaver,
        required = false,
        actionLabel = R.string.onboarding_background_action
    ),
    USB(
        title = R.string.onboarding_usb_title,
        detail = R.string.onboarding_usb_detail,
        icon = Icons.Filled.Usb,
        required = false,
        actionLabel = R.string.onboarding_usb_action
    )
}

private class GrantState(
    val microphone: Boolean,
    val notifications: Boolean,
    val camera: Boolean,
    val dnd: Boolean,
    val background: Boolean
) {
    fun isGranted(step: OnboardingStep): Boolean = when (step) {
        OnboardingStep.WELCOME -> true
        OnboardingStep.MICROPHONE -> microphone
        OnboardingStep.NOTIFICATIONS -> notifications
        OnboardingStep.CAMERA -> camera
        OnboardingStep.DND -> dnd
        OnboardingStep.BACKGROUND -> background
        OnboardingStep.USB -> true // Per-device prompt; handled by its own step content.
    }
}

private fun hasRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun currentGrants(context: Context): GrantState = GrantState(
    microphone = hasRuntimePermission(context, Manifest.permission.RECORD_AUDIO),
    notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        hasRuntimePermission(context, Manifest.permission.POST_NOTIFICATIONS),
    camera = hasRuntimePermission(context, Manifest.permission.CAMERA),
    dnd = (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        .isNotificationPolicyAccessGranted,
    background = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(context.packageName)
)

@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val steps = OnboardingStep.entries
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }

    // Bumped whenever a grant may have changed (permission/settings results, activity resume),
    // so the status chips re-read the real system state instead of trusting a cached flag.
    var refreshTick by remember { mutableIntStateOf(0) }
    val grants = remember(refreshTick) { currentGrants(context) }

    // Re-check after returning from Android Settings (DND access, battery optimisation).
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshTick++ }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshTick++ }

    val step = steps[stepIndex]
    val isLast = stepIndex == steps.lastIndex
    val stepGranted = grants.isGranted(step)

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
    ) {
        StepHeader(stepIndex = stepIndex, stepCount = steps.size)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center
        ) {
            val reducedMotion = rememberReducedMotion()
            AnimatedContent(
                targetState = stepIndex,
                transitionSpec = {
                    DjmRecMotion.pageTransform(forward = targetState >= initialState, vertical = true, reduced = reducedMotion)
                },
                label = "onboardingStep",
                modifier = Modifier.fillMaxWidth()
            ) { index ->
            // Shadow the outer locals so the outgoing copy fades its own step content.
            val step = steps[index]
            val stepGranted = grants.isGranted(step)
            val isLast = index == steps.lastIndex
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = SurfaceVariantDark,
                            modifier = Modifier.size(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = step.icon,
                                    contentDescription = null,
                                    tint = AccentGreen,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(step.title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = stringResource(step.detail),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        if (step == OnboardingStep.NOTIFICATIONS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Text(
                                text = stringResource(R.string.onboarding_notifications_not_needed),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        GrantStatusChip(granted = stepGranted, step = step)

                        when (step) {
                            OnboardingStep.MICROPHONE,
                            OnboardingStep.NOTIFICATIONS,
                            OnboardingStep.CAMERA -> {
                                val permission = when (step) {
                                    OnboardingStep.MICROPHONE -> Manifest.permission.RECORD_AUDIO
                                    OnboardingStep.NOTIFICATIONS -> Manifest.permission.POST_NOTIFICATIONS
                                    else -> Manifest.permission.CAMERA
                                }
                                if (!stepGranted && step.actionLabel != null) {
                                    OutlinedButton(
                                        onClick = { runtimeLauncher.launch(arrayOf(permission)) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    ) { Text(stringResource(step.actionLabel)) }
                                }
                            }

                            OnboardingStep.DND -> {
                                if (!stepGranted) OutlinedButton(
                                    onClick = {
                                        settingsLauncher.launch(
                                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) { Text(stringResource(step.actionLabel ?: R.string.onboarding_dnd_action)) }
                            }

                            OnboardingStep.BACKGROUND -> {
                                if (!stepGranted) OutlinedButton(
                                    onClick = {
                                        val request = Intent(
                                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        runCatching { settingsLauncher.launch(request) }
                                            .onFailure {
                                                settingsLauncher.launch(
                                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                )
                                            }
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) { Text(stringResource(step.actionLabel ?: R.string.onboarding_background_action)) }
                            }

                            OnboardingStep.USB -> UsbAccessContent()

                            OnboardingStep.WELCOME -> LanguageSetting(Modifier.fillMaxWidth())
                        }
                    }
                }

                if (isLast) PendingSummary(grants = grants)
            }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (stepIndex > 0) {
                TextButton(onClick = { stepIndex-- }) { Text(stringResource(R.string.onboarding_back)) }
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            if (!stepGranted && step != OnboardingStep.USB && step != OnboardingStep.WELCOME) {
                TextButton(onClick = { stepIndex++ }) { Text(stringResource(R.string.onboarding_skip)) }
            }
            Button(
                onClick = {
                    if (isLast) onFinished() else stepIndex++
                },
                enabled = stepGranted || !step.required,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(stringResource(if (isLast) R.string.onboarding_start else R.string.onboarding_continue)) }
        }
    }
}

@Composable
private fun StepHeader(stepIndex: Int, stepCount: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.onboarding_setup_header),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = stringResource(R.string.onboarding_step_of, stepIndex + 1, stepCount),
            style = MaterialTheme.typography.labelSmall,
            color = AccentGreen,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        LinearProgressIndicator(
            progress = { (stepIndex + 1) / stepCount.toFloat() },
            modifier = Modifier.fillMaxWidth(),
            color = AccentGreen,
            trackColor = SurfaceVariantDark
        )
    }
}

@Composable
private fun GrantStatusChip(granted: Boolean, step: OnboardingStep) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
            contentDescription = null,
            tint = if (granted) AccentGreen else AccentAmber,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = when {
                granted -> stringResource(R.string.onboarding_granted)
                step == OnboardingStep.NOTIFICATIONS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> stringResource(R.string.onboarding_not_required)
                step.required -> stringResource(R.string.onboarding_required)
                else -> stringResource(R.string.onboarding_recommended)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (granted) AccentGreen else AccentAmber,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

/**
 * USB access is per-device (Android shows its own prompt), so this step reports live device
 * state from [com.audiopro.djmrec.usb.UsbAudioManager] and triggers its permission/scan flow
 * instead of a single runtime grant.
 */
@Composable
private fun UsbAccessContent() {
    val context = LocalContext.current
    val usbAudioManager = (context.applicationContext as DjmRecApplication).usbAudioManager
    val inputs by usbAudioManager.inputs.collectAsState()
    val notice by usbAudioManager.connectionNotice.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(
            painter = painterResource(R.drawable.a9_usb),
            contentDescription = stringResource(R.string.onboarding_usb_diagram),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        )
        Text(
            text = stringResource(R.string.onboarding_usb_connect),
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = AccentAmber,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.onboarding_usb_multi_io),
                style = MaterialTheme.typography.bodySmall,
                color = AccentAmber
            )
        }
        if (inputs.isEmpty()) {
            Text(
                text = stringResource(R.string.onboarding_usb_none),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            inputs.forEach { input ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (input.hasPermission) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = if (input.hasPermission) AccentGreen else AccentAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = input.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = when {
                                input.hasPermission -> stringResource(R.string.onboarding_usb_allowed)
                                input.captureCandidate -> stringResource(R.string.onboarding_usb_waiting)
                                else -> stringResource(R.string.onboarding_usb_no_input)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
        notice?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        val needsPrompt = inputs.any { !it.hasPermission }
        OutlinedButton(
            onClick = { usbAudioManager.scanForConnectedMixer("onboarding-usb-step") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(stringResource(if (needsPrompt) R.string.onboarding_usb_action else R.string.onboarding_usb_check)) }
    }
}

/** Compact reminder of still-missing grants, shown on the final step. */
@Composable
private fun PendingSummary(grants: GrantState) {
    val pending = listOfNotNull(
        R.string.onboarding_pending_microphone.takeUnless { grants.microphone },
        R.string.onboarding_pending_notifications.takeUnless { grants.notifications },
        R.string.onboarding_pending_dnd.takeUnless { grants.dnd },
        R.string.onboarding_pending_background.takeUnless { grants.background }
    ).map { stringResource(it) }
    if (pending.isEmpty()) return
    Surface(shape = RoundedCornerShape(20.dp), color = SurfaceDark) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = AccentAmber,
                modifier = Modifier.size(18.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.onboarding_pending_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = stringResource(R.string.onboarding_pending_detail, pending.joinToString(" \u00b7 ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}
