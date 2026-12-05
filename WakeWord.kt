package com.ultron.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.File
import kotlin.math.sqrt

/** Shared, lazily loaded Vosk models (speech model for the wake word, speaker model for voice match). */
object VoiceModels {
    private var model: Model? = null
    private var spk: SpeakerModel? = null
    private var spkTried = false

    @Synchronized
    fun model(ctx: Context): Model {
        model?.let { return it }
        val app = ctx.applicationContext
        val dir = File(app.filesDir, "vosk-model")
        val done = File(dir, ".done")
        if (!done.exists()) {
            UltronCore.info = "Preparing wake-word model…"
            dir.deleteRecursively()
            copyAssets(app, "model", dir)
            done.writeText("ok")
            UltronCore.info = ""
        }
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        val m = Model(dir.absolutePath)
        model = m
        return m
    }

    /** Null if the speaker model was not bundled or could not be loaded. */
    @Synchronized
    fun speaker(ctx: Context): SpeakerModel? {
        if (spk != null || spkTried) return spk
        spkTried = true
        try {
            val app = ctx.applicationContext
            val bundled = app.assets.list("spk-model")?.isNotEmpty() == true
            if (!bundled) return null
            val dir = File(app.filesDir, "vosk-spk")
            val done = File(dir, ".done")
            if (!done.exists()) {
                dir.deleteRecursively()
                copyAssets(app, "spk-model", dir)
                done.writeText("ok")
            }
            spk = SpeakerModel(dir.absolutePath)
        } catch (e: Throwable) {
            UltronCore.info = "Voice model error: ${e.message}"
        }
        return spk
    }

    private fun copyAssets(ctx: Context, src: String, dst: File) {
        val list = ctx.assets.list(src)
        if (list == null || list.isEmpty()) {
            dst.parentFile?.mkdirs()
            ctx.assets.open(src).use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        } else {
            dst.mkdirs()
            list.forEach { copyAssets(ctx, "$src/$it", File(dst, it)) }
        }
    }

    /** Frees a Vosk native object (method name differs between library versions). */
    fun free(o: Any?) {
        if (o == null) return
        for (n in listOf("close", "delete")) {
            val ok = runCatching { o.javaClass.getMethod(n).invoke(o) }.isSuccess
            if (ok) return
        }
    }
}

/** Your saved voice fingerprint plus the listening preferences. Stored only on this phone. */
object VoicePrint {
    private const val PREFS = "vision_voice"
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnrolled(ctx: Context) = p(ctx).contains("vec")
    fun lockOn(ctx: Context) = p(ctx).getBoolean("lock", false)
    fun setLock(ctx: Context, on: Boolean) { p(ctx).edit().putBoolean("lock", on).apply() }
    fun threshold(ctx: Context): Float = p(ctx).getFloat("thr", 0.5f)
    fun setThreshold(ctx: Context, v: Float) { p(ctx).edit().putFloat("thr", v).apply() }
    fun screenOffListening(ctx: Context) = p(ctx).getBoolean("screen_off", false)
    fun setScreenOffListening(ctx: Context, on: Boolean) { p(ctx).edit().putBoolean("screen_off", on).apply() }
    fun clear(ctx: Context) { p(ctx).edit().remove("vec").putBoolean("lock", false).apply() }

    private fun saved(ctx: Context): FloatArray? {
        val s = p(ctx).getString("vec", null) ?: return null
        return runCatching {
            val a = JSONArray(s)
            FloatArray(a.length()) { a.getDouble(it).toFloat() }
        }.getOrNull()
    }

    fun distance(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 1f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i]
            na += a[i].toDouble() * a[i]
            nb += b[i].toDouble() * b[i]
        }
        if (na == 0.0 || nb == 0.0) return 1f
        return (1.0 - dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    /** Voice vector of raw 16 kHz mono 16-bit PCM, or null if there was too little speech. */
    fun vectorOf(ctx: Context, pcm: ByteArray, len: Int): FloatArray? {
        val spk = VoiceModels.speaker(ctx) ?: return null
        val model = VoiceModels.model(ctx)
        val rec = Recognizer(model, 16000.0f, spk)
        var result: FloatArray? = null
        try {
            var off = 0
            while (off < len) {
                val n = minOf(4000, len - off)
                rec.acceptWaveForm(pcm.copyOfRange(off, off + n), n)
                off += n
            }
            val j = JSONObject(rec.getFinalResult())
            val arr = j.optJSONArray("spk")
            if (arr != null && j.optInt("spk_frames") >= 30) {
                result = FloatArray(arr.length()) { arr.getDouble(it).toFloat() }
            }
        } finally {
            VoiceModels.free(rec)
        }
        return result
    }

    /** Records [seconds] of speech and saves the voice fingerprint. Returns a message for the user. */
    fun enroll(ctx: Context, seconds: Int = 8): String {
        if (VoiceModels.speaker(ctx) == null) return "Voice model is missing from this build, so voice lock is unavailable."
        val pcm = recordPcm(seconds * 1000) ?: return "Could not use the microphone. Check the microphone permission."
        val v = vectorOf(ctx, pcm, pcm.size) ?: return "I could not hear enough speech. Speak louder and try again."
        p(ctx).edit()
            .putString("vec", JSONArray(v.map { it.toDouble() }).toString())
            .putBoolean("lock", true)
            .apply()
        return "Voice saved. Voice lock is ON."
    }

    /** true = accept. When the lock is off, not enrolled or the model is missing, everyone is accepted. */
    fun verify(ctx: Context, pcm: ByteArray, len: Int): Boolean {
        if (!lockOn(ctx)) return true
        val mine = saved(ctx) ?: return true
        if (VoiceModels.speaker(ctx) == null) return true
        val v = vectorOf(ctx, pcm, len)
        if (v == null) {
            UltronCore.info = "Voice check: not enough speech heard."
            return false
        }
        val d = distance(mine, v)
        val limit = threshold(ctx)
        UltronCore.info = "Voice distance %.2f (limit %.2f)".format(d, limit)
        return d <= limit
    }

    @SuppressLint("MissingPermission")
    private fun recordPcm(ms: Int): ByteArray? {
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8000)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return null
        }
        val total = rate * 2 * ms / 1000
        val out = ByteArray(total)
        var got = 0
        try {
            rec.startRecording()
            while (got < total) {
                val n = rec.read(out, got, minOf(3200, total - got))
                if (n <= 0) break
                got += n
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        return if (got < total / 2) null else out.copyOf(got)
    }
}

