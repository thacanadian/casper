package com.casper.ai.drive

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.casper.ai.CasperApplication
import com.casper.ai.MainActivity
import com.casper.ai.presence.CasperPresenceService
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.*

private val Ink = Color(0xFF050A12)
private val Navy = Color(0xFF101B2C)
private val Blue = Color(0xFF009DFF)
private val White = Color(0xFFF5F8FF)

class CasperDriveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var destination by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("Ready for your next command") }
            val clock = remember { SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) }
            MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Ink, surface = Navy)) {
                Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column { Text("CASPER", color = White, fontWeight = FontWeight.Bold, fontSize = 24.sp); Text("DRIVE / PRIVATE COCKPIT", color = Blue, fontSize = 11.sp) }
                        Text(clock, color = White, fontSize = 19.sp)
                    }
                    Text("Good to have you aboard.", color = White, fontSize = 26.sp, fontWeight = FontWeight.Light)
                    Surface(color = Navy, shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("NAVIGATION", color = Blue, fontSize = 12.sp)
                            Text("Where are we heading?", color = White, fontSize = 22.sp)
                            OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("Destination") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                val uri = Uri.parse("google.navigation:q=" + Uri.encode(destination))
                                val nav = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
                                try { startActivity(nav); status = "Navigation opened in Google Maps" }
                                catch (_: Exception) { status = "Install Google Maps to navigate" }
                            }, enabled = destination.isNotBlank()) { Text("Start navigation") }
                        }
                    }
                    Surface(color = Navy, shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("CASPER / VOICE", color = Blue, fontSize = 12.sp)
                            Text(status, color = White, fontSize = 19.sp)
                            Button(onClick = {
                                val intent = Intent(this@CasperDriveActivity, CasperPresenceService::class.java).setAction(CasperPresenceService.ACTION_MANUAL_WAKE)
                                try { ContextCompat.startForegroundService(this@CasperDriveActivity, intent); status = "Voice session requested" }
                                catch (_: Exception) { status = "Enable microphone access in Casper" }
                            }) { Text("Speak to Casper") }
                            Text("Use only when safely parked; keep eyes on the road.", color = Color.LightGray, fontSize = 12.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            val intent = packageManager.getLaunchIntentForPackage("com.spotify.music")
                            if (intent != null) startActivity(intent) else status = "Spotify not installed"
                        }) { Text("Open music") }
                        OutlinedButton(onClick = { startActivity(Intent(this@CasperDriveActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_BRIEFING, true)) }) { Text("Briefing") }
                    }
                    Text("PHONE DRIVE MODE · Not an Android Auto replacement", color = Color.Gray, fontSize = 11.sp)
                }
            }
        }
    }
}
