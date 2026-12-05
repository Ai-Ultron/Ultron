package com.ultron.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Section(title: String) {
    Text(
        title, color = Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        fontSize = 13.sp, letterSpacing = 3.sp, modifier = Modifier.padding(top = 22.dp, bottom = 6.dp)
    )
}

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = UltronCore.profile

    var callMe by remember { mutableStateOf(p.callMe) }
    var wake by remember { mutableStateOf(p.wakeWord) }
    var key by remember { mutableStateOf(UltronCore.apiKey) }
    var gem by remember { Groq.loadKeys(ctx); mutableStateOf(Groq.geminiKey) }
    var lockOn by remember { mutableStateOf(VoicePrint.lockOn(ctx)) }
    var enrolled by remember { mutableStateOf(VoicePrint.isEnrolled(ctx)) }
    var strict by remember { mutableStateOf(VoicePrint.threshold(ctx)) }
    var screenOff by remember { mutableStateOf(VoicePrint.screenOffListening(ctx)) }
    var enrollMsg by remember { mutableStateOf("") }
    var enrolling by remember { mutableStateOf(false) }
    var rate by remember { mutableStateOf(p.rate) }
    var pitch by remember { mutableStateOf(p.pitch) }
    var voice by remember { mutableStateOf(p.voiceName) }
    var voices by remember { mutableStateOf<List<Speaker.VoiceOption>>(emptyList()) }
    var wakeOk by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(Unit) { voices = Speaker.listVoices(ctx) }
    LaunchedEffect(wake) { wakeOk = withContext(Dispatchers.IO) { WakeWord.inVocabulary(ctx, wake) } }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    fun open(i: Intent) { runCatching { ctx.startActivity(i) } }
    fun preview() {
        val name = callMe.ifBlank { "there" }
        scope.launch {
            Speaker.say(ctx, "Hello $name. I am Vision. How can I help you today?", p.copy(voiceName = voice, rate = rate, pitch = pitch))
        }
    }
    fun enroll() {
        if (enrolling) return
        enrolling = true
        enrollMsg = "Recording for 8 seconds. Keep talking normally now…"
        scope.launch {
            val wasOn = UltronCore.wakeOn
            if (wasOn) UltronService.stop(ctx)
            val msg = withContext(Dispatchers.IO) { VoicePrint.enroll(ctx, 8) }
            enrolled = VoicePrint.isEnrolled(ctx)
            lockOn = VoicePrint.lockOn(ctx)
            enrollMsg = msg
            if (wasOn) UltronService.start(ctx)
            enrolling = false
        }
    }
    fun save() {
        val newWake = wake.trim().lowercase().ifBlank { "vision" }
        val changed = newWake != p.wakeWord
        UltronCore.saveKey(key)
        Groq.saveKeys(ctx, gem, Groq.openRouterKey)
        VoicePrint.setLock(ctx, lockOn && enrolled)
        VoicePrint.setThreshold(ctx, strict)
        VoicePrint.setScreenOffListening(ctx, screenOff)
        UltronCore.saveProfile(p.copy(callMe = callMe.trim(), wakeWord = newWake, voiceName = voice, rate = rate, pitch = pitch))
        if (changed && UltronCore.wakeOn) {
            UltronService.stop(ctx)
            UltronService.start(ctx)
        }
        onClose()
    }

    BackHandler { onClose() }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(
            "SETTINGS", color = Gold, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
            fontSize = 20.sp, letterSpacing = 6.sp
        )

        Section("PERSONAL")
        OutlinedTextField(
            callMe, { callMe = it }, label = { Text("What should I call you?") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            wake, { wake = it }, label = { Text("Wake word (1–2 words)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )
        when (wakeOk) {
            true -> Text("✔ In my offline dictionary, should work.", color = Mint, fontSize = 12.sp)
            false -> Text("✖ Not in my offline dictionary, it may not work. Try a common English word.", color = Color(0xFFFF6B6B), fontSize = 12.sp)
            null -> Text("Could not verify this word.", color = Muted, fontSize = 12.sp)
        }

        Section("VOICE")
        Text("Speed", color = Muted, fontSize = 12.sp)
        Slider(
            rate, { rate = it }, valueRange = 0.7f..1.3f,
            colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan)
        )
        Text("Pitch", color = Muted, fontSize = 12.sp)
        Slider(
            pitch, { pitch = it }, valueRange = 0.7f..1.3f,
            colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan)
        )
        Button(
            onClick = { preview() },
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
        ) { Text("▶ Test voice") }
        Spacer(Modifier.height(8.dp))
        if (voices.isEmpty()) {
            Text("No English voices found. Install Google Speech Services voices in your phone's text-to-speech settings.", color = Muted, fontSize = 12.sp)
        } else {
            Text("Tap a voice to select it (best first):", color = Muted, fontSize = 12.sp)
            voices.take(15).forEach { v ->
                val sel = v.name == voice || (voice.isBlank() && v == voices.first())
                Text(
                    v.label, color = if (sel) Color.Black else Color(0xFFE8F4FA), fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .background(if (sel) Cyan else Panel, RoundedCornerShape(10.dp))
                        .clickable { voice = v.name; preview() }
                        .padding(10.dp)
                )
            }
        }

        Section("API KEY")
        Text("Free key from console.groq.com → API Keys. Stored only on this phone.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            key, { key = it }, singleLine = true, placeholder = { Text("gsk_...") },
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )

        Section("BACKUP AI KEY (OPTIONAL)")
        Text("Free Gemini key from aistudio.google.com. Used when Groq is rate-limited. Stored only on this phone.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            gem, { gem = it }, singleLine = true, placeholder = { Text("AIza...") },
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )

        Section("VOICE LOCK AND BATTERY")
        Text("Vision wakes only for your voice. Enroll once in a quiet room, then tap SAVE.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { enroll() }, enabled = !enrolling,
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
            ) { Text(if (enrolled) "Re-enroll my voice" else "Enroll my voice") }
            OutlinedButton(onClick = { if (enrolled) lockOn = !lockOn }) {
                Text(if (lockOn && enrolled) "Voice lock: ON" else "Voice lock: OFF")
            }
        }
        if (enrollMsg.isNotBlank()) Text(enrollMsg, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        Text("Strictness: left is stricter, right is more forgiving", color = Muted, fontSize = 12.sp)
        Slider(
            strict, { strict = it }, valueRange = 0.30f..0.80f,
            colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan)
        )
        Text(
            "If it ignores you, move right. If other people can wake it, move left. After each wake attempt the measured voice distance shows under the orb.",
            color = Muted, fontSize = 11.sp
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { screenOff = !screenOff }) {
            Text(if (screenOff) "Listen with screen off: ON (more battery)" else "Listen with screen off: OFF (saves battery)")
        }

        Section("MEMORY")
        Text(
            if (UltronCore.facts.isEmpty()) "I don't remember anything about you yet. Just tell me things, or say \"remember that…\"."
            else "I remember ${UltronCore.facts.size} things about you:",
            color = Muted, fontSize = 12.sp
        )
        UltronCore.facts.takeLast(10).forEach { Text("• $it", color = Color(0xFFE8F4FA), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { UltronCore.clearMemory() }) { Text("Clear memory") }
            OutlinedButton(onClick = { UltronCore.clearChat() }) { Text("Clear chat") }
        }

        Section("PHONE SETUP")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { permLauncher.launch(PERMS) }) { Text("Permissions") }
            OutlinedButton(onClick = {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Overlay") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility") }
            OutlinedButton(onClick = { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Battery") }
        }
        Text(
            "Overlay: lets Vision open apps from the background. Accessibility: find Vision in the list and turn it on. Battery: set Vision to Unrestricted.",
            color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)
        )

        Section("ACCOUNT")
        Text("Signed in as @${UltronCore.user ?: ""}", color = Muted, fontSize = 13.sp)
        OutlinedButton(onClick = { UltronCore.logout(ctx) }, modifier = Modifier.padding(top = 6.dp)) { Text("Sign out") }

        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { save() }, modifier = Modifier.weight(1f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color.Black)
            ) { Text("SAVE", fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = onClose) { Text("Cancel", color = Muted) }
        }
        Spacer(Modifier.height(20.dp))
    }
}
