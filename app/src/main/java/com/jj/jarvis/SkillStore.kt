package com.jj.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * A skill Jay Jay taught JARVIS.
 * Steps are strings: "app:<package>|<label>", "say:<text>", "url:<address>", "wait:<seconds>", "cmd:<built-in command>".
 */
data class Skill(
    val id: String,
    var name: String,
    val triggers: MutableList<String>,
    val steps: MutableList<String>
) {
    companion object {
        fun blank(trigger: String? = null) = Skill(
            UUID.randomUUID().toString(), "",
            if (trigger.isNullOrBlank()) mutableListOf() else mutableListOf(trigger),
            mutableListOf()
        )
    }
}

/** Live hook used while recording trigger phrases: the listener sends what it heard here instead of running it. */
object TrainingBus {
    @Volatile var capture: ((String) -> Unit)? = null
    /** true = send exactly what was heard (used when training the wake word). */
    @Volatile var raw: Boolean = false
}

fun textSimilarity(a: String, b: String): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        val c = if (a[i - 1] == b[j - 1]) 0 else 1
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
    }
    return 1.0 - d[a.length][b.length].toDouble() / maxOf(a.length, b.length)
}

object SkillStore {
    private const val PREF = "jarvis_brain"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun key(s: String): String {
        val t = s.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(hey jarvis|jarvis|jervis|please)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return CommandProcessor.wordsToNumbers(t)
    }

    fun load(ctx: Context): MutableList<Skill> = try {
        fromJsonArray(JSONArray(prefs(ctx).getString("skills", "[]")))
    } catch (_: Exception) { mutableListOf() }

    fun save(ctx: Context, list: List<Skill>) {
        prefs(ctx).edit().putString("skills", toJsonArray(list).toString()).apply()
    }

    fun upsert(ctx: Context, skill: Skill) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == skill.id }
        if (i >= 0) list[i] = skill else list.add(0, skill)
        save(ctx, list)
    }

    fun delete(ctx: Context, id: String) = save(ctx, load(ctx).filter { it.id != id })

    fun toJsonArray(list: List<Skill>): JSONArray {
        val arr = JSONArray()
        for (s in list) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("triggers", JSONArray(s.triggers))
                put("steps", JSONArray(s.steps))
            })
        }
        return arr
    }

    fun fromJsonArray(arr: JSONArray): MutableList<Skill> {
        val out = mutableListOf<Skill>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Skill(
                    o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    o.optString("name"),
                    strings(o.optJSONArray("triggers")),
                    strings(o.optJSONArray("steps"))
                )
            )
        }
        return out
    }

    private fun strings(a: JSONArray?): MutableList<String> {
        val out = mutableListOf<String>()
        if (a != null) for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        return out
    }

    /** Best taught skill for what was heard, or null. */
    fun match(ctx: Context, heard: String): Skill? {
        val k = key(heard)
        if (k.isEmpty()) return null
        var best: Skill? = null
        var bestScore = 0.0
        for (sk in load(ctx)) for (tr in sk.triggers) {
            val tk = key(tr)
            if (tk.isEmpty()) continue
            val score = when {
                k == tk -> 1.0
                tk.split(" ").size >= 2 && " $k ".contains(" $tk ") -> 0.92
                else -> textSimilarity(k, tk)
            }
            if (score > bestScore) { bestScore = score; best = sk }
        }
        return if (bestScore >= 0.8) best else null
    }

    // ----- strict mode -----

    fun strict(ctx: Context): Boolean = prefs(ctx).getBoolean("strict", false)

    fun setStrict(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("strict", on).apply()

    // ----- wake word -----

    val DEFAULT_WAKE = listOf("jarvis", "jervis", "travis", "jarvi")

    fun wakePhrases(ctx: Context): MutableList<String> = try {
        val saved = strings(JSONArray(prefs(ctx).getString("wake", "[]")))
        (saved + DEFAULT_WAKE).distinct().toMutableList()
    } catch (_: Exception) { DEFAULT_WAKE.toMutableList() }

    fun trainedWake(ctx: Context): MutableList<String> = try {
        strings(JSONArray(prefs(ctx).getString("wake", "[]")))
    } catch (_: Exception) { mutableListOf() }

    fun addWake(ctx: Context, phrase: String) {
        val p = key(phrase)
        if (p.length < 4) return
        val list = trainedWake(ctx)
        if (p !in list) list.add(p)
        prefs(ctx).edit().putString("wake", JSONArray(list).toString()).apply()
    }

    fun removeWake(ctx: Context, phrase: String) {
        val list = trainedWake(ctx)
        list.remove(phrase)
        prefs(ctx).edit().putString("wake", JSONArray(list).toString()).apply()
    }

    /**
     * If the heard text contains a wake phrase, returns what came after it ("" if nothing).
     * Returns null when no wake phrase was heard.
     */
    fun afterWake(ctx: Context, heard: String): String? {
        val words = heard.lowercase(Locale.US).replace(Regex("[^a-z0-9' ]"), " ").split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        var bestEnd = -1
        var bestScore = 0.0
        for (phrase in wakePhrases(ctx)) {
            val pw = phrase.split(" ").filter { it.isNotBlank() }
            if (pw.isEmpty() || pw.size > words.size) continue
            val target = pw.joinToString(" ")
            for (start in 0..(words.size - pw.size)) {
                val window = words.subList(start, start + pw.size).joinToString(" ")
                val score = if (window == target) 1.0 else textSimilarity(window, target)
                if (score > bestScore || (score == bestScore && start + pw.size > bestEnd)) {
                    bestScore = score
                    bestEnd = start + pw.size
                }
            }
        }
        if (bestScore < 0.78 || bestEnd < 0) return null
        return words.drop(bestEnd).joinToString(" ").trim()
    }

    // ----- commands JARVIS didn't understand -----

    fun unknown(ctx: Context): MutableList<String> = try {
        strings(JSONArray(prefs(ctx).getString("unknown", "[]")))
    } catch (_: Exception) { mutableListOf() }

    fun addUnknown(ctx: Context, text: String) {
        val list = unknown(ctx)
        list.remove(text)
        list.add(0, text)
        while (list.size > 25) list.removeAt(list.size - 1)
        prefs(ctx).edit().putString("unknown", JSONArray(list).toString()).apply()
    }

    fun removeUnknown(ctx: Context, text: String) {
        val list = unknown(ctx)
        list.remove(text)
        prefs(ctx).edit().putString("unknown", JSONArray(list).toString()).apply()
    }
}
