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

object Groq {
    private const val API_URL = "https://api.groq.com/openai/v1/chat/completions"
    const val MODEL = "openai/gpt-oss-120b"

    /** Returns the assistant "message" object (may contain tool_calls). */
    fun complete(key: String, model: String, messages: JSONArray, tools: JSONArray? = null): JSONObject {
        val body = JSONObject().put("model", model).put("messages", messages).put("temperature", 0.5)
        if (model.startsWith("openai/gpt-oss")) body.put("reasoning_effort", "medium")
        if (tools != null) body.put("tools", tools).put("tool_choice", "auto")
        var last = ""
        for (attempt in 0..2) {
            val (code, text) = post(key, body)
            if (code in 200..299) {
                return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            }
            last = "Groq error $code: ${text.take(250)}"
            if (!(code == 400 && text.contains("tool_use_failed"))) break
        }
        error(last)
    }

    private fun post(key: String, body: JSONObject): Pair<Int, String> {
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        return code to text
    }
}
