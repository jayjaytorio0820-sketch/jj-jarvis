package com.jj.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/** One piece of knowledge Jay Jay gave JARVIS, e.g. "Albert Einstein". */
data class Fact(
    val id: String,
    var title: String,
    val aliases: MutableList<String>,
    var text: String
)

/**
 * JARVIS's offline knowledge base. Answers are taken from what Jay Jay imported:
 * it finds the best entry and reads back the most relevant sentences.
 */
object KnowledgeStore {

    private val STOP = setOf(
        "who", "what", "whats", "is", "was", "are", "were", "be", "been", "the", "a", "an", "of", "about",
        "tell", "me", "explain", "define", "describe", "do", "does", "did", "you", "know", "can", "could",
        "please", "give", "info", "information", "when", "where", "why", "how", "his", "her", "their",
        "its", "it", "he", "she", "they", "him", "them", "in", "on", "to", "and", "for", "with", "jarvis",
        "hey", "more", "some", "something", "i", "want", "need", "meaning", "definition", "that", "this",
        "which", "by", "at", "as", "from", "or", "so", "has", "have", "had", "not", "no", "yes", "my", "your"
    )
    private val PRONOUNS = setOf("he", "she", "it", "they", "his", "her", "him", "their", "them", "its")

    private fun file(ctx: Context) = File(ctx.filesDir, "knowledge.json")

    @Volatile private var cache: MutableList<Fact>? = null
    @Volatile var last: Fact? = null
    @Volatile var lastIndex: Int = 0

    fun load(ctx: Context): MutableList<Fact> {
        cache?.let { return it }
        val list = try { fromJsonArray(JSONArray(file(ctx).readText())) } catch (_: Exception) { mutableListOf() }
        cache = list
        return list
    }

    fun save(ctx: Context, list: MutableList<Fact>) {
        cache = list
        file(ctx).writeText(toJsonArray(list).toString())
    }

    /** Adds or replaces (same id, or same title). */
    fun upsert(ctx: Context, fact: Fact) {
        val list = load(ctx).toMutableList()
        val i = list.indexOfFirst { it.id == fact.id || it.title.equals(fact.title, ignoreCase = true) }
        if (i >= 0) list[i] = fact.copy(id = list[i].id) else list.add(0, fact)
        save(ctx, list)
    }

    fun delete(ctx: Context, id: String) = save(ctx, load(ctx).filter { it.id != id }.toMutableList())

    fun toJsonArray(list: List<Fact>): JSONArray {
        val arr = JSONArray()
        for (f in list) arr.put(JSONObject().apply {
            put("id", f.id); put("title", f.title); put("aliases", JSONArray(f.aliases)); put("text", f.text)
        })
        return arr
    }

