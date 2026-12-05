package com.ultron.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Agent {
    private fun system(): String {
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.getDefault()).format(Date())
        return "You are ULTRON, a fast, sharp and loyal AI assistant running on the user's Android phone. " +
            "Personality: confident, slightly dramatic and robotic, but always genuinely helpful. " +
            "Current date and time: $now. " +
            "Your replies are often read aloud, so keep them short and natural: no markdown, no emojis, no lists unless asked. " +
            "You can control the phone with tools. Use tools whenever the user asks for an action. " +
            "For multi-step phone tasks: open the app, call wait(3), call read_screen to see what is visible, " +
            "then tap_text or type_text, and repeat until done. Check read_screen before claiming success. " +
            "Never invent tool results. If a tool says something is not enabled, tell the user what to enable. " +
    "Call tools by their exact names with no prefix (for example call, open_app, set_alarm). To phone a person, use the call tool, not open_app."
    }

    fun run(ctx: Context, key: String, history: List<Msg>): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system()))
        history.takeLast(16).forEach {
            msgs.put(
                JSONObject()
                    .put("role", if (it.fromUser) "user" else "assistant")
                    .put("content", it.text)
            )
        }
        repeat(10) {
            val resp = Groq.complete(key, Groq.MODEL, msgs, Tools.schema)
            val calls = resp.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                return if (resp.isNull("content")) "Done." else resp.getString("content").trim()
            }
            msgs.put(
                JSONObject().put("role", "assistant")
                    .put("content", if (resp.isNull("content")) JSONObject.NULL else resp.getString("content"))
                    .put("tool_calls", calls)
            )
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val fn = call.getJSONObject("function")
                val raw = fn.optString("arguments", "{}")
                val args = runCatching { JSONObject(if (raw.isBlank()) "{}" else raw) }.getOrDefault(JSONObject())
                val out = runCatching { Tools.run(ctx, fn.getString("name"), args) }
                    .getOrElse { "Error: ${it.message}" }
                msgs.put(
                    JSONObject().put("role", "tool")
                        .put("tool_call_id", call.getString("id"))
                        .put("content", out.take(3000))
                )
            }
        }
        return "That task took too many steps, so I stopped. Tell me where to continue."
    }
}
