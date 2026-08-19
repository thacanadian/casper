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
import androidx.compose.foundation.layout.fillMaxWidth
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
    var status by remember {
        mutableStateOf(
            session?.let { current ->
                current.accountEmail?.let { "Connected as $it" } ?: "Google connected"
            } ?: "Not connected"
        )
    }
    var busy by remember { mutableStateOf(false) }

    val resolutionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        busy = false
        if (result.resultCode != Activity.RESULT_OK) {
            status = "Google authorization was canceled."
            return@rememberLauncherForActivityResult
        }
        val currentActivity = context.findActivity()
        if (currentActivity == null) {
            status = "CASPER lost the Android activity before Google authorization completed."
            return@rememberLauncherForActivityResult
        }
        manager.consumeResolution(currentActivity, result.data).fold(
            onSuccess = { connected ->
                session = store.session()
                status = connected.accountEmail?.let { "Connected as $it" } ?: "Google connected"
                runtime.memory.logActivity("google_connect", status, "ok")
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
                session = store.session()
                status = connected.accountEmail?.let { "Connected as $it" } ?: "Google connected"
                runtime.memory.logActivity("google_connect", status, "ok")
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
            Text("GOOGLE BRAINSTEM", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "Read-only v0.4 connection for Gmail, Calendar, Drive/Docs/Sheets, and Contacts. CASPER will request write permissions separately later.",
                color = TextMuted,
                fontSize = 11.sp,
            )
            Text(status, color = if (session != null) CasperCyanDim else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = ::connect) {
                    Text(if (session == null) "CONNECT GOOGLE" else "REFRESH ACCESS")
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
                "Initial setup requires a Google Cloud Android OAuth client for package com.casper.ai and CASPER's signing SHA-1, plus the Gmail, Calendar, Drive, and People APIs enabled.",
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
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
