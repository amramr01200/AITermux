package com.aitermux

import android.util.Base64
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** The assistant's memory as one JSON snapshot (no API keys inside). */
fun snapshotJson(): String {
    val o = JSONObject().put("version", 1).put("time", System.currentTimeMillis())
    o.put("notes", JSONArray(Store.notes.toList()))
    val rec = JSONArray()
    for (r in Store.recipes) rec.put(JSONObject().put("name", r.name).put("install", r.install).put("start", r.start).put("port", r.port).put("check", r.check).put("notes", r.notes))
    o.put("recipes", rec)
    o.put("tasks", JSONObject(Store.taskStats.toMap()))
    o.put("inventory", Store.inventory)
    return o.toString()
}

private fun ghHeaders(tok: String) = mapOf("Authorization" to "Bearer $tok", "Accept" to "application/vnd.github+json", "Content-Type" to "application/json")
private const val GH_FILE = "aitermux-memory.json"

/** Uploads the snapshot to a (private) GitHub repository you own. */
suspend fun ghPush(): String = withContext(Dispatchers.IO) {
    runCatching {
        val tok = Store.tokens["gh_token"].orEmpty().trim()
        val repo = Store.tokens["gh_repo"].orEmpty().trim()
        if (tok.isBlank() || !repo.contains('/')) return@runCatching "✗ " + t("أدخل رمز GitHub واسم المستودع owner/name", "Enter the GitHub token and repository owner/name")
        val url = "https://api.github.com/repos/$repo/contents/$GH_FILE"
        val (gc, gb) = Api.callH("GET", url, ghHeaders(tok))
        val sha = if (gc == 200) JSONObject(gb).optString("sha") else ""
        val body = JSONObject().put("message", "AI+Termux memory snapshot").put("content", Base64.encodeToString(snapshotJson().toByteArray(), Base64.NO_WRAP))
        if (sha.isNotBlank()) body.put("sha", sha)
        val (pc, pb) = Api.callH("PUT", url, ghHeaders(tok), body.toString())
        if (pc in 200..299) "✓ GitHub: $repo" else "✗ GitHub HTTP $pc: " + pb.take(160)
    }.getOrElse { "✗ GitHub: " + (it.message ?: "") }
}

/** Restores notes and recipes from the GitHub snapshot (only what is missing locally). */
suspend fun ghPull(): String = withContext(Dispatchers.IO) {
    runCatching {
        val tok = Store.tokens["gh_token"].orEmpty().trim()
        val repo = Store.tokens["gh_repo"].orEmpty().trim()
        if (tok.isBlank() || !repo.contains('/')) return@runCatching "✗ " + t("أدخل رمز GitHub واسم المستودع", "Enter the GitHub token and repository")
        val (c, b) = Api.callH("GET", "https://api.github.com/repos/$repo/contents/$GH_FILE", ghHeaders(tok))
        if (c != 200) return@runCatching "✗ GitHub HTTP $c"
        val raw = String(Base64.decode(JSONObject(b).optString("content").replace("\n", ""), Base64.DEFAULT))
        val o = JSONObject(raw)
        var n = 0; var r = 0
        o.optJSONArray("notes")?.let { a -> for (i in 0 until a.length()) { val l = a.getString(i); val title = l.substringBefore('\u001F'); if (Store.notes.none { it.startsWith(title + "\u001F") }) { Store.notes.add(l); n++ } } }
        o.optJSONArray("recipes")?.let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); if (Store.recipes.none { it.name.equals(x.optString("name"), true) }) { Store.recipes.add(Recipe(uid(), x.optString("name"), x.optString("install"), x.optString("start"), x.optInt("port"), x.optString("check"), x.optString("notes"))); r++ } } }
        Store.saveRecipes()
        "✓ GitHub ← " + t("ملاحظات +", "notes +") + n + " " + t("وصفات +", "recipes +") + r
    }.getOrElse { "✗ GitHub: " + (it.message ?: "") }
}
