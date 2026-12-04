package com.ultron.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Bg = Color(0xFF0A0A0F)
private val Panel = Color(0xFF15151D)

private val PERMS: Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.CALL_PHONE)
    add(Manifest.permission.SEND_SMS)
    if (Build.VERSION.SDK_INT >= 33) add("android.permission.POST_NOTIFICATIONS")
}.toTypedArray()

private fun hasMic(ctx: Context) =
    ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
fun UltronScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(UltronCore.apiKey.isBlank()) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val listState = rememberLazyListState()

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic(ctx)) pending?.invoke()
        pending = null
    }
    fun withMic(action: () -> Unit) {
        if (hasMic(ctx)) action() else { pending = action; permLauncher.launch(PERMS) }
    }
    fun sendText() {
        val t = input
        input = ""
        if (t.isNotBlank() && UltronCore.state == UState.IDLE) {
            scope.launch { UltronCore.handle(ctx.applicationContext, t, false) }
        }
    }

    LaunchedEffect(UltronCore.messages.size, UltronCore.state) {
        if (UltronCore.messages.isNotEmpty()) listState.animateScrollToItem(UltronCore.messages.lastIndex)
    }

    val status = when (UltronCore.state) {
        UState.IDLE -> if (UltronCore.wakeOn) "SAY “ULTRON”" else "ONLINE"
        UState.LISTENING -> "LISTENING…"
        UState.THINKING -> "PROCESSING…"
        UState.SPEAKING -> "SPEAKING…"
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Crimson, background = Bg, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            GridBackground()
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "ULTRON", color = Crimson, fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = 8.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text("WAKE", color = Color(0xFF9A9AA8), fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = UltronCore.wakeOn,
                        onCheckedChange = { on ->
                            if (on) withMic { UltronService.start(ctx) } else UltronService.stop(ctx)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Crimson, checkedThumbColor = Color.White)
                    )
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, "Settings", tint = Color.Gray)
                    }
                }

                UltronOrb(UltronCore.state != UState.IDLE, Modifier.fillMaxWidth().height(180.dp))
                Text(
                    status, color = Color(0xFF9A9AA8), fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp, letterSpacing = 4.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                if (UltronCore.info.isNotBlank()) {
                    Text(
                        UltronCore.info, color = Color(0xFFFF9A8A), fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(UltronCore.messages) { Bubble(it) }
                }

                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Command Ultron…", color = Color.Gray) },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendText() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Crimson,
                            unfocusedBorderColor = Color(0xFF3A3A48),
                            cursorColor = Crimson,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = { sendText() },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2A2A36))
                    ) { Icon(Icons.Default.Send, "Send", tint = Color.White) }
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = { withMic { UltronService.start(ctx, listen = true) } },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Crimson)
                    ) { Icon(painterResource(R.drawable.ic_mic), "Speak", tint = Color.White) }
                }
            }
        }

        if (showSettings) {
            SettingsDialog(
                onClose = { showSettings = false },
                onSaveKey = { UltronCore.saveKey(it) },
                onPerms = { permLauncher.launch(PERMS) }
            )
        }
    }
}

@Composable
private fun Bubble(m: Msg) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            m.text, color = Color(0xFFEDEDF2), fontSize = 15.sp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(if (m.fromUser) Color(0xFF2A1218) else Panel, RoundedCornerShape(16.dp))
                .border(
                    1.dp,
                    if (m.fromUser) Crimson.copy(alpha = 0.6f) else Color(0xFF2A2A36),
                    RoundedCornerShape(16.dp)
                )
                .padding(12.dp)
        )
    }
}

@Composable
private fun SettingsDialog(onClose: () -> Unit, onSaveKey: (String) -> Unit, onPerms: () -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(UltronCore.apiKey) }
    fun open(i: Intent) { runCatching { ctx.startActivity(i) } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ultron setup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Free Groq key from console.groq.com → API Keys (stays on this phone).", fontSize = 13.sp)
                OutlinedTextField(key, { key = it }, singleLine = true, placeholder = { Text("gsk_...") })
                Text("2. Permissions: mic, contacts, calls, SMS, notifications.", fontSize = 13.sp)
                OutlinedButton(onClick = onPerms) { Text("Grant permissions") }
                Text("3. Lets Ultron open apps when you say the wake word with the screen off.", fontSize = 13.sp)
                OutlinedButton(onClick = {
                    open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }) { Text("Display over other apps") }
                Text("4. Lets Ultron read the screen, tap and type in any app. Find Ultron in the list and turn it on.", fontSize = 13.sp)
                OutlinedButton(onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility (screen control)") }
                Text("5. Keeps the wake word alive in the background. Set Ultron to Unrestricted.", fontSize = 13.sp)
                OutlinedButton(onClick = { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Battery settings") }
            }
        },
        confirmButton = { TextButton(onClick = { onSaveKey(key); onClose() }) { Text("Save", color = Crimson) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } }
    )
}

@Composable
private fun GridBackground() {
    Canvas(Modifier.fillMaxSize()) {
        val step = 36.dp.toPx()
        val col = Color(0xFFFF2A3A).copy(alpha = 0.06f)
        var x = 0f
        while (x < size.width) { drawLine(col, Offset(x, 0f), Offset(x, size.height)); x += step }
        var y = 0f
        while (y < size.height) { drawLine(col, Offset(0f, y), Offset(size.width, y)); y += step }
    }
}
