package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private fun stripPage(html: String): String = html
    .replace(Regex("(?s)<(script|style|nav|footer|header)[^>]*>.*?</\\1>"), " ")
    .replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .replace(Regex("\\s+"), " ").trim()

/** Reads a public web page as plain text (local / private addresses are blocked). */
suspend fun webFetch(url: String): String = withContext(Dispatchers.IO) {
    runCatching {
        val u = url.trim()
        if (!u.startsWith("http")) return@runCatching "error: only http(s) URLs are allowed"
        val host = u.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
        if (host == "localhost" || host == "0.0.0.0" || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("172.") || host.endsWith(".local"))
            return@runCatching "error: local addresses are blocked"
        val (code, body) = Api.call("GET", u)
        if (code !in 200..299) "error: HTTP $code" else stripPage(body).take(6000)
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Searches official public APIs: Wikipedia (wiki), GitHub repositories (github), Stack Overflow questions (so). */
suspend fun webSearch(query: String, source: String): String = withContext(Dispatchers.IO) {
    runCatching {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        when (source.lowercase()) {
            "github" -> {
                val (c, b) = Api.callH("GET", "https://api.github.com/search/repositories?q=$q&sort=stars&per_page=6", mapOf("Accept" to "application/vnd.github+json"))
                if (c !in 200..299) return@runCatching "error: HTTP $c"
                val a = JSONObject(b).optJSONArray("items") ?: JSONArray()
                (0 until a.length()).joinToString("\n") { val o = a.getJSONObject(it); "• " + o.optString("full_name") + " ★" + o.optInt("stargazers_count") + " — " + o.optString("description").take(100) + " " + o.optString("html_url") }.ifBlank { "(no results)" }
            }
            "so" -> {
                val (c, b) = Api.call("GET", "https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance&q=$q&site=stackoverflow&pagesize=6")
                if (c !in 200..299) return@runCatching "error: HTTP $c"
                val a = JSONObject(b).optJSONArray("items") ?: JSONArray()
                (0 until a.length()).joinToString("\n") { val o = a.getJSONObject(it); "• " + o.optString("title") + " " + o.optString("link") }.ifBlank { "(no results)" }
            }
            else -> {
                val lang = if (query.any { it in '\u0600'..'\u06FF' }) "ar" else "en"
                val (c, b) = Api.call("GET", "https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&format=json&srlimit=5&utf8=1")
                if (c !in 200..299) return@runCatching "error: HTTP $c"
                val a = JSONObject(b).optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
                (0 until a.length()).joinToString("\n") { val o = a.getJSONObject(it); "• " + o.optString("title") + ": " + o.optString("snippet").replace(Regex("<[^>]+>"), "") + " https://$lang.wikipedia.org/wiki/" + o.optString("title").replace(' ', '_') }.ifBlank { "(no results)" }
            }
        }
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Creates or overwrites a file after showing the owner a diff; a .bak copy is kept. */
suspend fun writeFileTool(act: MainActivity, path: String, content: String): String {
    if (path.isBlank()) return "error: path is empty"
    if (content.length > 80000) return "error: content is larger than 80KB"
    val p = path.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")
    val old = Termux.execWait(act, "f=\"§P\"; if [ -f \"§f\" ]; then head -c 60001 \"§f\"; else echo __MISSING__; fi".replace("§P", p).replace('§', '$'), 30000)?.second ?: ""
    val exists = old.trim() != "__MISSING__"
    val diff = if (exists) lineDiff(old.lines(), content.lines()).take(30).joinToString("\n")
        else "(" + t("ملف جديد", "new file") + ", " + content.lines().size + " " + t("سطر", "lines") + ")\n" + content.take(500)
    val d = CompletableDeferred<Boolean>()
    Store.confirm = Pair(t("كتابة الملف ", "Write file ") + path + "\n" + diff, d)
    val ok = withTimeoutOrNull(120000) { d.await() } ?: false
    Store.confirm = null
    if (!ok) return "the owner declined the write"
    val b64 = android.util.Base64.encodeToString(content.toByteArray(), android.util.Base64.NO_WRAP)
    Termux.execWait(act, "mkdir -p ~/.aitermux && : > ~/.aitermux/edit.b64", 20000)
    for (chunk in b64.chunked(50000)) Termux.execWait(act, "echo $chunk >> ~/.aitermux/edit.b64", 30000)
    val ts = System.currentTimeMillis()
    val cmd = "f=\"§P\"; mkdir -p \"§(dirname \"§f\")\"; if [ -f \"§f\" ]; then cp \"§f\" \"§f.bak.$ts\"; fi; base64 -d ~/.aitermux/edit.b64 > \"§f\" && echo WROTE".replace("§P", p).replace('§', '$')
    val x = Termux.execWait(act, cmd, 30000)
    return if (x != null && x.second.contains("WROTE")) { logCmd("write_file $path", 0, "ok"); "written" + (if (exists) " (backup .bak.$ts)" else "") } else "error: write failed " + (x?.second ?: "").takeLast(120)
}