/**
 * Offline wake word using Vosk with a tiny restricted grammar.
 * Battery: the speech decoder only runs while there is sound, and the service stops
 * this class when the screen is off (unless you allow it) or the battery is low.
 * Voice match: if voice lock is on, the wake phrase only counts when the voice matches yours.
 */
class WakeWord(private val ctx: Context, phrase: String, private val onWake: () -> Unit) {
    companion object {
        private const val RING_BYTES = 16000 * 2 * 3   // last 3 seconds
        private const val PREROLL_BYTES = 16000 * 2 * 6 / 10   // 0.6 s fed when sound starts
        private const val HANGOVER_MS = 1500L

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

    @Volatile private var stopped = true
    @Volatile private var triggered = false
    @Volatile private var gen = 0
    private var thread: Thread? = null

    // last 3 seconds of audio, used for the voice check
    private val ring = ByteArray(RING_BYTES)
    private var ringPos = 0
    private var ringFilled = 0

    @Synchronized
    fun start() {
        if (!stopped && thread?.isAlive == true) return
        stopped = false
        triggered = false
        val g = ++gen
        thread = Thread { loop(g) }.also { it.start() }
    }

    @Synchronized
    fun stop() {
        stopped = true
        gen++
    }

    @SuppressLint("MissingPermission")
    private fun loop(g: Int) {
        var rec: AudioRecord? = null
        var recog: Recognizer? = null
        try {
            val model = VoiceModels.model(ctx)
            recog = Recognizer(model, 16000.0f, grammar)
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 12800)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                UltronCore.info = "Microphone unavailable for wake word."
                return
            }
            ringPos = 0
            ringFilled = 0
            rec.startRecording()

            val chunk = ByteArray(3200)   // 100 ms
            var floor = 100.0
            var lastLoud = 0L
            var active = false
            while (!stopped && g == gen) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n < 0) break
                if (n == 0) continue
                ringWrite(chunk, n)

                val e = rms(chunk, n)
                val now = System.currentTimeMillis()
                if (e > maxOf(150.0, floor * 3.0)) lastLoud = now else floor = floor * 0.98 + e * 0.02

                if (now - lastLoud >= HANGOVER_MS) {
                    active = false      // silence: skip the decoder to save battery
                    continue
                }
                val bytes: ByteArray
                if (!active) {
                    active = true
                    bytes = lastBytes(PREROLL_BYTES + n)   // sound just started: include a little lead-in
                } else {
                    bytes = if (n == chunk.size) chunk else chunk.copyOf(n)
                }
                val isFinal = recog.acceptWaveForm(bytes, bytes.size)
                val json = if (isFinal) recog.getResult() else recog.getPartialResult()
                handle(json, isFinal)
            }
        } catch (e: Throwable) {
            UltronCore.info = "Wake word error: ${e.message}"
        } finally {
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
            VoiceModels.free(recog)
        }
    }

    private fun handle(h: String?, isFinal: Boolean) {
        if (h == null || triggered) return
        val j = JSONObject(h)
        val text = j.optString("text").lowercase()
        val partial = j.optString("partial").lowercase()
        val locked = VoicePrint.lockOn(ctx) && VoicePrint.isEnrolled(ctx)
        // With voice lock we wait for the final result so the voice check hears the whole phrase.
        val hit = if (locked) (isFinal && text.contains(trigger))
        else ((isFinal && text.contains(trigger)) || partial.contains(trigger))
        if (trigger.isEmpty() || !hit) return
        if (locked) {
            val pcm = lastBytes(RING_BYTES)
            if (!VoicePrint.verify(ctx, pcm, pcm.size)) return
        }
        triggered = true
        onWake()
    }

    private fun ringWrite(b: ByteArray, n: Int) {
        var off = 0
        while (off < n) {
            val k = minOf(n - off, ring.size - ringPos)
            System.arraycopy(b, off, ring, ringPos, k)
            ringPos = (ringPos + k) % ring.size
            off += k
        }
        ringFilled = minOf(ring.size, ringFilled + n)
    }

    private fun lastBytes(want: Int): ByteArray {
        val len = minOf(want, ringFilled)
        val out = ByteArray(len)
        var start = (ringPos - len + ring.size) % ring.size
        var off = 0
        while (off < len) {
            val k = minOf(len - off, ring.size - start)
            System.arraycopy(ring, start, out, off, k)
            start = (start + k) % ring.size
            off += k
        }
        return out
    }

    private fun rms(b: ByteArray, n: Int): Double {
        val count = n / 2
        if (count == 0) return 0.0
        var sum = 0.0
        var i = 0
        while (i + 1 < n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toInt()
            sum += s.toDouble() * s
            i += 2
        }
        return sqrt(sum / count)
    }
}
