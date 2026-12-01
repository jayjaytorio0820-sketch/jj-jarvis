package com.jj.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.UUID

/** JARVIS's knowledge base: add info by typing or importing .txt / .md / .json files. */
class KnowledgeActivity : Activity() {

    companion object { private const val PICK_FILE = 42 }

    private val bg = Color.parseColor("#0B1220")
    private val card = Color.parseColor("#14203A")
    private val cyan = Color.parseColor("#29D3FF")
    private val ink = Color.parseColor("#E8F1FF")
    private val mut = Color.parseColor("#8FA3C2")

    private lateinit var root: LinearLayout
    private var editing: Fact? = null
    private var titleIn: EditText? = null
    private var aliasIn: EditText? = null
    private var textIn: EditText? = null
    private var answerView: TextView? = null
    private var speaker: Speaker? = null
    private var showFormat = false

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
        render()
    }

    override fun onDestroy() {
        speaker?.shutdown()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing != null) { editing = null; render() } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun changed() {
        if (SkillStore.strict(this)) JarvisService.instance?.reload()
    }

    private fun render() {
        root.removeAllViews()
        val e = editing
        if (e == null) renderList() else renderEditor(e)
    }

    // ---------------- list ----------------

    private fun renderList() {
        val facts = KnowledgeStore.load(this)
        root.addView(title("Knowledge"))
        root.addView(text(
            "Give JARVIS information, then ask: \"Hey Jarvis, who is Albert Einstein?\" or \"tell me about…\". " +
                "Say \"tell me more\" to continue, or \"when was he born?\" for a follow-up.",
            15f, mut
        ))
        root.addView(buttonRow(
            act("+  Add info") { editing = Fact(UUID.randomUUID().toString(), "", mutableListOf(), ""); render() },
            act("Import file") { pickFile() }
        ), full(14))

        root.addView(header("Ask a question (test)"))
        val ask = input("e.g. who is albert einstein", "", false)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(ask, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(button("Ask") {
            val q = ask.text.toString().trim()
            if (q.isNotEmpty()) {
                val a = if (q.lowercase().contains("more")) KnowledgeStore.more() else KnowledgeStore.ask(this, q)
                val reply = when {
                    a == null -> "I don't have that in my knowledge yet."
                    a.isEmpty() -> "That's everything I know about that."
                    else -> a.joinToString(" ")
                }
                answerView?.text = reply
                speaker?.say(reply)
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dp() })
        root.addView(row)
        answerView = text("", 15f, cyan).apply { setPadding(0, 10.dp(), 0, 0) }
        root.addView(answerView)

        root.addView(header("File format"))
        root.addView(button(if (showFormat) "Hide example" else "Show example") { showFormat = !showFormat; render() }, full(4))
        if (showFormat) {
            root.addView(text(
                "TEXT or MARKDOWN (.txt / .md) — one topic per # heading:\n\n" +
                    "# Albert Einstein\n" +
                    "aliases: Einstein, Albert\n" +
                    "Albert Einstein was a German-born theoretical physicist. He developed the theory of relativity. " +
                    "He was born on March 14, 1879 in Ulm, Germany. He received the Nobel Prize in Physics in 1921. " +
                    "He died on April 18, 1955 in Princeton, New Jersey.\n\n" +
                    "# Jose Rizal\n" +
                    "aliases: Rizal, Pepe\n" +
                    "Jose Rizal is the national hero of the Philippines. ...\n\n" +
                    "JSON (.json):\n" +
                    "[{\"title\": \"Albert Einstein\", \"aliases\": [\"Einstein\"], \"text\": \"Albert Einstein was ...\"}]\n\n" +
                    "Tips: write full sentences (JARVIS reads back sentences). Put the most important facts first. " +
                    "A file with no # headings becomes one topic named after the file.",
                14f, ink
            ).apply {
                typeface = Typeface.MONOSPACE
                background = rounded(card)
                setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
                setTextIsSelectable(true)
            }, full(8))
        }

        root.addView(header("What JARVIS knows (${facts.size})"))
        if (facts.isEmpty()) root.addView(text("Nothing yet. Add info or import a file.", 14f, mut))
        for (f in facts) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(card)
                setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
            }
            box.addView(text(f.title, 18f, cyan, true))
            if (f.aliases.isNotEmpty()) box.addView(text("Also: " + f.aliases.joinToString(", "), 13f, mut))
            val preview = if (f.text.length > 160) f.text.take(160) + "…" else f.text
            box.addView(text(preview, 14f, ink))
            box.addView(text("${KnowledgeStore.sentences(f.text).size} sentences", 12f, mut))
            box.addView(buttonRow(
                act("Edit") { editing = f.copy(aliases = f.aliases.toMutableList()); render() },
                act("Delete") {
                    AlertDialog.Builder(this).setTitle("Delete \"${f.title}\"?")
                        .setPositiveButton("Delete") { _, _ -> KnowledgeStore.delete(this, f.id); changed(); render() }
                        .setNegativeButton("Cancel", null).show()
                }
            ))
            root.addView(box, full(8))
        }
    }

    // ---------------- editor ----------------

    private fun renderEditor(f: Fact) {
        root.addView(title(if (f.title.isBlank()) "Add info" else "Edit info"))
        root.addView(header("Topic"))
        titleIn = input("e.g. Albert Einstein", f.title, false)
        root.addView(titleIn)
        root.addView(header("Other names (optional)"))
        aliasIn = input("e.g. Einstein, Albert", f.aliases.joinToString(", "), false)
        root.addView(aliasIn)
        root.addView(header("Information"))
        root.addView(text("Write or paste full sentences. Most important facts first.", 14f, mut))
        textIn = input("Albert Einstein was a German-born physicist…", f.text, true)
        root.addView(textIn, full(6))
        root.addView(buttonRow(
            act("Save") { saveEditor(f) },
            act("Cancel") { editing = null; render() }
        ), full(16))
    }

    private fun saveEditor(f: Fact) {
        val t = titleIn?.text?.toString()?.trim().orEmpty()
        val body = textIn?.text?.toString()?.trim().orEmpty()
        if (t.isEmpty()) { toast("Add a topic name."); return }
        if (body.isEmpty()) { toast("Add some information."); return }
        f.title = t
        f.text = body
        f.aliases.clear()
        f.aliases.addAll(aliasIn?.text?.toString().orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() })
        KnowledgeStore.upsert(this, f)
        changed()
        toast("JARVIS now knows about \"$t\".")
        editing = null
        render()
    }

    // ---------------- import ----------------

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/json", "application/octet-stream"))
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, PICK_FILE)
        } catch (_: Exception) {
            toast("No file picker found.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importUri(uri)
    }

    private fun importUri(uri: Uri) {
        try {
            val name = displayName(uri)
            val lower = name.lowercase()
            if (lower.endsWith(".pdf") || lower.endsWith(".docx") || lower.endsWith(".doc")) {
                toast("Use .txt, .md or .json. Copy the text from your document into a .txt file first.")
                return
            }
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: run { toast("Couldn't read the file."); return }
            if (bytes.size > 3_000_000) { toast("File is too big (max 3 MB)."); return }
            val content = String(bytes, Charsets.UTF_8)
            val facts = if (lower.endsWith(".json") || content.trimStart().startsWith("[") || content.trimStart().startsWith("{"))
                KnowledgeStore.importJson(content) else KnowledgeStore.importText(name, content)
            if (facts.isEmpty()) { toast("No information found in $name."); return }
            facts.forEach { KnowledgeStore.upsert(this, it) }
            changed()
            AlertDialog.Builder(this)
                .setTitle("Imported ${facts.size} topic(s)")
                .setMessage(facts.joinToString("\n") { "• " + it.title })
                .setPositiveButton("OK", null)
                .show()
            render()
        } catch (e: Exception) {
            toast("Import failed: ${e.message}")
        }
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "Imported"
        }
        return uri.lastPathSegment ?: "Imported"
    }

    // ---------------- tiny UI helpers ----------------

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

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

    private fun input(hintText: String, value: String, multi: Boolean) = EditText(this).apply {
        hint = hintText
        setText(value)
        setHintTextColor(mut)
        setTextColor(ink)
        textSize = 16f
        background = rounded(card)
        setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
        if (multi) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 8
            gravity = Gravity.TOP or Gravity.START
        } else {
            inputType = InputType.TYPE_CLASS_TEXT
        }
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
}
