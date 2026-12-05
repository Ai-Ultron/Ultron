package com.ultron.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Http {
    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "UltronAssistant/1.0")
        return c.inputStream.bufferedReader().readText()
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

private data class Provider(
    val name: String,
    val url: String,
    val key: String,
    val model: String,
    val isGroq: Boolean
) {
    val id: String get() = "$name|$model"
}

/**
 * Same entry point as before: Groq.complete(key, model, messages, tools).
 * v2: smaller requests (long tool results are cut), per-model cooldowns after a 429,
 * automatic fallback to other models/providers, and one patient retry pass.
 *
 * Optional extra providers (free tiers). Set them from your Settings/Store at startup:
 *   Groq.geminiKey = "..."      // Google AI Studio key
 *   Groq.openRouterKey = "..."  // OpenRouter key
 * NEVER hardcode keys in this file: your repo is public.
 */
object Groq {
    const val MODEL = "openai/gpt-oss-120b"

    private const val GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"
    private const val GEMINI_URL =
        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    private const val OPENROUTER_URL = "https://openrouter.ai/api/v1/chat/completions"

    // Model names change often. Check each provider's model list and update these.
    private const val GROQ_FAST = "openai/gpt-oss-20b"
    private const val GROQ_ALT = "llama-3.3-70b-versatile"
    private const val GEMINI_MODEL = "gemini-2.5-flash"
    private const val OPENROUTER_MODEL = "openai/gpt-oss-120b:free"

    private const val MAX_TOOL_RESULT_CHARS = 1500
    private const val MAX_PATIENT_WAIT_MS = 8000L

    var geminiKey: String = ""
    var openRouterKey: String = ""

    /** Name of the provider that answered last (handy to show in the UI). */
    @Volatile var lastProvider: String = ""

    // provider id -> time (ms) until which it is rate-limited
    private val coolUntil = HashMap<String, Long>()

    private const val KEY_PREFS = "vision_keys"

    /** Loads the optional backup-provider keys saved from Settings. Cheap; safe to call often. */
    fun loadKeys(ctx: android.content.Context) {
        val p = ctx.applicationContext.getSharedPreferences(KEY_PREFS, android.content.Context.MODE_PRIVATE)
        geminiKey = p.getString("gemini", "") ?: ""
        openRouterKey = p.getString("openrouter", "") ?: ""
    }

