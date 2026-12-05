package com.ultron.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

/** Offline always-on wake word using Vosk with a tiny restricted grammar. */
class WakeWord(private val ctx: Context, phrase: String, private val onWake: () -> Unit) {
    companion object {
        @Volatile private var vocab: Set<String>? = null

        /** true = every word is in the offline dictionary, false = some word is missing, null = could not check. */
        fun inVocabulary(ctx: Context, phrase: String): Boolean? {
            return try {
                var v = vocab
                if (v == null) {
                    v = ctx.applicationContext.assets.open("model/graph/words.txt").bufferedReader().useLines { lines ->
                        lines.map { it.substringBefore(' ') }.toHashSet()
                    }
                    vocab = v
                }
                val words = phrase.lowercase().split(" ").filter { it.isNotBlank() }
                words.isNotEmpty() && words.all { it in v!! }
            } catch (e: Exception) {
                null
            }
        }
    }

    private val trigger = phrase.trim().lowercase()
    private val grammar = JSONArray().put(trigger).put("[unk]").toString()

    private var model: Model? = null
    private var speech: SpeechService? = null
    @Volatile private var stopped = true
    @Volatile private var triggered = false

    fun start() {
        stopped = false
        triggered = false
        Thread {
            try {
                ensureModel()
                startSpeech()
            } catch (e: Throwable) {
                UltronCore.info = "Wake word error: ${e.message}"
            }
        }.start()
    }

    @Synchronized
    fun stop() {
        stopped = true
        speech?.let { runCatching { it.stop() }; runCatching { it.shutdown() } }
        speech = null
    }

    @Synchronized
    private fun ensureModel() {
        if (model != null) return
        val dir = File(ctx.filesDir, "vosk-model")
        val done = File(dir, ".done")
        if (!done.exists()) {
            UltronCore.info = "Preparing wake-word model…"
            dir.deleteRecursively()
            copyAssets("model", dir)
            done.writeText("ok")
            UltronCore.info = ""
        }
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        model = Model(dir.absolutePath)
    }

    private fun copyAssets(src: String, dst: File) {
        val list = ctx.assets.list(src)
        if (list == null || list.isEmpty()) {
            dst.parentFile?.mkdirs()
            ctx.assets.open(src).use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        } else {
            dst.mkdirs()
            list.forEach { copyAssets("$src/$it", File(dst, it)) }
        }
    }

    @Synchronized
    private fun startSpeech() {
        if (stopped) return
        val rec = Recognizer(model, 16000.0f, grammar)
        val s = SpeechService(rec, 16000.0f)
        s.startListening(listener)
        speech = s
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) = heard(hypothesis)
        override fun onResult(hypothesis: String?) = heard(hypothesis)
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) { UltronCore.info = "Wake word error: ${exception?.message}" }
        override fun onTimeout() {}
    }

    private fun heard(h: String?) {
        if (h == null || triggered) return
        val j = JSONObject(h)
        val s = (j.optString("partial") + " " + j.optString("text")).lowercase()
        if (trigger.isNotEmpty() && s.contains(trigger)) {
            triggered = true
            onWake()
        }
    }
}
