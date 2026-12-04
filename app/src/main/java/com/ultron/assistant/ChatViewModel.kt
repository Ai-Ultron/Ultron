package com.ultron.assistant

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Msg(val fromUser: Boolean, val text: String)

enum class UState { IDLE, LISTENING, THINKING, SPEAKING }

/** Shared brain + state used by both the UI and the background voice service. */
object UltronCore {
    val messages = mutableStateListOf<Msg>()
    var state by mutableStateOf(UState.IDLE)
    var wakeOn by mutableStateOf(false)
    var info by mutableStateOf("")
    var apiKey by mutableStateOf("")
        private set

    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.applicationContext.getSharedPreferences("ultron", Context.MODE_PRIVATE)
        apiKey = prefs?.getString("key", "") ?: ""
    }

    fun saveKey(k: String) {
        apiKey = k.trim()
        prefs?.edit()?.putString("key", apiKey)?.apply()
    }

    suspend fun handle(ctx: Context, text: String, speak: Boolean) {
        val t = text.trim()
        if (t.isEmpty()) return
        messages.add(Msg(true, t))
        if (apiKey.isBlank()) {
            val m = "I need my Groq API key first. Open settings and add it."
            messages.add(Msg(false, m))
            if (speak) Speaker.say(ctx, m)
            return
        }
        try {
            state = UState.THINKING
            val snapshot = messages.toList()
            val reply = withContext(Dispatchers.IO) {
                runCatching { Agent.run(ctx.applicationContext, apiKey, snapshot) }
                    .getOrElse { "⚠ ${it.message ?: "Something went wrong"}" }
            }
            messages.add(Msg(false, reply))
            if (speak) {
                state = UState.SPEAKING
                Speaker.say(ctx, reply)
            }
        } finally {
            state = UState.IDLE
        }
    }
}
