package com.ultron.assistant

import android.content.Context
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

/** Offline always-on wake word using Vosk with a tiny restricted grammar. */
class WakeWord(private val ctx: Context, private val onWake: () -> Unit) {
    companion object {
        // "ultron" may be missing from the small model's dictionary, so sound-alikes are included.
        private const val GRAMMAR = "[\"ultron\", \"ultra on\", \"all tron\", \"[unk]\"]"
        private val TRIGGERS = listOf("ultron", "ultra on", "all tron")
    }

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
        val rec = Recognizer(model, 16000.0f, GRAMMAR)
        val s = SpeechService(rec, 16000.0f)
        s.startListening(listener)
        speech = s
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) = check(hypothesis)
        override fun onResult(hypothesis: String?) = check(hypothesis)
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) { UltronCore.info = "Wake word error: ${exception?.message}" }
        override fun onTimeout() {}
    }

    private fun check(h: String?) {
        if (h == null || triggered) return
        val j = JSONObject(h)
        val s = (j.optString("partial") + " " + j.optString("text")).lowercase()
        if (TRIGGERS.any { s.contains(it) }) {
            triggered = true
            onWake()
        }
    }
}
