package com.ultron.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

object Speaker {
    private var tts: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setPitch(0.6f)        // deep, robotic Ultron-style voice
                tts?.setSpeechRate(1.05f)
                ready.complete(true)
            } else ready.complete(false)
        }
    }

    suspend fun say(ctx: Context, text: String) {
        init(ctx)
        if (!ready.await()) return
        val clean = text.replace(Regex("[*#`_]"), "").take(3500)
        val t = tts ?: return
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
