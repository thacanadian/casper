package com.casper.ai.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.casper.ai.core.CasperRuntime
import com.casper.ai.presence.WakeWordModelManager
import com.casper.ai.services.CasperAccessibilityService

/**
 * CASPER should never silently boot into a crippled state.
 *
 * Android intentionally requires the user to approve microphone, notification-listener,
 * accessibility and overlay privileges. Cloud model credentials also cannot safely be embedded
 * in a mobile APK. This gate makes those unavoidable one-time steps explicit and keeps them all
 * in one place instead of forcing the user to hunt through settings.
 */
@Composable
fun OperationalBootGate(
    runtime: CasperRuntime,
    onOpenConnections: () -> Unit,
    bypass: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refresh by remember { mutableIntStateOf(0) }
    var useLimitedThisSession by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    @Suppress("UNUSED_VARIABLE") val refreshTick = refresh
    val readiness = operationalReadiness(context, runtime)
    if (readiness.requiredReady || useLimitedThisSession || bypass) {
        content()
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(SpaceBlack)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "CASPER // FIRST-RUN ACTIVATION",
            color = TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        )
        Text(
            "I found setup items that keep CASPER from being fully operational. Handle them here once; after that CASPER boots straight into the assistant.",
            color = TextMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PanelBlack),
            border = BorderStroke(1.dp, CasperPurple),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (readiness.brain) "INTELLIGENCE ONLINE" else "INTELLIGENCE NEEDS ACTIVATION",
                    color = if (readiness.brain) CasperCyan else SignalAmber,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
                Text(
                    if (readiness.brain)
                        "Cloud Brain is connected. Open-ended conversation and tool planning are ready."
                    else
                        "Safe Brain keeps the app alive, but it is not the assistant experience you want. Connect Cloud Brain once and CASPER will use it automatically on future launches.",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                if (!readiness.brain) {
                    Button(onClick = onOpenConnections) { Text("CONNECT CASPER BRAIN") }
                    Button(onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.openai.com/api-keys"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    }) { Text("OPEN API KEY PAGE") }
                }
            }
        }

        BootRequirement(
            title = "MICROPHONE",
            ready = readiness.microphone,
            detail = if (readiness.microphone) "Voice input is granted." else "Required for tap-to-talk and wake conversations.",
            action = if (readiness.microphone) null else {
                {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            actionLabel = "APP PERMISSIONS",
        )

        BootRequirement(
            title = "DEVICE CONTROL",
            ready = readiness.accessibility,
            detail = if (readiness.accessibility) "Accessibility service is connected." else "Required for screen awareness, taps, typing, gestures and “handle this.”",
            action = if (readiness.accessibility) null else {
                {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            actionLabel = "ENABLE ACCESSIBILITY",
        )

        BootRequirement(
            title = "NOTIFICATION INTELLIGENCE",
            ready = readiness.notificationAccess,
            detail = if (readiness.notificationAccess) "Notification triage/replies are connected." else "Required for proactive notification summaries, priority and supported direct replies.",
            action = if (readiness.notificationAccess) null else {
                {
                    context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            actionLabel = "ENABLE NOTIFICATION ACCESS",
        )

        BootRequirement(
            title = "COMMANDER OVERLAY",
            ready = readiness.overlay,
            detail = if (readiness.overlay) "Floating listening/thinking/executing HUD is available." else "Optional but recommended for the assistant overlay while other apps are open.",
            action = if (readiness.overlay) null else {
                {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            actionLabel = "ALLOW OVERLAY",
            required = false,
        )

        BootRequirement(
            title = "WAKE CORE",
            ready = readiness.wakeModel,
            detail = if (readiness.wakeModel) "Local Casper wake-word model is installed." else "CASPER installs this automatically once microphone permission is granted and Presence starts.",
            action = null,
            actionLabel = "",
            required = false,
        )

        Text(
            "READY ${readiness.readyCount}/${readiness.totalCount} · REQUIRED ${readiness.requiredCountReady}/${readiness.requiredCount}",
            color = CasperCyan,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { refresh++ }) { Text("REFRESH") }
            Button(onClick = { useLimitedThisSession = true }) { Text("USE LIMITED MODE") }
        }
        Text(
            "CASPER cannot silently grant Android Accessibility/notification permissions, and a provider API secret must not be baked into an APK. Everything else is configured automatically or preserved across upgrades.",
            color = TextMuted,
            fontSize = 10.sp,
            lineHeight = 15.sp,
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun BootRequirement(
    title: String,
    ready: Boolean,
    detail: String,
    action: (() -> Unit)?,
    actionLabel: String,
    required: Boolean = true,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text(
                    if (ready) "READY" else if (required) "REQUIRED" else "OPTIONAL",
                    color = if (ready) CasperCyan else if (required) SignalAmber else TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                )
            }
            Text(detail, color = TextMuted, fontSize = 10.sp, lineHeight = 14.sp)
            if (!ready && action != null) Button(onClick = action) { Text(actionLabel) }
        }
    }
}

private data class OperationalReadiness(
    val brain: Boolean,
    val microphone: Boolean,
    val accessibility: Boolean,
    val notificationAccess: Boolean,
    val overlay: Boolean,
    val wakeModel: Boolean,
) {
    val requiredReady: Boolean get() = brain && microphone && accessibility && notificationAccess
    val requiredCountReady: Int get() = listOf(brain, microphone, accessibility, notificationAccess).count { it }
    val requiredCount: Int get() = 4
    val readyCount: Int get() = listOf(brain, microphone, accessibility, notificationAccess, overlay, wakeModel).count { it }
    val totalCount: Int get() = 6
}

private fun operationalReadiness(context: Context, runtime: CasperRuntime): OperationalReadiness {
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notification = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    return OperationalReadiness(
        brain = runtime.cloudBrainConfigured(),
        microphone = mic,
        accessibility = isCasperAccessibilityEnabled(context),
        notificationAccess = notification,
        overlay = Settings.canDrawOverlays(context),
        wakeModel = WakeWordModelManager(context.applicationContext).isInstalled(),
    )
}

private fun isCasperAccessibilityEnabled(context: Context): Boolean {
    val target = ComponentName(context, CasperAccessibilityService::class.java).flattenToString()
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    return enabled.split(':').any { it.equals(target, ignoreCase = true) }
}
