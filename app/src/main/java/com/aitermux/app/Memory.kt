package com.aitermux

import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONObject

private const val SEP = "\u001F"

/** Personal knowledge base: methods the assistant learned (from chats or the web). Synced to Supabase `memory`. */
object Memory {
    data class Note(val ts: Long, val title: String, val body: String, val source: String)

    fun all(): List<Note> = Store.notes.mapNotNull { l ->
        val p = l.split(SEP)
        if (p.size < 4) null else Note(p[3].toLongOrNull() ?: 0L, p[0], p[1], p[2])
    }

    fun add(title: String, body: String, source: String = "") {
        val tt = title.replace(SEP, " ").trim().take(120).ifBlank { "note" }
        Store.notes.removeAll { it.startsWith(tt + SEP) }
        Store.notes.add(tt + SEP + body.replace(SEP, " ").take(1800) + SEP + source.replace(SEP, " ").take(300) + SEP + System.currentTimeMillis())
        while (Store.notes.size > 300) Store.notes.removeAt(0)
        Store.saveRecipes()
    }

    private val SECRET = Regex("(?i)(sk-[a-z0-9]{10,}|api[_-]?key|password|passwd|secret|bearer\\s+[a-z0-9._-]{12,}|gsk_|nvapi-|ghp_|xox[bp]-|AIza[0-9A-Za-z_-]{20,})")

    /** Keeps a short note of useful successful exchanges (code / design / reasoning / tool use); never when it looks like it contains a secret. */
    fun autoLearn(req: String, reply: String, task: String) {
        if (reply.length < 200 || SECRET.containsMatchIn(req + reply)) return
        if (task !in setOf("code", "design", "reason") && !reply.startsWith("🧰")) return
        add("[" + task + "] " + req.take(80), reply.take(900), "auto " + Store.lastRoute)
    }

    /** The notes most related to [q] (simple keyword overlap). */
    fun recall(q: String, k: Int = 3): List<String> {
        val words = Regex("[\\p{L}\\p{N}_]{3,}").findAll(q.lowercase()).map { it.value }.toSet()
        if (words.isEmpty()) return emptyList()
        return all().map { n -> n to words.count { w -> w in (n.title + " " + n.body).lowercase() } }
            .filter { it.second >= 2 }.sortedByDescending { it.second }.take(k).map { "• " + it.first.title + ": " + it.first.body.take(500) }
    }
}

private fun stripHtml(s: String) = s.replace(Regex("(?s)<pre[^>]*>(.*?)</pre>"), "\n```\n$1\n```\n").replace(Regex("<[^>]+>"), "")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")

/** Looks a programming question up on Stack Overflow (official API), has a model distil a reusable method, and stores it. */
suspend fun webLearn(act: MainActivity, query: String): String {
    val answers = withContext(Dispatchers.IO) {
        runCatching {
            val q = java.net.URLEncoder.encode(query, "UTF-8")
            val (c1, b1) = Api.call("GET", "https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance&q=$q&accepted=True&site=stackoverflow&pagesize=3")
            if (c1 !in 200..299) return@runCatching "ERR HTTP $c1"
            val items = JSONObject(b1).optJSONArray("items") ?: return@runCatching "ERR no results"
            if (items.length() == 0) return@runCatching "ERR no results"
            val ids = (0 until items.length()).joinToString(";") { items.getJSONObject(it).optLong("question_id").toString() }
            val links = (0 until items.length()).joinToString(" ") { items.getJSONObject(it).optString("link") }
            val (c2, b2) = Api.call("GET", "https://api.stackexchange.com/2.3/questions/$ids/answers?order=desc&sort=votes&site=stackoverflow&filter=withbody&pagesize=6")
            if (c2 !in 200..299) return@runCatching "ERR HTTP $c2"
            val arr = JSONObject(b2).optJSONArray("items") ?: return@runCatching "ERR no answers"
            val seen = HashSet<Long>(); val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (seen.add(o.optLong("question_id"))) sb.append("Answer ${seen.size}:\n").append(stripHtml(o.optString("body")).take(1500)).append("\n\n")
            }
            links + "\u0000" + sb.toString()
        }.getOrElse { "ERR " + (it.message ?: "") }
    }
    if (answers.startsWith("ERR")) return "✗ " + answers.removePrefix("ERR").trim()
    val links = answers.substringBefore('\u0000'); val text = answers.substringAfter('\u0000')
    val prompt = "From these Stack Overflow answers about \"$query\", write one concise reusable method: the key steps and a short code example. Answer in the language of the question. Do not invent facts that are not supported by the answers.\n\n$text"
    val res = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "summary")
    val note = res.getOrElse { return "✗ " + (it.message ?: "") }
    Memory.add(query, note, links)
    return "✓ " + t("حُفظت الطريقة في ذاكرتك: ", "Method saved to your memory: ") + query
}
