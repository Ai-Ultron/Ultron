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
        val p = UltronCore.profile
        val who = if (p.callMe.isBlank()) "The user has not told you their name yet." else "The user's name is ${p.callMe}. Address them by this name now and then, not in every sentence."
        val mem = if (UltronCore.facts.isEmpty()) "nothing yet" else UltronCore.facts.joinToString("; ")
        return "You are VISION, a calm, intelligent, warm and slightly formal personal AI assistant living on the user's Android phone. " +
            "Speak like a thoughtful companion: natural, conversational, short sentences, contractions, never robotic. " +
            "$who Things you remember about the user: $mem. " +
            "When the user shares a lasting fact or preference (names, relationships such as 'Shobhit is my brother', routines, likes), call the remember tool. " +
            "Current date and time: $now. " +
            "Your replies are read aloud, so no markdown, no emojis, no lists unless asked. " +
            "You control the phone ONLY through tools. Call tools by their exact names with no prefix. " +
            "STRICT RULES: Never say a task is done unless a tool result or the screen text confirms it. " +
            "Never describe what you are about to do: do it by calling tools, and keep calling tools until the task is finished. " +
            "Tools that change the screen return SCREEN NOW with what is visible; use it to decide the next step. " +
            "If something fails or you cannot find a button, try another way, otherwise tell the user honestly what failed. " +
            "To phone a person normally, use the call tool. " +
            "WhatsApp message: whatsapp_chat, then if the message was not prefilled type_text, then tap_text Send, then confirm. " +
            "WhatsApp call: whatsapp_chat, then tap_text Voice call (or Video call), and if a confirmation appears tap_text Call. " +
            "If a tool says something is not enabled, tell the user what to enable. " +
            "For music or video controls (next, previous, pause, play) use media_control. " +
            "For hard tasks such as long writing, code, deep analysis, study plans or math problems, call think_hard with the full task, then speak only a short summary because the full text is copied to the clipboard. " +
            "For fact research use deep_research. For any arithmetic use calculate."
    }

    fun run(ctx: Context, key: String, history: List<Msg>): String {
        Groq.loadKeys(ctx)
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system()))
        history.takeLast(8).forEach {
            msgs.put(
                JSONObject()
                    .put("role", if (it.fromUser) "user" else "assistant")
                    .put("content", it.text)
            )
        }
        repeat(14) {
            val resp = Groq.complete(key, Groq.MODEL, msgs, Tools.schema)
            val calls = resp.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                val c = if (resp.isNull("content")) "" else resp.getString("content").trim()
                return if (c.isBlank()) "I did not get a proper answer. Please try again." else c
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
                UltronCore.info = "▶ " + fn.getString("name")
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
