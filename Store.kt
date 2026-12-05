package com.ultron.assistant

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class Profile(
    val username: String = "",
    val callMe: String = "",
    val wakeWord: String = "vision",
    val voiceName: String = "",
    val rate: Float = 1.0f,
    val pitch: Float = 0.95f
) {
    fun toJson(): JSONObject = JSONObject()
        .put("u", username).put("c", callMe).put("w", wakeWord)
        .put("v", voiceName).put("r", rate.toDouble()).put("p", pitch.toDouble())

    companion object {
        fun fromJson(j: JSONObject) = Profile(
            j.optString("u"), j.optString("c"),
            j.optString("w", "vision").ifBlank { "vision" },
            j.optString("v"), j.optDouble("r", 1.0).toFloat(), j.optDouble("p", 0.95).toFloat()
        )
    }
}

/** On-device accounts (no server). Passwords are salted + hashed with PBKDF2. */
object Auth {
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("vision_auth", Context.MODE_PRIVATE)

    private fun hash(pass: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pass.toCharArray(), salt, 20000, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun currentUser(ctx: Context): String? = prefs(ctx).getString("current", null)

    fun signUp(ctx: Context, userRaw: String, pass: String): String? {
        val user = userRaw.trim().lowercase()
        if (!Regex("[a-z0-9_]{3,20}").matches(user)) return "Username: 3-20 letters, numbers or _"
        if (pass.length < 4) return "Password must be at least 4 characters"
        val accounts = JSONObject(prefs(ctx).getString("accounts", "{}") ?: "{}")
        if (accounts.has(user)) return "That username is already taken"
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        accounts.put(
            user,
            JSONObject().put("s", Base64.encodeToString(salt, Base64.NO_WRAP)).put("h", hash(pass, salt))
        )
        prefs(ctx).edit().putString("accounts", accounts.toString()).putString("current", user).apply()
        return null
    }

    fun signIn(ctx: Context, userRaw: String, pass: String): String? {
        val user = userRaw.trim().lowercase()
        val accounts = JSONObject(prefs(ctx).getString("accounts", "{}") ?: "{}")
        val a = accounts.optJSONObject(user) ?: return "No account with that username"
        val salt = Base64.decode(a.getString("s"), Base64.NO_WRAP)
        if (hash(pass, salt) != a.getString("h")) return "Wrong password"
        prefs(ctx).edit().putString("current", user).apply()
        return null
    }

    fun signOut(ctx: Context) {
        prefs(ctx).edit().remove("current").apply()
    }
}