    fun saveKeys(ctx: android.content.Context, gemini: String, openRouter: String) {
        geminiKey = gemini.trim()
        openRouterKey = openRouter.trim()
        ctx.applicationContext.getSharedPreferences(KEY_PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString("gemini", geminiKey).putString("openrouter", openRouterKey).apply()
    }

    /** Returns the assistant "message" object (may contain tool_calls). */
    @Synchronized
    fun complete(key: String, model: String, messages: JSONArray, tools: JSONArray? = null, deep: Boolean = false): JSONObject {
        val msgs = slim(trim(messages, 6))
        val hard = deep || isHard(msgs)

        // A specific model (for example "groq/compound-mini" used by web search) is used as asked, with no swapping.
        val pinned = model != MODEL
        val list = mutableListOf<Provider>()
        if (key.isNotBlank()) {
            if (pinned) {
                list += Provider("Groq", GROQ_URL, key, model, true)
            } else if (hard) {
                list += Provider("Groq", GROQ_URL, key, model, true)
                list += Provider("Groq", GROQ_URL, key, GROQ_ALT, true)
            } else {
                list += Provider("Groq", GROQ_URL, key, GROQ_FAST, true)
                list += Provider("Groq", GROQ_URL, key, model, true)
                list += Provider("Groq", GROQ_URL, key, GROQ_ALT, true)
            }
        }
        if (!pinned && geminiKey.isNotBlank()) list += Provider("Gemini", GEMINI_URL, geminiKey, GEMINI_MODEL, false)
        if (!pinned && openRouterKey.isNotBlank()) list += Provider("OpenRouter", OPENROUTER_URL, openRouterKey, OPENROUTER_MODEL, false)

        // Heavy tasks: prefer Gemini first when a key is saved (much higher free limits than Groq).
        if (deep) {
            val gi = list.indexOfFirst { it.name == "Gemini" }
            if (gi > 0) list.add(0, list.removeAt(gi))
        }
        val outTokens = if (deep) 3500 else 1200

        var lastErr = "No AI provider available. Add a Groq key in Settings."
        for (pass in 0..1) {
            val now = System.currentTimeMillis()
            val ready = list.filter { (coolUntil[it.id] ?: 0L) <= now }
            for (p in ready) {
                var tries = 0
                while (tries < 2) {
                    tries++
                    val (code, text) = try {
                        post(p, buildBody(p, msgs, tools, hard, outTokens))
                    } catch (e: Exception) {
                        0 to (e.message ?: "network error")
                    }
                    if (code in 200..299) {
                        lastProvider = "${p.name} (${p.model})"
                        return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                    }
                    lastErr = "${p.name} error $code: ${text.take(200)}"
                    if (code == 400 && text.contains("tool_use_failed")) continue
                    if (code == 429) {
                        val w = retryAfterMs(text)
                        coolUntil[p.id] = System.currentTimeMillis() + (if (w > 0) w else 15000L) + 200L
                    }
                    break // try the next provider/model
                }
            }
            // Everything failed or was cooling down: wait briefly for the soonest one, then one more pass.
            val soonest = list.minOfOrNull { coolUntil[it.id] ?: 0L } ?: break
            val wait = soonest - System.currentTimeMillis()
            if (pass == 0 && wait in 1..MAX_PATIENT_WAIT_MS) {
                Thread.sleep(wait)
            } else {
                if (wait > 0) lastErr = "All models are rate-limited. Try again in ${wait / 1000 + 1}s."
                break
            }
        }
        error(lastErr)
    }

    private fun buildBody(p: Provider, msgs: JSONArray, tools: JSONArray?, hard: Boolean, maxOut: Int): JSONObject {
        val body = JSONObject()
            .put("model", p.model)
            .put("messages", msgs)
            .put("temperature", 0.5)
        // Groq counts the max output size toward your tokens-per-minute estimate, so keep it modest.
        if (p.isGroq) body.put("max_completion_tokens", maxOut) else body.put("max_tokens", maxOf(maxOut, 1500))
        if (p.isGroq && p.model.startsWith("openai/gpt-oss")) {
            body.put("reasoning_effort", if (maxOut > 2000) "high" else if (hard) "medium" else "low")
        }
        if (tools != null) body.put("tools", tools).put("tool_choice", "auto")
        return body
    }

    private fun post(p: Provider, body: JSONObject): Pair<Int, String> {
        val conn = (URL(p.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${p.key}")
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        return code to text
    }

    /** Parses "try again in 1.875s", "630ms" or "2m3.4s". Returns 0 if not found. */
    private fun retryAfterMs(t: String): Long {
        val m = Regex("try again in ((\\d+)m)?([0-9.]+)(ms|s)").find(t) ?: return 0
        val mins = m.groupValues[2].toLongOrNull() ?: 0L
        val v = m.groupValues[3].toDoubleOrNull() ?: return 0
        val ms = if (m.groupValues[4] == "ms") v.toLong() else (v * 1000).toLong()
        return mins * 60000L + ms
    }

    /** Long or "thinking" requests go to the strongest model first. */
    private fun isHard(msgs: JSONArray): Boolean {
        for (i in msgs.length() - 1 downTo 0) {
            val m = msgs.getJSONObject(i)
            if (m.optString("role") == "user") {
                val t = m.optString("content").lowercase()
                val words = listOf(
                    "write", "code", "essay", "explain", "research", "plan",
                    "analy", "compare", "summar", "step by step", "debug"
                )
                return t.length > 250 || words.any { t.contains(it) }
            }
        }
        return false
    }

    /**
     * Keeps system messages plus the last ~[keep] messages, always starting at a
     * "user" message so tool_call / tool result pairs are never split.
     */
    private fun trim(msgs: JSONArray, keep: Int): JSONArray {
        val n = msgs.length()
        if (n <= keep + 1) return msgs
        var start = n - keep
        while (start > 0 && msgs.getJSONObject(start).optString("role") != "user") start--
        val out = JSONArray()
        var i = 0
        while (i < n && msgs.getJSONObject(i).optString("role") == "system") {
            out.put(msgs.get(i)); i++
        }
        for (j in maxOf(start, i) until n) out.put(msgs.get(j))
        return out
    }

    /** Cuts very long tool results (e.g. screen dumps) so each request stays small. */
    private fun slim(msgs: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            val c = m.opt("content")
            if (m.optString("role") == "tool" && c is String && c.length > MAX_TOOL_RESULT_CHARS) {
                out.put(JSONObject(m.toString()).put("content", c.take(MAX_TOOL_RESULT_CHARS) + " ...[truncated]"))
            } else {
                out.put(m)
            }
        }
        return out
    }
}
