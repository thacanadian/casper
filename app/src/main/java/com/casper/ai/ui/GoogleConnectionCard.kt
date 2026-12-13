package com.casper.ai.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import com.casper.ai.google.GoogleAuthorizationManager
import com.casper.ai.google.GoogleSessionStore

@Composable
fun GoogleConnectionCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val store = remember { GoogleSessionStore(context.applicationContext) }
    val manager = remember { GoogleAuthorizationManager(store) }
    var session by remember { mutableStateOf(store.session()) }
    var fullCapability by remember { mutableStateOf(store.hasFullCapability()) }
    var status by remember {
        mutableStateOf(
            session?.let { current -> current.accountEmail?.let { "Connected as $it" } ?: "Google connected" }
                ?: "Not connected"
        )
    }
    var busy by remember { mutableStateOf(false) }

    fun refreshLocalState() {
        session = store.session()
        fullCapability = store.hasFullCapability()
    }

    val resolutionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        busy = false
        if (result.data == null) {
            status = "Google authorization was cancelled or rejected. Verify the Android OAuth client package/SHA-1 and Google test-user access, then try again."
            return@rememberLauncherForActivityResult
        }
        val currentActivity = context.findActivity()
        if (currentActivity == null) {
            status = "CASPER lost the Android activity before Google authorization completed."
            return@rememberLauncherForActivityResult
        }
        manager.consumeResolution(currentActivity, result.data).fold(
            onSuccess = { connected ->
                refreshLocalState()
                status = connected.accountEmail?.let { "Connected as $it" } ?: "Google connected"
                runtime.memory.logActivity("google_connect", "$status · v0.5 full capability=$fullCapability", "ok")
            },
            onFailure = { error ->
                status = error.message ?: "Google authorization failed."
                runtime.memory.logActivity("google_connect", status, "error")
            },
        )
    }

    fun connect() {
        val currentActivity = activity ?: run {
            status = "Google authorization needs the foreground CASPER activity."
            return
        }
        busy = true
        status = "Requesting Google authorization…"
        manager.authorize(
            activity = currentActivity,
            onResolution = { pending ->
                resolutionLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            },
            onConnected = { connected ->
                busy = false
                refreshLocalState()
                status = connected.accountEmail?.let { "Connected as $it" } ?: "Google connected"
                runtime.memory.logActivity("google_connect", "$status · v0.5 full capability=$fullCapability", "ok")
            },
            onError = { error ->
                busy = false
                status = error
                runtime.memory.logActivity("google_connect", error, "error")
            },
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(5.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("GOOGLE BRAINSTEM // V0.5", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "Gmail, Calendar, Drive/Docs/Sheets, and Contacts. Reads stay automatic. Draft/send/reply, event changes, and CASPER-created Drive files route through CASPER's independent confirmation engine.",
                color = TextMuted,
                fontSize = 11.sp,
            )
            Text(status, color = if (session != null) CasperCyanDim else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            if (session != null) {
                Text(
                    if (fullCapability) "CAPABILITY // FULL V0.5" else "CAPABILITY // UPGRADE REQUIRED · RECONNECT",
                    color = if (fullCapability) ColorPurple else SignalPink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = ::connect) {
                    Text(if (session == null) "CONNECT GOOGLE" else if (fullCapability) "REFRESH ACCESS" else "UPGRADE ACCESS")
                }
                if (session != null) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            val currentActivity = activity
                            if (currentActivity == null) {
                                status = "CASPER must be in the foreground to disconnect Google."
                                return@Button
                            }
                            busy = true
                            status = "Revoking Google access…"
                            manager.disconnect(
                                activity = currentActivity,
                                onDone = {
                                    busy = false
                                    session = null
                                    fullCapability = false
                                    status = "Google disconnected."
                                    runtime.memory.logActivity("google_disconnect", "Google access revoked", "ok")
                                },
                                onError = { error ->
                                    busy = false
                                    status = error
                                    runtime.memory.logActivity("google_disconnect", error, "error")
                                },
                            )
                        },
                    ) { Text("DISCONNECT") }
                }
            }
            Text(
                "Google authorization makes capabilities available; CASPER's local risk engine still decides whether an agent action can run automatically or needs your confirmation.",
                color = TextMuted,
                fontSize = 10.sp,
            )
            Button(
                enabled = !busy,
                onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://console.cloud.google.com/apis/credentials"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
            ) { Text("OPEN GOOGLE CLOUD") }
        }
    }

    Spacer(Modifier.height(8.dp))
    WorkGraphSettingsCard(runtime)
}

private val ColorPurple = androidx.compose.ui.graphics.Color(0xFF9C6FFF)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
