package com.ultron.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val PERMS: Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.CALL_PHONE)
    add(Manifest.permission.SEND_SMS)
    if (Build.VERSION.SDK_INT >= 33) add("android.permission.POST_NOTIFICATIONS")
}.toTypedArray()

internal fun hasMic(ctx: Context) =
    ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
fun VisionApp() {
    var showSettings by remember { mutableStateOf(false) }
    var askedKey by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(UltronCore.user) {
        if (UltronCore.user != null && UltronCore.apiKey.isBlank() && !askedKey) {
            showSettings = true
            askedKey = true
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Bg, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            HexBackground()
            when {
                UltronCore.user == null -> AuthScreen()
                showSettings -> SettingsScreen(onClose = { showSettings = false })
                else -> MainScreen(onSettings = { showSettings = true })
            }
        }
    }
}

@Composable
private fun MainScreen(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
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

    val wakePhrase = UltronCore.profile.wakeWord.uppercase()
    val status = when (UltronCore.state) {
        UState.IDLE -> if (UltronCore.wakeOn) "SAY “$wakePhrase”" else "STANDBY"
        UState.LISTENING -> "LISTENING…"
        UState.THINKING -> "PROCESSING…"
        UState.SPEAKING -> "SPEAKING…"
    }
    val callMe = UltronCore.profile.callMe

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "VISION", color = Cyan, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = 8.sp
                )
                Text(
                    if (callMe.isBlank()) "ONLINE" else "AT YOUR SERVICE, ${callMe.uppercase()}",
                    color = Gold, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp
                )
            }
            Text("WAKE", color = Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp)
            Spacer(Modifier.width(6.dp))
            Switch(
                checked = UltronCore.wakeOn,
                onCheckedChange = { on ->
                    if (on) withMic { UltronService.start(ctx) } else UltronService.stop(ctx)
                },
                colors = SwitchDefaults.colors(checkedTrackColor = Cyan, checkedThumbColor = Color.White)
            )
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings", tint = Muted) }
        }

        UltronOrb(UltronCore.state, Modifier.fillMaxWidth().height(190.dp))
        Text(
            status, color = Muted, fontFamily = FontFamily.Monospace,
            fontSize = 12.sp, letterSpacing = 4.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        if (UltronCore.info.isNotBlank()) {
            Text(
                UltronCore.info, color = Gold, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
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
                placeholder = { Text("Ask Vision…", color = Muted) },
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendText() }),
                colors = visionFieldColors()
            )
            Spacer(Modifier.width(6.dp))
            FilledIconButton(
                onClick = { sendText() },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF16283A))
            ) { Icon(Icons.Default.Send, "Send", tint = Color.White) }
            Spacer(Modifier.width(6.dp))
            FilledIconButton(
                onClick = { withMic { UltronService.start(ctx, listen = true) } },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Gold)
            ) { Icon(painterResource(R.drawable.ic_mic), "Speak", tint = Color.Black) }
        }
    }
}

@Composable
private fun Bubble(m: Msg) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            m.text, color = Color(0xFFE8F4FA), fontSize = 15.sp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(if (m.fromUser) Color(0xFF0E2536) else Panel, RoundedCornerShape(16.dp))
                .border(
                    1.dp,
                    if (m.fromUser) Cyan.copy(alpha = 0.55f) else Gold.copy(alpha = 0.35f),
                    RoundedCornerShape(16.dp)
                )
                .padding(12.dp)
        )
    }
}

@Composable
fun HexBackground() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.radialGradient(
                listOf(Cyan.copy(alpha = 0.12f), Color.Transparent),
                center = Offset(size.width / 2f, size.height * 0.16f), radius = size.width
            )
        )
        val s = 26.dp.toPx()
        val h = (sqrt(3.0) * s).toFloat()
        val col = Cyan.copy(alpha = 0.05f)
        var cx = 0f
        var colIdx = 0
        while (cx < size.width + s) {
            var cy = if (colIdx % 2 == 0) 0f else h / 2f
            while (cy < size.height + h) {
                val path = Path()
                for (i in 0 until 6) {
                    val a = Math.toRadians(60.0 * i)
                    val x = cx + (cos(a) * s).toFloat()
                    val y = cy + (sin(a) * s).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, col, style = Stroke(1.dp.toPx()))
                cy += h
            }
            cx += 1.5f * s
            colIdx++
        }
    }
}
