package com.ultron.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AuthScreen() {
    val ctx = LocalContext.current
    var signUp by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var callMe by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun submit() {
        val err = if (signUp) Auth.signUp(ctx, user, pass) else Auth.signIn(ctx, user, pass)
        if (err != null) {
            error = err
        } else {
            val u = user.trim().lowercase()
            UltronCore.login(u, if (signUp) callMe.trim().ifBlank { u } else null)
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        UltronOrb(UState.IDLE, Modifier.size(190.dp))
        Text(
            "VISION", color = Cyan, fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = 10.sp
        )
        Text(
            if (signUp) "CREATE YOUR PROFILE" else "WELCOME BACK",
            color = Gold, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 3.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 20.dp)
        )

        OutlinedTextField(
            user, { user = it; error = "" }, label = { Text("Username") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            pass, { pass = it; error = "" }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
        )
        if (signUp) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                callMe, { callMe = it }, label = { Text("What should I call you?") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), colors = visionFieldColors()
            )
        }
        if (error.isNotBlank()) {
            Text(error, color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = { submit() },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color.Black)
        ) { Text(if (signUp) "SIGN UP" else "SIGN IN", fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
        TextButton(onClick = { signUp = !signUp; error = "" }) {
            Text(
                if (signUp) "Already have an account? Sign in" else "New here? Create an account",
                color = Gold
            )
        }
        Text(
            "Accounts and memories are stored only on this phone.",
            color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)
        )
    }
}
