package com.ultron.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class UltronService : Service() {
    companion object {
        const val ACTION_LISTEN = "com.ultron.assistant.LISTEN"
        private const val CHANNEL = "ultron_listening"

        fun start(ctx: Context, listen: Boolean = false) {
            val i = Intent(ctx, UltronService::class.java)
            if (listen) i.action = ACTION_LISTEN
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, UltronService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wake: WakeWord
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var overlay: View? = null
    private var screenOn = true
    private var batteryLow = false

    /** Pauses the microphone when the screen turns off or the battery gets low, resumes after. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_BATTERY_LOW -> batteryLow = true
                Intent.ACTION_BATTERY_OKAY -> batteryLow = false
            }
            updateWake()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        UltronCore.init(this)
        Speaker.init(this)

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Vision listening", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Vision is online")
            .setContentText("Say “${UltronCore.profile.wakeWord}” to wake me")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(1, n)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ultron:wake")
        screenOn = pm.isInteractive
        addOverlay()

        wake = WakeWord(this, UltronCore.profile.wakeWord) { main.post { beginListening() } }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        UltronCore.wakeOn = true
        updateWake()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LISTEN) main.post { beginListening() }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        wake.stop()
        recognizer?.destroy()
        scope.cancel()
        Speaker.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        overlay?.let { runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } }
        UltronCore.wakeOn = false
        UltronCore.state = UState.IDLE
        super.onDestroy()
    }

    /** A 1px invisible overlay lets Ultron open apps from the background (needs "Display over other apps"). */
    private fun addOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        val v = View(this)
        val lp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, lp)
            overlay = v
        }
    }

    private fun wakeAllowed(): Boolean =
        !batteryLow && (screenOn || VoicePrint.screenOffListening(this))

    /** Starts or stops the wake-word microphone depending on screen, battery and your setting. */
    private fun updateWake() {
        if (!::wake.isInitialized || listening) return
        if (wakeAllowed()) startWake() else stopWake()
    }

    private fun startWake() {
        wakeLock?.let { if (!it.isHeld) it.acquire() }
        wake.start()
    }

    private fun stopWake() {
        wake.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    private fun beginListening() {
        if (listening) return
        listening = true
        wake.stop()
        Speaker.stop()
        UltronCore.state = UState.LISTENING
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_PROP_ACK, 150) }
        main.postDelayed({ startRecognizer() }, 400)
    }

    private fun startRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            UltronCore.info = "Speech recognition is not available on this phone."
            finishCycle()
            return
        }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) { finishCycle() }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) {
                    finishCycle()
                } else {
                    scope.launch {
                        UltronCore.handle(this@UltronService, text, true)
                        finishCycle()
                    }
                }
            }
        })
        recognizer = r
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        )
    }

    private fun finishCycle() {
        listening = false
        UltronCore.state = UState.IDLE
        recognizer?.destroy()
        recognizer = null
        updateWake()
    }
}
