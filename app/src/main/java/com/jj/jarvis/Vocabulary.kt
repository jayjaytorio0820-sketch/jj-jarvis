package com.jj.jarvis

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import java.util.Locale

/**
 * Strict mode: JARVIS only listens for words it can actually use
 * (commands, your apps, your skills, your knowledge topics). Fewer choices = fewer mistakes.
 */
object Vocabulary {

    private const val BASE = """
        hey jarvis open launch start run go to show me set an a alarm alarms for at in timer minutes minute
        hours hour seconds second search find look up play watch on youtube google what time is it the date
        day today today's battery flashlight torch turn on off switch enable disable volume up down louder
        quieter lower mute unmute max maximum full min minimum lowest highest percent brightness brighter
        dimmer next previous last song track skip pause resume music stop home back recent recents apps app
        notifications notification panel quick settings control center lock screen tablet device take
        screenshot shot scroll split wifi wi fi bluetooth display sound accessibility help commands thank you
        thanks who are your name hello hi there wake listening goodbye bye sleep shut yourself half quarter
        past after before am pm morning evening afternoon tonight night noon midnight oh o'clock and my
        tell about explain define describe meaning when where why how was were did does do know more
        continue born died die live lived from known famous invent invented discover discovered theory
        work worked wife husband children age old first year history why which whose he she they his her
        their its please can could would
    """

    private const val NUMBERS = """
        zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen
        sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred
    """

    fun grammar(ctx: Context): String {
        val words = LinkedHashSet<String>()
        fun addAll(s: String) {
            s.lowercase(Locale.US).replace(Regex("[^a-z' ]"), " ").split(" ")
                .map { it.trim('\'') }.filter { it.isNotBlank() }.forEach { words.add(it) }
        }
        addAll(BASE)
        addAll(NUMBERS)
        SkillStore.wakePhrases(ctx).forEach { addAll(it) }
        SkillStore.load(ctx).forEach { s -> s.triggers.forEach { addAll(it) } }
        try {
            val pm = ctx.packageManager
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .forEach { addAll(it.loadLabel(pm).toString()) }
        } catch (_: Exception) {}
        KnowledgeStore.load(ctx).forEach { f ->
            addAll(f.title)
            f.aliases.forEach { addAll(it) }
            KnowledgeStore.keywords(f).forEach { addAll(it) }
        }
        words.add("o'clock")
        val arr = JSONArray()
        words.forEach { arr.put(it) }
        arr.put("[unk]")
        return arr.toString()
    }

    fun count(ctx: Context): Int = JSONArray(grammar(ctx)).length() - 1
}
