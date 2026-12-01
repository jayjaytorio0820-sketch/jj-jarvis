package com.jj.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.util.Locale

/** Where Jay Jay trains JARVIS: custom commands, routines, and recording how he says them. */
class TeachActivity : Activity() {

    private val bg = Color.parseColor("#0B1220")
    private val card = Color.parseColor("#14203A")
    private val cyan = Color.parseColor("#29D3FF")
    private val ink = Color.parseColor("#E8F1FF")
    private val mut = Color.parseColor("#8FA3C2")
    private val bad = Color.parseColor("#FF6B5A")

    private lateinit var root: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var editing: Skill? = null
    private var nameInput: EditText? = null
    private var recordCount = 0
    private var recording = false
    private var wakeMode = false
    private var speaker: Speaker? = null
    private var processor: CommandProcessor? = null

    private val recordTimeout = Runnable {
        if (recording) { stopRecording(); toast("Recording stopped."); render() }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 28.dp(), 20.dp(), 48.dp())
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(root) })

        speaker = Speaker(this)
        processor = CommandProcessor(this, { speaker?.say(it) }, { Launcher.start(this, it) })

        intent.getStringExtra("trigger")?.let { editing = Skill.blank(it) }
        render()
    }

    override fun onDestroy() {
        stopRecording()
        speaker?.shutdown()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing != null) {
            stopRecording(); editing = null; render()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun render() {
        editing?.let { s -> nameInput?.let { s.name = it.text.toString() } }
        nameInput = null
        root.removeAllViews()
        val s = editing
        if (s == null) renderList() else renderEditor(s)
    }

    // ---------------- list ----------------

    private fun renderList() {
        root.addView(title("Teach JARVIS"))
        root.addView(text("Make your own commands and routines. JARVIS checks what you taught it first, before its built-in commands.", 15f, mut))

        // ----- wake word training -----
        root.addView(header("Wake word"))
        root.addView(text("If JARVIS doesn't react when you say \"Hey Jarvis\", train it here: tap the button and say \"Hey Jarvis\" 3 times, pausing after each.", 14f, mut))
        val trained = SkillStore.trainedWake(this)
        if (trained.isEmpty()) {
            root.addView(text("Not trained yet — using the default \"Jarvis\".", 14f, ink))
        }
        for (w in trained) {
            root.addView(itemRow("Wakes on: \"$w\"") { SkillStore.removeWake(this, w); render() }, full(6))
        }
        val wakeLabel = if (recording && wakeMode) "Stop" else "Train \"Hey Jarvis\" (say it 3 times)"
        root.addView(button(wakeLabel) { if (recording) { stopRecording(); render() } else startWakeTraining() }, full(8))
        if (recording && wakeMode) {
            root.addView(text("Listening… say \"Hey Jarvis\" now (${recordCount + 1} of 3)", 15f, cyan, true))
        }

        root.addView(header("Skills"))
        root.addView(button("+  New skill") { editing = Skill.blank(); render() }, full(8))

        val unknown = SkillStore.unknown(this)
        root.addView(header("Things I didn't understand"))
        if (unknown.isEmpty()) {
            root.addView(text("Nothing yet. When JARVIS doesn't get a command, it shows up here so you can teach it.", 14f, mut))
        }
        for (u in unknown) {
            val row = cardBox()
            row.addView(text("\"$u\"", 16f, ink, true))
            row.addView(buttonRow(
                act("Teach this") { SkillStore.removeUnknown(this, u); editing = Skill.blank(u); render() },
                act("Dismiss") { SkillStore.removeUnknown(this, u); render() }
            ))
            root.addView(row, full(8))
        }

        val skills = SkillStore.load(this)
        root.addView(header("My skills (${skills.size})"))
        if (skills.isEmpty()) {
            root.addView(text(
                "Ideas:\n• \"Good morning\" → say \"Good morning, Sir Jay\" → open Todoist → volume 30 percent\n" +
                    "• \"Trading time\" → open TradingView → brightness 80 percent → do not disturb settings\n" +
                    "• \"Open my class record\" → open Notion\n" +
                    "• \"Worship mode\" → volume mute → say \"Phone is quiet\"",
                14f, mut
            ).apply { setLineSpacing(0f, 1.3f) })
        }
        for (sk in skills) {
            val box = cardBox()
            box.addView(text(sk.name.ifBlank { sk.triggers.firstOrNull() ?: "Skill" }, 18f, cyan, true))
            box.addView(text("When I say: " + sk.triggers.joinToString("  ·  ") { "\"$it\"" }, 14f, ink))
            box.addView(text("JARVIS will: " + sk.steps.joinToString("  →  ") { describe(it) }, 14f, mut))
            box.addView(buttonRow(
                act("Test") { processor?.runSteps(sk.steps) },
                act("Edit") { editing = sk.copy(triggers = sk.triggers.toMutableList(), steps = sk.steps.toMutableList()); render() },
                act("Delete") {
                    AlertDialog.Builder(this).setTitle("Delete this skill?")
                        .setPositiveButton("Delete") { _, _ -> SkillStore.delete(this, sk.id); render() }
                        .setNegativeButton("Cancel", null).show()
                }
            ))
            root.addView(box, full(8))
        }

        root.addView(header("Backup"))
        root.addView(text("Copy your skills before reinstalling, then restore them after.", 14f, mut))
        root.addView(buttonRow(
            act("Copy backup") {
                val json = SkillStore.toJsonArray(SkillStore.load(this)).toString()
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("JARVIS skills", json))
                toast("Backup copied. Paste it in your Notes.")
            },
            act("Restore from clipboard") {
                try {
                    val clip = getSystemService(ClipboardManager::class.java).primaryClip
                    val raw = clip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
                    val incoming = SkillStore.fromJsonArray(JSONArray(raw))
                    incoming.forEach { SkillStore.upsert(this, it) }
                    toast("Restored ${incoming.size} skill(s).")
                    render()
                } catch (_: Exception) {
                    toast("Clipboard doesn't have a JARVIS backup.")
                }
            }
        ))
    }

    // ---------------- editor ----------------

    private fun renderEditor(s: Skill) {
        root.addView(title(if (SkillStore.load(this).any { it.id == s.id }) "Edit skill" else "New skill"))

        root.addView(header("Name"))
        nameInput = input("e.g. Good morning routine", s.name)
        root.addView(nameInput)

        root.addView(header("When I say…"))
        root.addView(text("Add the phrases you'll use. Recording your voice saves exactly how JARVIS hears you — this is what trains it to your accent.", 14f, mut))
        for (tr in s.triggers.toList()) {
            root.addView(itemRow("\"$tr\"") { s.triggers.remove(tr); render() }, full(6))
        }
        val add = input("Type a phrase", "")
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addRow.addView(add, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addRow.addView(button("Add") {
            val v = add.text.toString().trim().lowercase(Locale.US)
            if (v.isNotEmpty() && v !in s.triggers) s.triggers.add(v)
            render()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dp() })
        root.addView(addRow, full(10))

        val recLabel = if (recording) "Stop recording" else "Record my voice (say it 3 times)"
        root.addView(button(recLabel) { if (recording) { stopRecording(); render() } else startRecording(s) }, full(8))
        if (recording) {
            root.addView(text("Listening… say the phrase now (${recordCount + 1} of 3). No need to say \"Hey Jarvis\".", 15f, cyan, true))
        }

        root.addView(header("JARVIS will…"))
        if (s.steps.isEmpty()) root.addView(text("No steps yet. Add one or more below — they run in order.", 14f, mut))
        s.steps.toList().forEachIndexed { i, st ->
            root.addView(itemRow("${i + 1}. ${describe(st)}") { s.steps.removeAt(i); render() }, full(6))
        }
        root.addView(buttonRow(
            act("Open app") { pickApp(s) },
            act("Say") { ask("JARVIS says…", "e.g. Good morning, Sir Jay", InputType.TYPE_CLASS_TEXT) { s.steps.add("say:$it"); render() } }
        ), full(10))
        root.addView(buttonRow(
            act("Website") { ask("Open website", "e.g. tradingview.com", InputType.TYPE_TEXT_VARIATION_URI) { s.steps.add("url:$it"); render() } },
            act("Wait") { ask("Wait how many seconds?", "2", InputType.TYPE_CLASS_NUMBER) { s.steps.add("wait:$it"); render() } }
        ), full(8))
        root.addView(buttonRow(
            act("Built-in command") {
                ask("Built-in command", "e.g. volume 30 percent / set a timer for 25 minutes / go home", InputType.TYPE_CLASS_TEXT) {
                    s.steps.add("cmd:$it"); render()
                }
            }
        ), full(8))

        root.addView(View(this), LinearLayout.LayoutParams(1, 18.dp()))
        root.addView(buttonRow(
            act("Save") { save(s) },
            act("Test") { processor?.runSteps(s.steps) },
            act("Cancel") { stopRecording(); editing = null; render() }
        ))
    }

    private fun save(s: Skill) {
        nameInput?.let { s.name = it.text.toString().trim() }
        if (s.triggers.isEmpty()) { toast("Add at least one phrase."); return }
        if (s.steps.isEmpty()) { toast("Add at least one step."); return }
        if (s.name.isBlank()) s.name = s.triggers.first().replaceFirstChar { it.uppercase() }
        stopRecording()
        SkillStore.upsert(this, s)
        if (SkillStore.strict(this)) JarvisService.instance?.reload()
        toast("JARVIS learned \"${s.name}\".")
        editing = null
        render()
    }

    private fun startRecording(s: Skill) {
        if (!JarvisService.running) {
            toast("Start JARVIS first — tap the circle on the main screen.")
            return
        }
        nameInput?.let { s.name = it.text.toString() }
        recordCount = 0
        recording = true
        wakeMode = false
        TrainingBus.raw = false
        TrainingBus.capture = { heard ->
            val h = heard.trim().lowercase(Locale.US)
            if (h.isNotEmpty() && h !in s.triggers) s.triggers.add(h)
            recordCount++
            toast("Heard: \"$h\"")
            if (recordCount >= 3) {
                stopRecording()
                toast("Trained to your voice.")
            } else {
                main.removeCallbacks(recordTimeout)
                main.postDelayed(recordTimeout, 30000)
            }
            render()
        }
        main.removeCallbacks(recordTimeout)
        main.postDelayed(recordTimeout, 30000)
        render()
    }

    private fun startWakeTraining() {
        if (!JarvisService.running) {
            toast("Start JARVIS first — tap the circle on the main screen.")
            return
        }
        recordCount = 0
        recording = true
        wakeMode = true
        TrainingBus.raw = true
        TrainingBus.capture = { heard ->
            SkillStore.addWake(this, heard)
            recordCount++
            toast("Heard: \"$heard\"")
            if (recordCount >= 3) {
                stopRecording()
                if (SkillStore.strict(this)) JarvisService.instance?.reload()
                toast("Wake word trained to your voice.")
            } else {
                main.removeCallbacks(recordTimeout)
                main.postDelayed(recordTimeout, 30000)
            }
            render()
        }
        main.removeCallbacks(recordTimeout)
        main.postDelayed(recordTimeout, 30000)
        render()
    }

    private fun stopRecording() {
        recording = false
        wakeMode = false
        TrainingBus.raw = false
        TrainingBus.capture = null
        main.removeCallbacks(recordTimeout)
    }

    private fun pickApp(s: Skill) {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase(Locale.US) }
        AlertDialog.Builder(this)
            .setTitle("Pick an app")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                val (label, pkg) = apps[i]
                s.steps.add("app:$pkg|$label")
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ask(titleText: String, hintText: String, type: Int, onOk: (String) -> Unit) {
        val field = EditText(this).apply {
            hint = hintText
            inputType = type
            setPadding(20.dp(), 16.dp(), 20.dp(), 16.dp())
        }
        AlertDialog.Builder(this)
            .setTitle(titleText)
            .setView(field)
            .setPositiveButton("Add") { _, _ ->
                val v = field.text.toString().trim()
                if (v.isNotEmpty()) onOk(v)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun describe(step: String): String {
        val kind = step.substringBefore(":")
        val v = step.substringAfter(":", "")
        return when (kind) {
            "app" -> "Open " + v.substringAfter("|", v)
            "say" -> "Say \"$v\""
            "url" -> "Open $v"
            "wait" -> "Wait $v s"
            "cmd" -> "\"$v\""
            else -> step
        }
    }

    // ---------------- tiny UI helpers ----------------

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun title(s: String) = text(s, 30f, cyan, true).apply { setPadding(0, 0, 0, 6.dp()) }

    private fun header(s: String) = text(s, 19f, ink, true).apply { setPadding(0, 26.dp(), 0, 8.dp()) }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 14.dp().toFloat()
    }

    private fun full(topDp: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = topDp.dp() }

    private fun cardBox() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(card)
        setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
    }

    private fun input(hintText: String, value: String) = EditText(this).apply {
        hint = hintText
        setText(value)
        setHintTextColor(mut)
        setTextColor(ink)
        textSize = 16f
        inputType = InputType.TYPE_CLASS_TEXT
        background = rounded(card)
        setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(bg)
        background = rounded(cyan)
        setPadding(18.dp(), 10.dp(), 18.dp(), 10.dp())
        setOnClickListener { onClick() }
    }

    private fun act(label: String, f: () -> Unit): Pair<String, () -> Unit> = label to f

    private fun buttonRow(vararg items: Pair<String, () -> Unit>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, 8.dp(), 0, 0)
        items.forEachIndexed { i, (label, action) ->
            addView(button(label, action), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = 8.dp()
            })
        }
    }

    private fun itemRow(label: String, onRemove: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = rounded(card)
        setPadding(16.dp(), 6.dp(), 6.dp(), 6.dp())
        addView(text(label, 15f, ink).apply { gravity = android.view.Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        addView(Button(this@TeachActivity).apply {
            text = "✕"
            setTextColor(bad)
            background = null
            setOnClickListener { onRemove() }
        })
    }
}
