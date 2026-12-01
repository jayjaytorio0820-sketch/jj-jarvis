package com.jj.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/**
 * Always-on listener. Uses the offline Vosk model to hear "Hey Jarvis",
 * then runs the command that follows (same breath or within 8 seconds).
 */
class JarvisService : Service(), RecognitionListener {

    companion object {
        @Volatile var running = false
        @Volatile var instance: JarvisService? = null
        const val ACTION_STOP = "com.jj.jarvis.STOP"
        private const val CHANNEL = "jarvis"
        private const val NOTIF_ID = 7
        private val WAKE = Regex("\\b(jarvis|jervis|jarvi|garvis|javis|jarvis's)\\b")
        private const val IDLE_TEXT = "Listening for \"Hey Jarvis\""
    }

    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var speech: SpeechService? = null
    private lateinit var speaker: Speaker
    private lateinit var processor: CommandProcessor
    private var wakeLock: PowerManager.WakeLock? = null
    private var tone: ToneGenerator? = null
    private var awaiting = false
    private var announced = false
    private var beeped = false

    private val commandTimeout = Runnable {
        if (awaiting) {
            awaiting = false
            JarvisLog.add("…no command heard.")
            updateNotif(IDLE_TEXT)
        }
    }

    // Safety net: never leave the mic paused if the TTS engine forgets to say it finished.
    private val unpause = Runnable { speech?.setPause(false) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        instance = this
        createChannel()
        startFg("Starting up…")

        speaker = Speaker(this) { speaking ->
            main.post {
                speech?.setPause(speaking)
                main.removeCallbacks(unpause)
                if (speaking) main.postDelayed(unpause, 8000)
            }
        }
        processor = CommandProcessor(
            this,
            { speaker.say(it) },
            { Launcher.start(this, it) },
            { main.postDelayed({ stopSelf() }, 2500) }
        )
        try { tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80) } catch (_: Exception) {}

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen").apply {
            setReferenceCounted(false)
            acquire()
        }

        JarvisLog.add("Loading offline voice model… (first time takes a moment)")
        StorageService.unpack(this, "model-en-us", "model",
            { m: Model ->
                model = m
                startListening()
            },
            { e: java.io.IOException ->
                JarvisLog.add("Voice model failed: ${e.message}")
                updateNotif("Voice model failed to load")
            })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startListening() {
        val m = model ?: return
        try {
            val strict = SkillStore.strict(this)
            val rec = if (strict) Recognizer(m, 16000.0f, Vocabulary.grammar(this)) else Recognizer(m, 16000.0f)
            speech = SpeechService(rec, 16000.0f).also { it.startListening(this) }
            JarvisLog.add(
                if (strict) "Online (Strict mode: ${Vocabulary.count(this)} known words). Say \"Hey Jarvis\"."
                else "Online (Free mode). Say \"Hey Jarvis\"."
            )
            updateNotif(IDLE_TEXT)
            if (!announced) { announced = true; speaker.say("JARVIS online.") }
        } catch (e: Exception) {
            JarvisLog.add("Microphone error: ${e.message}")
            updateNotif("Microphone unavailable")
        }
    }

    /** Rebuilds the listener, e.g. after switching Strict mode or learning new words. */
    fun reload() {
        main.post { if (model != null) restartListening() }
    }

    private fun restartListening() {
        try { speech?.stop(); speech?.shutdown() } catch (_: Exception) {}
        speech = null
        main.postDelayed({ if (running) startListening() }, 1200)
    }

    private fun text(json: String?, key: String): String =
        try { JSONObject(json ?: "{}").optString(key, "").trim() } catch (_: Exception) { "" }

    private fun beep() {
        try { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 150) } catch (_: Exception) {}
    }

    override fun onPartialResult(hypothesis: String?) {
        val p = text(hypothesis, "partial")
        if (TrainingBus.capture != null) return
        if (!awaiting && !beeped && p.isNotBlank() && SkillStore.afterWake(this, p) != null) {
            beeped = true
            beep()
        }
    }

    override fun onResult(hypothesis: String?) = handleFinal(text(hypothesis, "text"))

    override fun onFinalResult(hypothesis: String?) = handleFinal(text(hypothesis, "text"))

    private fun handleFinal(t: String) {
        val alreadyBeeped = beeped
        beeped = false
        if (t.isBlank()) return

        // Teach mode: send what was heard to the Teach screen instead of running it.
        val capture = TrainingBus.capture
        if (capture != null) {
            if (TrainingBus.raw) {
                main.post { capture(t) }
                return
            }
            val heard = WAKE.replace(t, " ").replace(Regex("\\bhey\\b"), " ").replace(Regex("\\s+"), " ").trim()
            main.post { capture(heard.ifBlank { t }) }
            return
        }

        if (awaiting) {
            awaiting = false
            main.removeCallbacks(commandTimeout)
            run(t)
            return
        }
        val rest = SkillStore.afterWake(this, t)
        if (rest == null) {
            JarvisLog.add("Heard: \"$t\"")
            return
        }
        JarvisLog.add("Heard: \"$t\" → wake word ✓")
        if (rest.isNotBlank() && rest != "please") {
            run(rest)
        } else {
            awaiting = true
            if (!alreadyBeeped) beep()
            JarvisLog.add("Yes, sir? (listening)")
            updateNotif("Listening for your command…")
            main.postDelayed(commandTimeout, 8000)
        }
    }

    private fun run(cmd: String) {
        updateNotif("Working: $cmd")
        processor.handle(cmd)
        main.postDelayed({ if (!awaiting) updateNotif(IDLE_TEXT) }, 1500)
    }

    override fun onError(exception: Exception?) {
        JarvisLog.add("Listener error: ${exception?.message}. Restarting…")
        restartListening()
    }

    override fun onTimeout() {
        restartListening()
    }

    override fun onDestroy() {
        running = false
        instance = null
        main.removeCallbacksAndMessages(null)
        try { speech?.stop(); speech?.shutdown() } catch (_: Exception) {}
        speech = null
        try { model?.close() } catch (_: Exception) {}
        speaker.shutdown()
        try { tone?.release() } catch (_: Exception) {}
        try { wakeLock?.release() } catch (_: Exception) {}
        JarvisLog.add("JARVIS offline.")
        super.onDestroy()
    }

    // ---------- notification ----------

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "JARVIS", NotificationManager.IMPORTANCE_LOW))
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, JarvisService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle("JARVIS")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_jarvis), "Stop", stop).build())
            .build()
    }

    private fun startFg(text: String) {
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIF_ID, build(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, build(text))
        }
    }

    private fun updateNotif(text: String) {
        if (!running) return
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(text))
    }
}