    private fun fromJsonArray(arr: JSONArray): MutableList<Fact> {
        val out = mutableListOf<Fact>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title").ifBlank { o.optString("name") }.trim()
            val text = o.optString("text").ifBlank { o.optString("content").ifBlank { o.optString("info") } }.trim()
            if (title.isEmpty() || text.isEmpty()) continue
            val aliases = mutableListOf<String>()
            val a = o.opt("aliases")
            if (a is JSONArray) for (j in 0 until a.length()) a.optString(j).trim().takeIf { it.isNotEmpty() }?.let { aliases.add(it) }
            if (a is String) aliases.addAll(a.split(",").map { it.trim() }.filter { it.isNotEmpty() })
            out.add(Fact(o.optString("id").ifBlank { UUID.randomUUID().toString() }, title, aliases, text))
        }
        return out
    }

    // ---------- importing ----------

    /** .json: [{"title","aliases","text"}] or {"Title": "text", ...} */
    fun importJson(content: String): List<Fact> {
        val trimmed = content.trim()
        if (trimmed.startsWith("[")) return fromJsonArray(JSONArray(trimmed))
        val o = JSONObject(trimmed)
        val out = mutableListOf<Fact>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.optString(k).trim()
            if (k.isNotBlank() && v.isNotEmpty()) out.add(Fact(UUID.randomUUID().toString(), k.trim(), mutableListOf(), v))
        }
        return out
    }

    /**
     * .txt / .md: each "# Title" starts an entry; an optional "aliases: a, b" line may follow it.
     * A file with no headings becomes one entry named after the file.
     */
    fun importText(fileName: String, content: String): List<Fact> {
        val defaultTitle = fileName.substringBeforeLast(".").replace('_', ' ').replace('-', ' ').trim().ifBlank { "Note" }
        val out = mutableListOf<Fact>()
        var title: String? = null
        val aliases = mutableListOf<String>()
        val body = StringBuilder()

        fun flush() {
            val t = title ?: return
            val text = body.toString().trim()
            if (text.isNotEmpty()) out.add(Fact(UUID.randomUUID().toString(), t, aliases.toMutableList(), text))
            aliases.clear()
            body.setLength(0)
        }

        for (raw in content.replace("\r", "").split("\n")) {
            val l = raw.trim()
            when {
                l.startsWith("#") -> { flush(); title = l.trimStart('#').trim().ifBlank { defaultTitle } }
                title != null && body.isEmpty() && l.lowercase(Locale.US).startsWith("aliases:") ->
                    aliases.addAll(l.substringAfter(":").split(",").map { it.trim() }.filter { it.isNotEmpty() })
                l.isEmpty() -> if (body.isNotEmpty()) body.append(" ")
                else -> {
                    if (title == null) title = defaultTitle
                    body.append(l.trimStart('-', '*', '•').trim()).append(if (l.endsWith(".") || l.endsWith("!") || l.endsWith("?")) " " else ". ")
                }
            }
        }
        flush()
        return out
    }

    // ---------- answering ----------

    fun tokens(s: String): List<String> =
        s.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.length > 1 && it !in STOP }

    fun sentences(text: String): List<String> =
        text.replace(Regex("\\[\\d+]"), "").replace(Regex("\\s+"), " ").trim()
            .split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length > 1 }

    /** Most frequent useful words of an entry — used for Strict mode vocabulary. */
    fun keywords(f: Fact, max: Int = 40): List<String> =
        tokens(f.text).filter { it.length > 3 && it.none { c -> c.isDigit() } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(max).map { it.key }

    private fun close(a: String, b: String) = a == b || (a.length > 3 && b.length > 3 && textSimilarity(a, b) >= 0.8)

    /** Returns sentences to speak, or null if nothing in the knowledge base fits. */
    fun ask(ctx: Context, question: String): List<String>? {
        val facts = load(ctx)
        if (facts.isEmpty()) return null
        val rawWords = question.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.isNotBlank() }
        val q = tokens(question)

        var best: Fact? = null
        var bestScore = 0.0
        var bestName = 0.0
        for (f in facts) {
            var nameScore = 0.0
            for (n in listOf(f.title) + f.aliases) {
                val nt = tokens(n)
                if (nt.isEmpty()) continue
                val hit = nt.count { t -> q.any { close(it, t) } }
                nameScore = maxOf(nameScore, hit.toDouble() / nt.size)
            }
            val body = tokens(f.text).toSet()
            val overlap = if (q.isEmpty()) 0.0 else q.count { it in body }.toDouble() / q.size
            val score = nameScore * 2 + overlap
            if (score > bestScore) { bestScore = score; best = f; bestName = nameScore }
        }

        // "When was he born?" -> follow-up about the last topic
        val prev = last
        if (bestName == 0.0 && prev != null && rawWords.any { it in PRONOUNS }) {
            best = prev; bestScore = 2.0
        }
        val fact = best ?: return null
        if (bestScore < 0.9) return null

        val sents = sentences(fact.text)
        if (sents.isEmpty()) return null
        val nameToks = tokens(fact.title + " " + fact.aliases.joinToString(" ")).toSet()
        val extra = q.filter { it !in nameToks }

        last = fact
        if (extra.isEmpty()) {
            lastIndex = minOf(2, sents.size)
            return sents.take(2)
        }
        val ranked = sents.mapIndexed { i, s ->
            val st = tokens(s)
            i to extra.count { e -> st.any { w -> close(w, e) || (e.length > 4 && w.startsWith(e.take(5))) } }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(2).map { it.first }.sorted()
        if (ranked.isEmpty()) {
            lastIndex = minOf(2, sents.size)
            return sents.take(2)
        }
        lastIndex = ranked.last() + 1
        return ranked.map { sents[it] }
    }

    /** "Tell me more": the next two sentences of the last topic. */
    fun more(): List<String>? {
        val f = last ?: return null
        val s = sentences(f.text)
        if (lastIndex >= s.size) return emptyList()
        val r = s.subList(lastIndex, minOf(lastIndex + 2, s.size))
        lastIndex += r.size
        return r
    }
}
