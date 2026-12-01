package com.jj.jarvis

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import android.widget.TextView

class MainActivity : Activity() {

    private val bg = Color.parseColor("#0B1220")
    private val card = Color.parseColor("#14203A")
    private val cyan = Color.parseColor("#29D3FF")
    private val ink = Color.parseColor("#E8F1FF")
    private val mut = Color.parseColor("#8FA3C2")
    private val ok = Color.parseColor("#3DDC97")
    private val bad = Color.parseColor("#FF6B5A")

    private lateinit var reactor: TextView
    private lateinit var status: TextView
    private lateinit var setupBox: LinearLayout
    private lateinit var logView: TextView
    private lateinit var input: EditText
    private var speaker: Speaker? = null
    private var processor: CommandProcessor? = null
    private val main = Handler(Looper.getMainLooper())

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 28.dp(), 20.dp(), 40.dp())
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(bg); addView(root) }
        setContentView(scroll)

        root.addView(text("J.A.R.V.I.S.", 34f, cyan, true).apply { letterSpacing = 0.12f })
        root.addView(text("Offline voice assistant for Jay Jay", 15f, mut, false))

        reactor = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { toggle() }
        }
        root.addView(reactor, LinearLayout.LayoutParams(190.dp(), 190.dp()).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = 24.dp(); bottomMargin = 12.dp()
        })
        status = text("", 15f, mut, false).apply { gravity = Gravity.CENTER }
        root.addView(status)
        root.addView(button("Teach JARVIS — train your own commands") {
            startActivity(Intent(this, TeachActivity::class.java))
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 16.dp() })
        root.addView(button("Knowledge — add info JARVIS can answer") {
            startActivity(Intent(this, KnowledgeActivity::class.java))
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 10.dp() })

        // Strict mode switch
        val strictBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card, 14)
            setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
        }
        val strictSwitch = Switch(this).apply {
            text = "Strict mode (better accuracy)"
            textSize = 17f
            setTextColor(ink)
            isChecked = SkillStore.strict(this@MainActivity)
            setOnCheckedChangeListener { _, on ->
                SkillStore.setStrict(this@MainActivity, on)
                JarvisService.instance?.reload()
                Toast.makeText(this@MainActivity, if (on) "Strict mode ON" else "Free mode ON", Toast.LENGTH_SHORT).show()
            }
        }
        strictBox.addView(strictSwitch)
        strictBox.addView(text(
            "ON: listens only for commands, your app names, your skills and your Knowledge topics — much more accurate. " +
                "OFF: understands any English (needed for free searches like \"search YouTube for anything\"). " +
                "Train your wake word with Strict mode OFF.",
            13f, mut, false
        ))
        root.addView(strictBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 10.dp() })

        // typed commands
        root.addView(header("Type a command"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        input = EditText(this).apply {
            hint = "e.g. set an alarm for 6:30 am"
            setHintTextColor(mut)
            setTextColor(ink)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_GO
            background = rounded(card, 14)
            setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            setOnEditorActionListener { _, _, _ -> runTyped(); true }
        }
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(button("Run") { runTyped() }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = 8.dp() })
        root.addView(row)

        root.addView(header("Setup (do once)"))
        root.addView(text("Tap each red item and allow it. Huawei is strict about background apps, so the last two matter.", 14f, mut, false))
        setupBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(setupBox)

        root.addView(header("Try saying"))
        root.addView(text(
            "\"Hey Jarvis\" … (beep) … \"open YouTube\"\n" +
                "\"Hey Jarvis, set an alarm for six thirty a m\"\n" +
                "\"Hey Jarvis, set a timer for ten minutes\"\n" +
                "\"Hey Jarvis, search YouTube for lofi music\"\n" +
                "\"Hey Jarvis, volume up\" · \"brightness fifty percent\"\n" +
                "\"Hey Jarvis, go home\" · \"go back\" · \"lock the screen\"\n" +
                "\"Hey Jarvis, take a screenshot\" · \"scroll down\"\n" +
                "\"Hey Jarvis, next song\" · \"pause\" · \"flashlight on\"\n" +
                "\"Hey Jarvis, what time is it\" · \"battery\"\n" +
                "\"Hey Jarvis, open Wi-Fi settings\" · \"stop listening\"\n" +
                "\"Hey Jarvis, who is Albert Einstein?\" · \"tell me more\"\n" +
                "+ anything you teach it in Teach JARVIS or Knowledge",
            15f, ink, false
        ).apply { setLineSpacing(0f, 1.35f) })

        root.addView(header("Activity"))
        logView = text("", 13f, mut, false).apply { typeface = Typeface.MONOSPACE }
        root.addView(logView)

        speaker = Speaker(this)
        processor = CommandProcessor(
            this,
            { speaker?.say(it) },
            { Launcher.start(this, it) },
            { stopService(Intent(this, JarvisService::class.java)); main.postDelayed({ refresh() }, 600) }
        )

        askBasicPermissions()
    }

    override fun onResume() {
        super.onResume()
        JarvisLog.listener = { logView.text = JarvisLog.text() }
        logView.text = JarvisLog.text()
        refresh()
    }

    override fun onPause() {
        JarvisLog.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        speaker?.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    // ---------- actions ----------

    private fun toggle() {
        if (JarvisService.running) {
            stopService(Intent(this, JarvisService::class.java))
        } else {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                askBasicPermissions(); return
            }
            startForegroundService(Intent(this, JarvisService::class.java))
        }
        main.postDelayed({ refresh() }, 600)
    }

    private fun runTyped() {
        val cmd = input.text.toString().trim()
        if (cmd.isEmpty()) return
        input.setText("")
        processor?.handle(cmd)
    }

    private fun askBasicPermissions() {
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    private fun open(intent: Intent, fallback: Intent? = null) {
        try { startActivity(intent) } catch (e: Exception) {
            if (fallback != null) try { startActivity(fallback) } catch (_: Exception) {}
        }
    }

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun accessibilityOn(): Boolean {
        if (JarvisAccessibility.instance != null) return true
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains("$packageName/")
    }

    private fun refresh() {
        val on = JarvisService.running
        reactor.text = if (on) "ONLINE" else "TAP TO\nSTART"
        reactor.setTextColor(if (on) Color.parseColor("#0B1220") else cyan)
        reactor.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) cyan else card)
            setStroke(6.dp(), if (on) Color.parseColor("#8FEAFF") else cyan)
        }
        status.text = if (on) "Say \"Hey Jarvis\" — tap the circle to stop.\nEverything it hears shows in Activity below." else "JARVIS is offline."

        val pm = getSystemService(PowerManager::class.java)
        data class Step(val label: String, val desc: String, val done: Boolean?, val fix: () -> Unit)
        val steps = listOf(
            Step("Microphone", "To hear \"Hey Jarvis\"",
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { askBasicPermissions() },
            Step("JARVIS control (Accessibility)", "Home, back, lock, screenshot, scroll, and opening apps in the background",
                accessibilityOn()) { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            Step("Display over other apps", "Lets JARVIS open apps while you're using another app",
                Settings.canDrawOverlays(this)) {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), appDetails())
            },
            Step("Modify system settings", "For brightness commands",
                Settings.System.canWrite(this)) {
                open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")), appDetails())
            },
            Step("Ignore battery optimization", "So Huawei doesn't kill JARVIS",
                pm.isIgnoringBatteryOptimizations(packageName)) {
                open(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            },
            Step("Huawei App launch → Manage manually", "Turn ON Auto-launch, Secondary launch and Run in background",
                null) {
                val huawei = Intent().setComponent(
                    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                )
                open(huawei, appDetails())
            }
        )
        setupBox.removeAllViews()
        for (s in steps) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(card, 14)
                setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
                isClickable = true
                setOnClickListener { s.fix() }
            }
            val mark = when (s.done) { true -> "✓  "; false -> "✗  "; null -> "•  " }
            val color = when (s.done) { true -> ok; false -> bad; null -> cyan }
            r.addView(text(mark + s.label, 16f, color, true))
            r.addView(text(s.desc + if (s.done == true) "" else "  — tap to fix", 13f, mut, false))
            setupBox.addView(r, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8.dp() })
        }
    }

    // ---------- tiny UI helpers ----------

    private fun text(s: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun header(s: String): View = text(s, 19f, ink, true).apply {
        setPadding(0, 26.dp(), 0, 8.dp())
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp.dp().toFloat()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.parseColor("#0B1220"))
        background = rounded(cyan, 14)
        setPadding(22.dp(), 12.dp(), 22.dp(), 12.dp())
        setOnClickListener { onClick() }
    }
}
