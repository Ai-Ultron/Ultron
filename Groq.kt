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
)

/**
 * Same entry point as before: Groq.complete(key, model, messages, tools).
 * Now it trims history, picks a model by difficulty, waits and retries on 429,
 * and falls back to other models/providers. Nothing else in the app needs to change.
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

    var geminiKey: String = ""
    var openRouterKey: String = ""

    /** Name of the provider that answered last (handy to show in the UI). */
    @Volatile var lastProvider: String = ""

    /** Returns the assistant "message" object (may contain tool_calls). */
    fun complete(key: String, model: String, messages: JSONArray, tools: JSONArray? = null): JSONObject {
        val msgs = trim(messages, 8)
        val hard = isHard(msgs)

        val list = mutableListOf<Provider>()
        if (key.isNotBlank()) {
            if (hard) {
                list += Provider("Groq", GROQ_URL, key, model, true)
                list += Provider("Groq", GROQ_URL, key, GROQ_ALT, true)
            } else {
                // Rate limits are per model, so the small model has its own bucket.
                list += Provider("Groq", GROQ_URL, key, GROQ_FAST, true)
                list += Provider("Groq", GROQ_URL, key, model, true)
            }
        }
        if (geminiKey.isNotBlank()) list += Provider("Gemini", GEMINI_URL, geminiKey, GEMINI_MODEL, false)
        if (openRouterKey.isNotBlank()) list += Provider("OpenRouter", OPENROUTER_URL, openRouterKey, OPENROUTER_MODEL, false)
        if (key.isNotBlank() && hard) list += Provider("Groq", GROQ_URL, key, GROQ_FAST, true)

        var lastErr = "No AI provider available. Add a Groq key in Settings."
        for (p in list) {
            var tries = 0
            while (tries < 2) {
                tries++
                val (code, text) = try {
                    post(p, buildBody(p, msgs, tools, hard))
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
                    val wait = retryAfterMs(text)
                    if (wait in 1..2500 && tries < 2) {
                        Thread.sleep(wait + 100)
                        continue
                    }
                }
                break // move on to the next provider/model
            }
        }
        error(lastErr)
    }

    private fun buildBody(p: Provider, msgs: JSONArray, tools: JSONArray?, hard: Boolean): JSONObject {
        val body = JSONObject()
            .put("model", p.model)
            .put("messages", msgs)
            .put("temperature", 0.5)
        // Groq counts the max output size toward your tokens-per-minute estimate,
        // so keep it modest.
        if (p.isGroq) body.put("max_completion_tokens", 1500) else body.put("max_tokens", 1500)
        if (p.isGroq && p.model.startsWith("openai/gpt-oss")) {
            body.put("reasoning_effort", if (hard) "medium" else "low")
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

    /** Parses "Please try again in 1.875s" or "630ms". Returns 0 if not found. */
    private fun retryAfterMs(t: String): Long {
        val m = Regex("try again in ([0-9.]+)(ms|s)").find(t) ?: return 0
        val v = m.groupValues[1].toDoubleOrNull() ?: return 0
        return if (m.groupValues[2] == "ms") v.toLong() else (v * 1000).toLong()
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
}

