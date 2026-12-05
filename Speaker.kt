package com.ultron.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

object Speaker {
    data class VoiceOption(val name: String, val label: String)

    private var tts: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready.complete(status == TextToSpeech.SUCCESS)
        }
    }

    /** Installed English voices, best quality first (UK, then US). */
    private fun ranked(t: TextToSpeech): List<Voice> = runCatching {
        (t.voices ?: emptySet<Voice>())
            .filter {
                it.locale.language == "en" &&
                    !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            .sortedWith(
                compareByDescending<Voice> { it.quality }
                    .thenByDescending { it.locale.country == "GB" }
                    .thenByDescending { it.locale.country == "US" }
            )
    }.getOrDefault(emptyList())

    private fun label(v: Voice): String {
        val q = when {
            v.quality >= 500 -> "very high"
            v.quality >= 400 -> "high"
            v.quality >= 300 -> "normal"
            else -> "basic"
        }
        val net = if (v.isNetworkConnectionRequired) "online" else "offline"
        return "${v.locale.displayName} · $q · $net · ${v.name}"
    }

    suspend fun listVoices(ctx: Context): List<VoiceOption> {
        init(ctx)
        if (!ready.await()) return emptyList()
        val t = tts ?: return emptyList()
        return ranked(t).map { VoiceOption(it.name, label(it)) }
    }

    suspend fun say(ctx: Context, text: String, p: Profile = UltronCore.profile) {
        init(ctx)
        if (!ready.await()) return
        val t = tts ?: return
        t.setSpeechRate(p.rate)
        t.setPitch(p.pitch)
        val list = ranked(t)
        val v = list.firstOrNull { it.name == p.voiceName } ?: list.firstOrNull()
        if (v != null) {
            runCatching { t.voice = v }
        } else {
            t.language = Locale.UK
        }
        val clean = text
            .replace(Regex("https?://\\S+"), "link")
            .replace(Regex("[*#`_]"), "")
            .take(3500)
        suspendCancellableCoroutine<Unit> { cont ->
            val id = UUID.randomUUID().toString()
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
            })
            t.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
            cont.invokeOnCancellation { t.stop() }
        }
    }

    fun stop() { tts?.stop() }
}
