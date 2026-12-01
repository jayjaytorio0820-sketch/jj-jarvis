package com.jj.jarvis

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Shared activity log shown in the app. */
object JarvisLog {
    private val items = ArrayDeque<String>()
    private val main = Handler(Looper.getMainLooper())
    var listener: (() -> Unit)? = null

    fun add(line: String) {
        synchronized(this) {
            items.addFirst(line)
            while (items.size > 60) items.removeLast()
        }
        main.post { listener?.invoke() }
    }

    fun text(): String = synchronized(this) { items.joinToString("\n") }
}

/** Starts activities from anywhere (service, accessibility, or the app). */
object Launcher {
    fun start(ctx: Context, intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val host: Context = JarvisAccessibility.instance ?: ctx
        return try {
            host.startActivity(intent)
            true
        } catch (e: Exception) {
            JarvisLog.add("Couldn't open: ${e.javaClass.simpleName}")
            false
        }
    }
}

/** Text-to-speech wrapper. Tells the caller when JARVIS is talking so the mic can pause. */
class Speaker(ctx: Context, private val onSpeaking: (Boolean) -> Unit = {}) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    private var ready = false
    private val pending = mutableListOf<String>()

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            JarvisLog.add("Voice output unavailable (no TTS engine).")
            return
        }
        tts.setLanguage(Locale.US)
        tts.setSpeechRate(1.0f)
        tts.setPitch(0.9f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { onSpeaking(true) }
            override fun onDone(utteranceId: String?) { onSpeaking(false) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onSpeaking(false) }
        })
        ready = true
        pending.forEach { speakNow(it) }
        pending.clear()
    }

    fun say(text: String) {
        JarvisLog.add("JARVIS: $text")
        if (ready) speakNow(text) else pending.add(text)
    }

    private fun speakNow(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j" + System.nanoTime())
    }

    fun shutdown() {
        try { tts.stop(); tts.shutdown() } catch (_: Exception) {}
    }
}
