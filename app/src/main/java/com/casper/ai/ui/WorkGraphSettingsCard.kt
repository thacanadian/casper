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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.casper.ai.security.SecretStore
import com.casper.ai.workgraph.GitHubClient
import com.casper.ai.workgraph.MondayClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun WorkGraphSettingsCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secrets = remember { SecretStore(context.applicationContext) }
    val monday = remember { MondayClient(secrets) }
    val github = remember { GitHubClient(secrets) }

    var mondayToken by remember { mutableStateOf("") }
    var githubToken by remember { mutableStateOf("") }
    var mondayConfigured by remember { mutableStateOf(monday.isConfigured()) }
    var githubConfigured by remember { mutableStateOf(github.isConfigured()) }
    var mondayStatus by remember { mutableStateOf(if (mondayConfigured) "Token stored · tap TEST" else "Not configured") }
    var githubStatus by remember { mutableStateOf(if (githubConfigured) "Token stored · tap TEST" else "Not configured") }
    var busy by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(5.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("WORK GRAPH", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "Connect CASPER directly to Monday and GitHub. Tokens are encrypted by Android Keystore. Reads can run autonomously; create/update/comment operations still require confirmation.",
                color = TextMuted,
                fontSize = 11.sp,
            )

            Text("MONDAY // CRM + OPERATIONS", color = ColorPurple05, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            OutlinedTextField(
                value = mondayToken,
                onValueChange = { mondayToken = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Monday API token") },
                placeholder = { Text(if (mondayConfigured) "Paste replacement token" else "Paste personal token") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(enabled = !busy, onClick = {
                    val clean = mondayToken.trim()
                    if (clean.isBlank()) {
                        mondayStatus = "Paste a Monday token first."
                    } else {
                        monday.saveToken(clean)
                        mondayToken = ""
                        mondayConfigured = true
                        mondayStatus = "Saved securely · tap TEST"
                        runtime.memory.logActivity("monday_config", "Monday token stored in Android Keystore vault", "ok")
                    }
                }) { Text("SAVE") }
                Button(enabled = mondayConfigured && !busy, onClick = {
                    busy = true
                    scope.launch {
                        mondayStatus = withContext(Dispatchers.IO) { monday.status().fold({ it }, { "Test failed: ${it.message}" }) }
                        busy = false
                    }
                }) { Text("TEST") }
                if (mondayConfigured) Button(enabled = !busy, onClick = {
                    monday.removeToken(); mondayConfigured = false; mondayStatus = "Removed"; mondayToken = ""
                }) { Text("REMOVE") }
            }
            Text(mondayStatus, color = if (mondayConfigured) CasperCyanDim else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            Button(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://monday.com/developers/apps/manage")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("OPEN MONDAY DEVELOPER") }

            Spacer(Modifier.height(2.dp))
            Text("GITHUB // CODE + ISSUES + CI", color = ColorPurple05, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            OutlinedTextField(
                value = githubToken,
                onValueChange = { githubToken = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("GitHub fine-grained token") },
                placeholder = { Text(if (githubConfigured) "Paste replacement token" else "Paste fine-grained PAT") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(enabled = !busy, onClick = {
                    val clean = githubToken.trim()
                    if (clean.isBlank()) {
                        githubStatus = "Paste a GitHub token first."
                    } else {
                        github.saveToken(clean)
                        githubToken = ""
                        githubConfigured = true
                        githubStatus = "Saved securely · tap TEST"
                        runtime.memory.logActivity("github_config", "GitHub fine-grained token stored in Android Keystore vault", "ok")
                    }
                }) { Text("SAVE") }
                Button(enabled = githubConfigured && !busy, onClick = {
                    busy = true
                    scope.launch {
                        githubStatus = withContext(Dispatchers.IO) { github.status().fold({ it }, { "Test failed: ${it.message}" }) }
                        busy = false
                    }
                }) { Text("TEST") }
                if (githubConfigured) Button(enabled = !busy, onClick = {
                    github.removeToken(); githubConfigured = false; githubStatus = "Removed"; githubToken = ""
                }) { Text("REMOVE") }
            }
            Text(githubStatus, color = if (githubConfigured) CasperCyanDim else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            Text(
                "Use a fine-grained token with only the repositories and permissions you want CASPER to see. Add Issues write permission only if you want issue/comment tools.",
                color = TextMuted,
                fontSize = 10.sp,
            )
            Button(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("CREATE FINE-GRAINED TOKEN") }
        }
    }

    Spacer(Modifier.height(8.dp))
    SystemDiagnosticsCard(runtime)
}

private val ColorPurple05 = androidx.compose.ui.graphics.Color(0xFF9C6FFF)
