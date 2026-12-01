package com.jj.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Turns spoken or typed English into device actions. Fully offline. */
class CommandProcessor(
    private val ctx: Context,
    private val speak: (String) -> Unit,
    private val launch: (Intent) -> Boolean,
    private val onStop: () -> Unit = {}
) {

    companion object {
        const val HELP = "Try: open YouTube. Set an alarm for 6 30 AM. Set a timer for 10 minutes. " +
            "Search YouTube for lofi music. Volume up. Brightness 50 percent. Flashlight on. " +
            "Go home. Go back. Lock the screen. Take a screenshot. Scroll down. Next song. " +
            "What time is it. Battery. Open Wi-Fi settings. Stop listening."

        private val UNITS = mapOf(
            "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
            "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11,
            "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
            "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
        )
        private val TENS = mapOf(
            "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
            "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
        )

        /** "six thirty five" -> "6 35", "one hundred" -> "100" */
        fun wordsToNumbers(s: String): String {
            val toks = s.split(" ").filter { it.isNotBlank() }
            val out = mutableListOf<String>()
            var i = 0
            fun unitAt(j: Int): Int? = toks.getOrNull(j)?.let { UNITS[it] }
            while (i < toks.size) {
                val w = toks[i]
                when {
                    TENS.containsKey(w) -> {
                        var n = TENS.getValue(w)
                        val u = unitAt(i + 1)
                        if (u != null && u in 1..9) { n += u; i++ }
                        out.add(n.toString())
                    }
                    UNITS.containsKey(w) -> {
                        var n = UNITS.getValue(w)
                        if (toks.getOrNull(i + 1) == "hundred") {
                            n *= 100; i++
                            if (toks.getOrNull(i + 1) == "and") i++
                            val t = toks.getOrNull(i + 1)?.let { TENS[it] }
                            if (t != null) {
                                n += t; i++
                                val u = unitAt(i + 1)
                                if (u != null && u in 1..9) { n += u; i++ }
                            } else {
                                val u = unitAt(i + 1)
                                if (u != null) { n += u; i++ }
                            }
                        }
                        out.add(n.toString())
                    }
                    else -> out.add(w)
                }
                i++
            }
            return out.joinToString(" ")
        }
    }

    fun handle(input: String): Boolean {
        val t = normalize(input)
        if (t.isBlank()) return false
        JarvisLog.add("You: $t")
        return try {
            val skill = SkillStore.match(ctx, t)
            if (skill != null) {
                JarvisLog.add("Skill: ${skill.name.ifBlank { skill.triggers.firstOrNull() ?: "custom" }}")
                runSteps(skill.steps)
                true
            } else route(t)
        } catch (e: Exception) {
            speak("Something went wrong with that command.")
            JarvisLog.add("Error: ${e.javaClass.simpleName} ${e.message ?: ""}")
            false
        }
    }

    private fun normalize(raw: String): String {
        var t = " " + raw.lowercase(Locale.US).replace(Regex("[^a-z0-9:%' ]"), " ") + " "
        t = t.replace(Regex("\\b(hey jarvis|jarvis|jervis|please|can you|could you|would you|for me|i want you to|i want to)\\b"), " ")
        t = t.replace(Regex("\\ba m\\b"), "am").replace(Regex("\\bp m\\b"), "pm")
        t = t.replace(Regex("\\bo'?\\s?clock\\b"), " ")
        t = t.replace(Regex("\\bwi fi\\b"), "wifi").replace(Regex("\\byou tube\\b"), "youtube")
        t = t.replace(Regex("\\bflash light\\b"), "flashlight").replace(Regex("\\bscreen shot\\b"), "screenshot")
        t = t.replace("%", " percent ")
        t = t.replace(Regex("\\s+"), " ").trim()
        return wordsToNumbers(t)
    }

    private fun has(t: String, vararg words: String): Boolean =
        words.any { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(t) }

    private fun route(t: String): Boolean = when {
        has(t, "stop listening", "go to sleep", "goodbye", "good bye", "shut down", "turn yourself off") -> {
            speak("Going offline. Goodbye, sir."); onStop(); true
        }
        has(t, "what can you do", "help", "commands") -> { speak(HELP); true }
        has(t, "thank you", "thanks") -> { speak("You're welcome, sir."); true }
        has(t, "who are you", "your name") -> { speak("I am JARVIS, your offline assistant."); true }
        t in setOf("hello", "hi", "are you there", "you there", "hey", "wake up") -> { speak("At your service, sir."); true }

        has(t, "alarm", "alarms") -> alarm(t)
        has(t, "timer") -> timer(t)
        has(t, "youtube") && has(t, "search", "play", "find", "look up", "watch") -> youtube(t)

        has(t, "what time", "the time", "time is it") -> {
            speak("It's " + SimpleDateFormat("h:mm a", Locale.US).format(Date()) + "."); true
        }
        has(t, "what day", "the date", "what date", "today's date") -> {
            speak("Today is " + SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date()) + "."); true
        }
        has(t, "battery") && !has(t, "settings") -> battery()
        has(t, "flashlight", "torch") -> torch(!has(t, "off"))
        has(t, "volume", "louder", "quieter", "mute", "unmute") -> volume(t)
        has(t, "brightness", "brighter", "dimmer") -> brightness(t)
        has(t, "next song", "next track", "skip song", "previous song", "previous track", "last song",
            "pause", "resume", "play music", "stop music", "pause music") -> media(t)

        has(t, "go home", "home screen") || t == "home" -> global(AccessibilityService.GLOBAL_ACTION_HOME, "Going home.")
        has(t, "go back") || t == "back" -> global(AccessibilityService.GLOBAL_ACTION_BACK, null)
        has(t, "recent apps", "recents", "multitask", "switch apps") -> global(AccessibilityService.GLOBAL_ACTION_RECENTS, null)
        has(t, "notifications", "notification panel") -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, null)
        has(t, "quick settings", "control center", "control panel") -> global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, null)
        has(t, "split screen") -> global(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, null)
        has(t, "lock") && has(t, "screen", "tablet", "device", "phone") ->
            if (Build.VERSION.SDK_INT >= 28) global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, null)
            else { speak("Locking needs a newer Android version."); false }
        has(t, "screenshot") ->
            if (Build.VERSION.SDK_INT >= 28) global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, null)
            else { speak("Screenshots need a newer Android version."); false }
        has(t, "scroll down") -> scroll(true)
        has(t, "scroll up") -> scroll(false)

        has(t, "settings") || has(t, "wifi", "bluetooth") -> settings(t)

        t in setOf("tell me more", "more", "continue", "go on", "keep going") || has(t, "tell me more") -> more()
        Regex("^(who|what|whats|what's|when|where|why|how|which|tell me|explain|define|describe|do you know)\\b").containsMatchIn(t) ->
            knowledge(t, true)

        Regex("^(open|launch|start|run|go to|show me|show)\\s+(.+)$").matches(t) -> {
            val name = Regex("^(open|launch|start|run|go to|show me|show)\\s+(.+)$").find(t)!!.groupValues[2]
            openApp(name)
        }
        has(t, "search for", "google", "look up", "search") -> webSearch(t)
        else -> if (knowledge(t, false)) true else {
            SkillStore.addUnknown(ctx, t)
            speak("I don't know that yet. You can teach me in Teach JARVIS.")
            false
        }
    }

    // ---------- knowledge ----------

    private fun knowledge(t: String, isQuestion: Boolean): Boolean {
        val answer = KnowledgeStore.ask(ctx, t)
        if (answer != null && answer.isNotEmpty()) {
            speak(answer.joinToString(" "))
            return true
        }
        if (isQuestion) {
            SkillStore.addUnknown(ctx, t)
            speak("I don't have that in my knowledge yet. You can add it in Knowledge.")
        }
        return false
    }

    private fun more(): Boolean {
        val next = KnowledgeStore.more()
        when {
            next == null -> speak("Ask me about something first.")
            next.isEmpty() -> speak("That's everything I know about ${KnowledgeStore.last?.title ?: "that"}.")
            else -> speak(next.joinToString(" "))
        }
        return true
    }

    // ---------- taught skills ----------

    private val handler = Handler(Looper.getMainLooper())

    /** Runs a taught skill's steps in order, spaced out so apps have time to open. */
    fun runSteps(steps: List<String>) {
        var delay = 0L
        for (step in steps) {
            val kind = step.substringBefore(":")
            val value = step.substringAfter(":", "")
            if (kind == "wait") {
                delay += ((value.toDoubleOrNull() ?: 1.0) * 1000).toLong()
                continue
            }
            handler.postDelayed({ runStep(kind, value) }, delay)
            delay += if (kind == "say") 1800L else 1300L
        }
    }

    private fun runStep(kind: String, value: String) {
        try {
            when (kind) {
                "say" -> speak(value)
                "url" -> {
                    val u = if (value.startsWith("http://") || value.startsWith("https://")) value else "https://$value"
                    launch(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                }
                "app" -> {
                    val pkg = value.substringBefore("|")
                    val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
                    if (i != null) launch(i) else speak("That app isn't installed anymore.")
                }
                else -> {
                    val t = normalize(value)
                    if (t.isNotBlank()) route(t)
                }
            }
        } catch (e: Exception) {
            JarvisLog.add("Step failed: ${e.javaClass.simpleName}")
        }
    }

    // ---------- alarms & timers ----------

    private fun alarm(t: String): Boolean {
        if (has(t, "show", "list", "my alarms", "open alarms", "open alarm")) {
            return launch(Intent(AlarmClock.ACTION_SHOW_ALARMS)).also { if (it) speak("Here are your alarms.") }
        }
        val time = parseTime(t)
        if (time == null) {
            launch(Intent(AlarmClock.ACTION_SET_ALARM))
            speak("What time? I opened the alarm screen.")
            return false
        }
        val (h, m) = time
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS alarm")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = launch(i)
        speak(if (ok) "Alarm set for ${fmt(h, m)}." else "I couldn't reach the clock app.")
        return ok
    }

    private fun timer(t: String): Boolean {
        val secs = parseDuration(t)
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
        if (secs in 1..86400) {
            i.putExtra(AlarmClock.EXTRA_LENGTH, secs)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS timer")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        val ok = launch(i)
        speak(
            when {
                !ok -> "I couldn't reach the clock app."
                secs in 1..86400 -> "Timer set for ${spokenDuration(secs)}."
                else -> "How long? I opened the timer."
            }
        )
        return ok
    }

    /** Returns 24h (hour, minute) or null. */
    fun parseTime(full: String): Pair<Int, Int>? {
        val t = if (full.contains("alarm")) full.substringAfter("alarm") else full

        // relative: "alarm in 20 minutes"
        if (Regex("\\bin\\b").containsMatchIn(t) && has(t, "minute", "minutes", "hour", "hours")) {
            val secs = parseDuration(t)
            if (secs > 0) {
                val c = Calendar.getInstance().apply { add(Calendar.SECOND, secs) }
                return c.get(Calendar.HOUR_OF_DAY) to c.get(Calendar.MINUTE)
            }
        }
        if (has(t, "midnight")) return 0 to 0
        if (has(t, "noon")) return 12 to 0

        var h = -1
        var m = 0
        Regex("half past (\\d{1,2})").find(t)?.let { h = it.groupValues[1].toInt(); m = 30 }
            ?: Regex("quarter past (\\d{1,2})").find(t)?.let { h = it.groupValues[1].toInt(); m = 15 }
            ?: Regex("quarter to (\\d{1,2})").find(t)?.let { h = it.groupValues[1].toInt() - 1; m = 45 }
            ?: Regex("(\\d{1,2}) (?:minutes? )?(?:past|after) (\\d{1,2})").find(t)?.let {
                h = it.groupValues[2].toInt(); m = it.groupValues[1].toInt()
            }
            ?: Regex("(\\d{1,2}) (?:minutes? )?(?:to|before) (\\d{1,2})").find(t)?.let {
                h = it.groupValues[2].toInt() - 1; m = 60 - it.groupValues[1].toInt()
            }
            ?: Regex("(\\d{1,2})(?::(\\d{2})|\\s+(?:oh\\s+)?(\\d{1,2})\\b)?").find(t)?.let {
                h = it.groupValues[1].toInt()
                m = it.groupValues[2].ifEmpty { it.groupValues[3] }.ifEmpty { "0" }.toInt()
            }
        if (h < 0) h += 12
        if (h !in 0..23 || m !in 0..59) return null

        val pm = has(t, "pm", "evening", "afternoon", "tonight", "night")
        val am = has(t, "am", "morning")
        when {
            pm && h < 12 -> h += 12
            am && h == 12 -> h = 0
            !pm && !am && h in 1..12 -> {
                // No AM/PM said: pick whichever comes next.
                val now = Calendar.getInstance()
                val cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
                val base = h % 12
                val amMin = base * 60 + m
                val pmMin = amMin + 720
                h = when {
                    amMin > cur -> base
                    pmMin > cur -> base + 12
                    else -> base
                }
            }
        }
        return h to m
    }

    fun parseDuration(t: String): Int {
        var s = 0
        Regex("(\\d+)\\s*(?:hours?|hrs?)\\b").findAll(t).forEach { s += it.groupValues[1].toInt() * 3600 }
        Regex("(\\d+)\\s*(?:minutes?|mins?)\\b").findAll(t).forEach { s += it.groupValues[1].toInt() * 60 }
        Regex("(\\d+)\\s*(?:seconds?|secs?)\\b").findAll(t).forEach { s += it.groupValues[1].toInt() }
        if (Regex("(?<!half )\\b(?:an|a) hour\\b").containsMatchIn(t)) s += 3600
        if (Regex("\\ba minute\\b").containsMatchIn(t)) s += 60
        if (Regex("\\bhalf (?:an )?hour\\b").containsMatchIn(t)) s += 1800
        if (Regex("hours? and a half").containsMatchIn(t)) s += 1800
        if (Regex("minutes? and a half").containsMatchIn(t)) s += 30
        return s
    }

    private fun fmt(h: Int, m: Int): String {
        val ap = if (h < 12) "AM" else "PM"
        val hh = if (h % 12 == 0) 12 else h % 12
        return "$hh:${m.toString().padStart(2, '0')} $ap"
    }

    private fun spokenDuration(secs: Int): String {
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add("$h hour" + if (h > 1) "s" else "")
        if (m > 0) parts.add("$m minute" + if (m > 1) "s" else "")
        if (s > 0) parts.add("$s second" + if (s > 1) "s" else "")
        return parts.joinToString(" ")
    }

    // ---------- searching & apps ----------

    private fun youtube(t: String): Boolean {
        val patterns = listOf(
            Regex("^.*?(?:search|find|look up)\\s+(?:on\\s+|in\\s+)?youtube\\s+(?:for\\s+)?(.+)$"),
            Regex("^.*?(?:search|find|look up|play|watch)\\s+(?:for\\s+)?(.+?)\\s+(?:on|in)\\s+youtube$"),
            Regex("^.*?youtube\\s+(?:search\\s+)?(?:for\\s+)?(.+)$")
        )
        val q = patterns.firstNotNullOfOrNull { it.find(t)?.groupValues?.get(1)?.trim() }
            ?.takeIf { it.isNotBlank() }
        if (q == null) return openApp("youtube")
        speak("Searching YouTube for $q.")
        val app = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q)
        if (launch(app)) return true
        return launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
    }

    private fun webSearch(t: String): Boolean {
        val q = t.replace(Regex("^.*?\\b(search for|search|google|look up)\\b\\s*"), "").trim()
        if (q.isBlank()) { speak("What should I search for?"); return false }
        speak("Searching for $q.")
        return launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
    }

    private fun openApp(rawName: String): Boolean {
        val name = rawName.replace(Regex("\\b(the|app|application|my)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        if (name.isBlank()) { speak("Which app?"); return false }
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(main, 0)
        val target = name.replace(" ", "")
        var best: Pair<String, String>? = null
        var bestScore = 0
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString()
            val l = label.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
            if (l.isEmpty()) continue
            val score = when {
                l == target -> 100
                l.startsWith(target) || target.startsWith(l) -> 85
                l.contains(target) || target.contains(l) -> 70
                else -> (similarity(l, target) * 60).toInt()
            }
            if (score > bestScore) { bestScore = score; best = ri.activityInfo.packageName to label }
        }
        val found = best
        if (found == null || bestScore < 40) {
            speak("I couldn't find an app called $name.")
            return false
        }
        val intent = pm.getLaunchIntentForPackage(found.first)
        if (intent == null) { speak("I can't open ${found.second}."); return false }
        speak("Opening ${found.second}.")
        return launch(intent)
    }

    private fun similarity(a: String, b: String): Double {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val c = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
        }
        return 1.0 - d[a.length][b.length].toDouble() / maxOf(a.length, b.length)
    }

    private fun settings(t: String): Boolean {
        val wantsToggle = has(t, "turn", "switch", "enable", "disable", "on", "off")
        val action = when {
            has(t, "wifi") -> if (Build.VERSION.SDK_INT >= 29 && wantsToggle) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            has(t, "bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
            has(t, "display", "screen") -> Settings.ACTION_DISPLAY_SETTINGS
            has(t, "sound") -> Settings.ACTION_SOUND_SETTINGS
            has(t, "battery") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            has(t, "accessibility") -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            has(t, "apps", "applications") -> Settings.ACTION_APPLICATION_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val ok = launch(Intent(action))
        speak(if (ok) "Opening settings." else "I couldn't open that setting.")
        return ok
    }

    // ---------- device controls ----------

    private fun battery(): Boolean {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        speak("Battery is at $pct percent" + if (charging) ", and charging." else ".")
        return true
    }

    private fun torch(on: Boolean): Boolean {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) { speak("This device has no flashlight."); return false }
        cm.setTorchMode(id, on)
        speak(if (on) "Flashlight on." else "Flashlight off.")
        return true
    }

    private fun volume(t: String): Boolean {
        val am = ctx.getSystemService(AudioManager::class.java)
        val st = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(st)
        val num = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toInt()
        val flags = AudioManager.FLAG_SHOW_UI
        when {
            has(t, "unmute") -> am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, flags)
            has(t, "mute") -> am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, flags)
            num != null -> {
                val pct = if (num <= 15 && !has(t, "percent")) num * 100 / 15 else num
                am.setStreamVolume(st, (max * pct.coerceIn(0, 100) / 100), flags)
            }
            has(t, "max", "maximum", "full") -> am.setStreamVolume(st, max, flags)
            has(t, "down", "lower", "quieter", "decrease", "reduce") ->
                repeat(2) { am.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, flags) }
            else -> repeat(2) { am.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, flags) }
        }
        return true
    }

    private fun brightness(t: String): Boolean {
        if (!Settings.System.canWrite(ctx)) {
            speak("I need permission to change brightness. Open the JARVIS app and allow Modify system settings.")
            return false
        }
        val cr = ctx.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val num = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toInt()
        val v = when {
            num != null -> 255 * num.coerceIn(0, 100) / 100
            has(t, "max", "maximum", "full", "highest") -> 255
            has(t, "min", "minimum", "lowest") -> 10
            has(t, "down", "lower", "dimmer", "decrease", "reduce") -> cur - 50
            else -> cur + 50
        }.coerceIn(5, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
        speak("Brightness set to ${v * 100 / 255} percent.")
        return true
    }

    private fun media(t: String): Boolean {
        val am = ctx.getSystemService(AudioManager::class.java)
        val code = when {
            has(t, "next", "skip") -> KeyEvent.KEYCODE_MEDIA_NEXT
            has(t, "previous", "last song") -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            has(t, "pause", "stop music") -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return true
    }

    private fun global(action: Int, reply: String?): Boolean {
        val a = JarvisAccessibility.instance
        if (a == null) {
            speak("Please turn on JARVIS control in Accessibility settings first.")
            return false
        }
        val ok = a.performGlobalAction(action)
        if (reply != null) speak(reply)
        return ok
    }

    private fun scroll(down: Boolean): Boolean {
        val a = JarvisAccessibility.instance
        if (a == null) {
            speak("Please turn on JARVIS control in Accessibility settings first.")
            return false
        }
        a.scroll(down)
        return true
    }
}
