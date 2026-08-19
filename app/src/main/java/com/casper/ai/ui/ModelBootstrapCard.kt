package com.casper.ai.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import com.casper.ai.model.ModelManager
import kotlinx.coroutines.launch

@Composable
fun ModelBootstrapCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = runtime.modelManager
    val progress by manager.downloadProgress.collectAsState()
    val downloadLabel by manager.downloadLabel.collectAsState()
    val modelPath by manager.modelPath.collectAsState()

    var token by remember { mutableStateOf("") }
    var tokenConfigured by remember { mutableStateOf(manager.hasHuggingFaceToken()) }
    var status by remember {
        mutableStateOf(
            if (modelPath != null) "Local brain installed"
            else if (tokenConfigured) "Hugging Face access ready"
            else "Hugging Face token required for gated Gemma files"
        )
    }

    fun open(url: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(spec: ModelManager.ModelSpec) {
        if (!tokenConfigured) {
            status = "Save your Hugging Face token first."
            return
        }
        status = "Downloading ${spec.label}…"
        scope.launch {
            val result = manager.downloadModel(spec)
            status = result.fold(
                onSuccess = { "Installed ${spec.label}. CASPER is loading it now." },
                onFailure = { it.message ?: "Model download failed." },
            )
            runtime.memory.logActivity(
                "model_download",
                "$status (${spec.id})",
                if (result.isSuccess) "ok" else "error",
            )
        }
    }

    val busy = progress != null && progress in 0..99

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(5.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LOCAL BRAIN INSTALLER", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "CASPER can download an official LiteRT-LM model directly after you accept the Gemma license. The Hugging Face token is encrypted with Android Keystore.",
                color = TextMuted,
                fontSize = 11.sp,
            )

            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !busy,
                label = { Text("Hugging Face token") },
                placeholder = { Text(if (tokenConfigured) "Enter replacement token" else "hf_…") },
                visualTransformation = PasswordVisualTransformation(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        val clean = token.trim()
                        if (clean.isBlank()) {
                            status = "Paste your Hugging Face token first."
                        } else {
                            manager.saveHuggingFaceToken(clean)
                            token = ""
                            tokenConfigured = true
                            status = "Hugging Face token saved securely."
                        }
                    },
                ) { Text("SAVE TOKEN") }
                if (tokenConfigured) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            manager.removeHuggingFaceToken()
                            tokenConfigured = false
                            token = ""
                            status = "Hugging Face token removed."
                        },
                    ) { Text("REMOVE") }
                }
            }

            if (busy) {
                Text("${downloadLabel ?: "MODEL"} // ${progress ?: 0}%", color = SignalAmber, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                LinearProgressIndicator(
                    progress = { (progress ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ModelOption(
                spec = ModelManager.LITE_MODEL,
                busy = busy,
                onInstall = { install(ModelManager.LITE_MODEL) },
                onLicense = { open(ModelManager.LITE_MODEL.licenseUrl) },
            )
            ModelOption(
                spec = ModelManager.FULL_MODEL,
                busy = busy,
                onInstall = { install(ModelManager.FULL_MODEL) },
                onLicense = { open(ModelManager.FULL_MODEL.licenseUrl) },
            )

            Text(status, color = if (modelPath != null) CasperCyanDim else TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            if (modelPath != null) {
                Text("ACTIVE // ${manager.modelSizeBytes() / (1024 * 1024)} MB", color = CasperCyan, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun ModelOption(
    spec: ModelManager.ModelSpec,
    busy: Boolean,
    onInstall: () -> Unit,
    onLicense: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(spec.label.uppercase(), color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Text(spec.description, color = TextMuted, fontSize = 10.sp)
        Spacer(Modifier.height(5.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = onInstall) { Text("INSTALL") }
            Button(enabled = !busy, onClick = onLicense) { Text("LICENSE") }
        }
    }
}
