package com.ultron.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Tools {
    private const val NO_A11Y =
        "Screen control is not enabled. Tell the user to enable Vision under Settings > Accessibility."

    private fun fn(name: String, desc: String, vararg p: Triple<String, String, String>): JSONObject {
        val props = JSONObject()
        val req = JSONArray()
        p.forEach { (n, t, d) ->
            props.put(n, JSONObject().put("type", t).put("description", d))
            req.put(n)
        }
        return JSONObject().put("type", "function").put(
            "function", JSONObject().put("name", name).put("description", desc)
                .put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", req))
        )
    }

    val schema: JSONArray = JSONArray().apply {
        put(fn("open_app", "Open an installed app by name", Triple("name", "string", "App name, e.g. WhatsApp")))
        put(fn("call", "Phone call a contact or number", Triple("contact_or_number", "string", "Contact name or phone number")))
        put(fn("send_sms", "Send a text message (SMS)", Triple("contact_or_number", "string", "Contact name or number"), Triple("message", "string", "Message text")))
        put(fn("whatsapp_chat", "Open a WhatsApp chat with a contact. Afterwards use type_text and tap_text to send a message, or tap_text to start a call.", Triple("contact_or_number", "string", "Contact name as saved in phone, or number with country code"), Triple("message", "string", "Message to prefill, or empty string")))
        put(fn("set_alarm", "Set an alarm", Triple("hour", "integer", "Hour 0-23"), Triple("minute", "integer", "Minute 0-59"), Triple("label", "string", "Alarm label")))
        put(fn("set_timer", "Start a countdown timer", Triple("seconds", "integer", "Duration in seconds"), Triple("label", "string", "Timer label")))
        put(fn("web_search", "Search the web for current facts, news or any question needing fresh information", Triple("query", "string", "What to search")))
        put(fn("weather", "Current weather and today's forecast for a city", Triple("city", "string", "City name")))
        put(fn("open_url", "Open a web address in the browser", Triple("url", "string", "Full URL")))
        put(fn("play_youtube", "Search YouTube for a video or song", Triple("query", "string", "Search text")))
        put(fn("navigate", "Open maps for a place or directions", Triple("place", "string", "Place or address")))
        put(fn("flashlight", "Turn the flashlight on or off", Triple("on", "boolean", "true for on")))
        put(fn("set_volume", "Set media volume", Triple("percent", "integer", "0-100")))
        put(fn("remember", "Save a lasting fact about the user so you remember it in future conversations", Triple("fact", "string", "Short fact, e.g. Shobhit is the user's brother")))
        put(fn("get_time", "Get the current date and time"))
        put(fn("wait", "Wait a few seconds, e.g. for an app to open", Triple("seconds", "integer", "1-6")))
        put(fn("press_button", "Press a system button", Triple("button", "string", "home, back, recents, notifications or quick_settings")))
        put(fn("read_screen", "Read the text currently visible on the phone screen"))
        put(fn("tap_text", "Tap a button or item on screen that shows this text", Triple("text", "string", "Visible text or label")))
        put(fn("type_text", "Type text into the focused input field", Triple("text", "string", "Text to type")))
        put(fn("scroll", "Scroll the current screen", Triple("direction", "string", "down or up")))
    }

    fun run(ctx: Context, name: String, a: JSONObject): String = when (name) {
        "open_app" -> withScreen(openApp(ctx, a.optString("name")), 2500L)
        "call" -> call(ctx, a.optString("contact_or_number"))
        "send_sms" -> sms(ctx, a.optString("contact_or_number"), a.optString("message"))
        "whatsapp_chat" -> whatsappChat(ctx, a.optString("contact_or_number"), a.optString("message"))
        "set_alarm" -> launch(
            ctx, Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour"))
                .putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute"))
                .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Vision"))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        "set_timer" -> launch(
            ctx, Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, a.optInt("seconds", 60))
                .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Vision"))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        "web_search" -> webSearch(a.optString("query"))
        "weather" -> weather(a.optString("city"))
        "open_url" -> withScreen(launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(a.optString("url")))), 2500L)
        "play_youtube" -> withScreen(launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Http.enc(a.optString("query"))}"))), 2500L)
        "navigate" -> withScreen(launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Http.enc(a.optString("place"))}"))), 2500L)
        "flashlight" -> flashlight(ctx, a.optBoolean("on", true))
        "set_volume" -> {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, max * a.optInt("percent", 50).coerceIn(0, 100) / 100, AudioManager.FLAG_SHOW_UI)
            "Volume set."
        }
        "remember" -> { UltronCore.addFact(a.optString("fact")); "Remembered." }
        "get_time" -> SimpleDateFormat("EEEE d MMMM yyyy HH:mm", Locale.getDefault()).format(Date())
        "wait" -> { Thread.sleep(a.optInt("seconds", 2).coerceIn(1, 6) * 1000L); "Waited." }
        "press_button" -> withScreen(UltronAccessibility.instance?.pressButton(a.optString("button")) ?: NO_A11Y, 1200L)
        "read_screen" -> UltronAccessibility.instance?.readScreen() ?: NO_A11Y
        "tap_text" -> withScreen(UltronAccessibility.instance?.tapText(a.optString("text")) ?: NO_A11Y, 1500L)
        "type_text" -> withScreen(UltronAccessibility.instance?.typeText(a.optString("text")) ?: NO_A11Y, 1200L)
        "scroll" -> withScreen(UltronAccessibility.instance?.scroll(a.optString("direction") != "up") ?: NO_A11Y, 1000L)
        else -> "Unknown tool: $name"
    }


    private fun withScreen(result: String, delayMs: Long): String {
        Thread.sleep(delayMs)
        val s = UltronAccessibility.instance?.readScreen(1200) ?: return result
        return "$result\nSCREEN NOW:\n$s"
    }

    private fun whatsappChat(ctx: Context, who: String, msg: String): String {
        val isNumber = who.count { it.isDigit() } >= 5
        if (!isNumber) {
            if (!has(ctx, Manifest.permission.READ_CONTACTS)) return "Contacts permission not granted."
            ctx.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, arrayOf("_id"),
                "mimetype=? AND display_name LIKE ?",
                arrayOf("vnd.android.cursor.item/vnd.com.whatsapp.profile", "%$who%"), null
            )?.use {
                if (it.moveToFirst()) {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.contacts/data/${it.getLong(0)}"))
                        .setPackage("com.whatsapp")
                    launch(ctx, i)
                    return withScreen("WhatsApp chat with $who opened. Message NOT prefilled: use type_text then tap_text Send.", 3000)
                }
            }
        }
        val num = findNumber(ctx, who)?.filter { it.isDigit() }
            ?: return "No WhatsApp contact or number found for \"$who\"."
        launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=${Http.enc(msg)}")))
        return withScreen("WhatsApp chat opened by number $num. Message prefilled: tap_text Send to send it.", 3000)
    }

    private fun launch(ctx: Context, i: Intent): String {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "Done."
    }

    private fun has(ctx: Context, perm: String) =
        ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context, name: String): String {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
        val m = apps.firstOrNull { it.loadLabel(pm).toString().equals(name, true) }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(name, true) }
            ?: return "No installed app matches \"$name\"."
        val li = pm.getLaunchIntentForPackage(m.activityInfo.packageName) ?: return "Cannot launch that app."
        launch(ctx, li)
        return "Opened ${m.loadLabel(pm)}."
    }

    private fun findNumber(ctx: Context, q: String): String? {
        if (q.count { it.isDigit() } >= 5) return q.filter { it.isDigit() || it == '+' }
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return null
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$q%"), null
        )?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun call(ctx: Context, who: String): String {
        val num = findNumber(ctx, who) ?: return "No contact or number found for \"$who\" (is contacts permission granted?)."
        val action = if (has(ctx, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return launch(ctx, Intent(action, Uri.parse("tel:$num")))
    }

    @Suppress("DEPRECATION")
    private fun sms(ctx: Context, who: String, msg: String): String {
        if (!has(ctx, Manifest.permission.SEND_SMS)) return "SMS permission not granted."
        val num = findNumber(ctx, who) ?: return "No contact or number found for \"$who\"."
        val sm = SmsManager.getDefault()
        sm.sendMultipartTextMessage(num, null, sm.divideMessage(msg), null, null)
        return "Message sent to $num."
    }

    private fun flashlight(ctx: Context, on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "No flashlight found."
        cm.setTorchMode(id, on)
        return if (on) "Flashlight on." else "Flashlight off."
    }

    private fun weather(city: String): String {
        val g = JSONObject(Http.get("https://geocoding-api.open-meteo.com/v1/search?name=${Http.enc(city)}&count=1"))
        val r = g.optJSONArray("results") ?: return "City not found."
        val c = r.getJSONObject(0)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${c.getDouble("latitude")}&longitude=${c.getDouble("longitude")}" +
            "&current=temperature_2m,wind_speed_10m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
        return "${c.optString("name")} (WMO weather_code explained): " + Http.get(url).take(700)
    }

    private fun webSearch(q: String): String {
        runCatching {
            val m = JSONArray().put(
                JSONObject().put("role", "user")
                    .put("content", "Search the web and answer briefly with current, factual information: $q")
            )
            val r = Groq.complete(UltronCore.apiKey, "groq/compound-mini", m)
            if (!r.isNull("content")) return r.getString("content")
        }
        return wiki(q)
    }

    private fun wiki(q: String): String {
        val s = JSONObject(Http.get("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=${Http.enc(q)}&format=json&srlimit=1"))
            .getJSONObject("query").getJSONArray("search")
        if (s.length() == 0) return "No results found."
        val title = s.getJSONObject(0).getString("title")
        val sum = JSONObject(Http.get("https://en.wikipedia.org/api/rest_v1/page/summary/${Http.enc(title)}")).optString("extract")
        return "$title: $sum"
    }
}
