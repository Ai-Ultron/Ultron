package com.ultron.assistant

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Msg(val fromUser: Boolean, val text: String)

enum class UState { IDLE, LISTENING, THINKING, SPEAKING }

/** Shared brain + state used by the UI and the background voice service. */
object UltronCore {
    val messages = mutableStateListOf<Msg>()
    val facts = mutableStateListOf<String>()
    var state by mutableStateOf(UState.IDLE)
    var wakeOn by mutableStateOf(false)
    var info by mutableStateOf("")
    var apiKey by mutableStateOf("")
        private set
    var user by mutableStateOf<String?>(null)
        private set
    var profile by mutableStateOf(Profile())
        private set

    private var prefs: SharedPreferences? = null
    private var data: SharedPreferences? = null
    private val main = Handler(Looper.getMainLooper())

    fun init(ctx: Context) {
        if (prefs != null) return
        val app = ctx.applicationContext
        prefs = app.getSharedPreferences("ultron", Context.MODE_PRIVATE)
        data = app.getSharedPreferences("vision_data", Context.MODE_PRIVATE)
        apiKey = prefs?.getString("key", "") ?: ""
        Auth.currentUser(app)?.let { login(it, null) }
    }

    fun saveKey(k: String) {
        apiKey = k.trim()
        prefs?.edit()?.putString("key", apiKey)?.apply()
    }

    // ---------- accounts / per-user data ----------
    fun login(username: String, callMe: String?) {
        val d = data ?: return
        user = username
        val saved = d.getString("p:$username", null)
            ?.let { runCatching { Profile.fromJson(JSONObject(it)) }.getOrNull() } ?: Profile()
        profile = saved.copy(username = username, callMe = callMe ?: saved.callMe)
        if (callMe != null) saveProfile(profile)

        facts.clear()
        runCatching { JSONArray(d.getString("m:$username", "[]")) }.getOrNull()?.let {
            for (i in 0 until it.length()) facts.add(it.getString(i))
        }
        messages.clear()
        runCatching { JSONArray(d.getString("c:$username", "[]")) }.getOrNull()?.let {
            for (i in 0 until it.length()) {
                val o = it.getJSONObject(i)
                messages.add(Msg(o.getBoolean("u"), o.getString("t")))
            }
        }
    }

    fun logout(ctx: Context) {
        UltronService.stop(ctx)
        Auth.signOut(ctx)
        user = null
        messages.clear()
        facts.clear()
        profile = Profile()
    }

    fun saveProfile(p: Profile) {
        profile = p
        data?.edit()?.putString("p:${p.username}", p.toJson().toString())?.apply()
    }

    fun addFact(fact: String) {
        val f = fact.trim().take(200)
        if (f.isEmpty()) return
        main.post {
            if (facts.none { it.equals(f, true) }) facts.add(f)
            while (facts.size > 60) facts.removeAt(0)
            persistFacts()
        }
    }

    fun clearMemory() {
        facts.clear()
        persistFacts()
    }

    fun clearChat() {
        messages.clear()
        persistChat()
    }

    private fun persistFacts() {
        val u = user ?: return
        val arr = JSONArray()
        facts.forEach { arr.put(it) }
        data?.edit()?.putString("m:$u", arr.toString())?.apply()
    }

    private fun persistChat() {
        val u = user ?: return
        val arr = JSONArray()
        messages.takeLast(40).forEach { arr.put(JSONObject().put("u", it.fromUser).put("t", it.text)) }
        data?.edit()?.putString("c:$u", arr.toString())?.apply()
    }

    // ---------- main entry for every command ----------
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
            persistChat()
            if (speak) {
                state = UState.SPEAKING
                Speaker.say(ctx, reply)
            }
        } finally {
            if (info.startsWith("▶")) info = ""
            state = UState.IDLE
        }
    }
}
