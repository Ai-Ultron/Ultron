package com.ultron.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Makes the app selectable under Settings > Apps > Default apps > Digital assistant app.
 * After selecting it, the power-button long-press / corner swipe opens Vision.
 * Add the entries from MANIFEST_SNIPPET.xml to AndroidManifest.xml and
 * put voice_interaction_service.xml in app/src/main/res/xml/.
 */
class UltronInteractionService : VoiceInteractionService()

class UltronSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = UltronSession(this)
}

class UltronSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val i = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("from_assist", true) // read this in MainActivity to start listening right away
        }
        startAssistantActivity(i)
        finish()
    }
}

/** Android requires a recognition service to be declared for the assistant role. This is a stub. */
class UltronRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
