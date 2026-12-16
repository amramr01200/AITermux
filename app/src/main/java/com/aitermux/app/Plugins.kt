package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private const val SEP = "\u001F"

/** A user-authored "skill": tells the model how to use one of the app's existing tools (MCP server, recipe...). */
data class Plug(val name: String, val version: String, val skill: String, val tool: String)

fun plugins(): List<Plug> = Store.plugins.mapNotNull { l -> val p = l.split(SEP); if (p.size >= 4) Plug(p[0], p[1], p[2], p[3]) else null }

fun savePlugin(p: Plug) {
    Store.plugins.removeAll { it.startsWith(p.name + SEP) }
    Store.plugins.add(p.name + SEP + p.version + SEP + p.skill.replace(SEP, " ") + SEP + p.tool)
    Store.saveRecipes()
}

/** Slash commands: "/name" at the start of a message expands to its saved template; "/plu name" injects a plugin's skill text. */
fun expandSlash(text: String): Pair<String, String> {
    val t2 = text.trim()
    if (!t2.startsWith("/")) return text to ""
    val firstWord = t2.substringBefore(' ')
    val name = firstWord.removePrefix("/")
    if (name == "plu") {
        val target = t2.substringAfter(' ', "").trim()
        val plug = plugins().firstOrNull { it.name.equals(target, true) }
        return if (plug == null) text to "" else {
            val rest = t2.substringAfter(' ', "").substringAfter(' ', "")
            (rest.ifBlank { t("استخدم الإضافة: ", "Use the plugin: ") + target }) to
                ("[plugin: ${plug.name} v${plug.version}]\n${plug.skill}\n(tool: ${plug.tool})")
        }
    }
    val cmd = Store.slashCmds[name] ?: return text to ""
    val arg = t2.substringAfter(' ', "")
    return cmd.replace("{text}", arg).ifBlank { text } to ""
}

fun slashHelp(): String = (listOf("/plu <name> [text] — " + t("استخدام إضافة", "use a plugin")) +
    Store.slashCmds.keys.sorted().map { "/" + it } + plugins().map { "/plu " + it.name }).joinToString("\n")

/** Imports plugin manifests (JSON files with name/version/skill/tool) from a GitHub repository's root or /plugins folder. */
suspend fun importPluginRepo(repo: String): String = withContext(Dispatchers.IO) {
    runCatching {
        val r = repo.trim().removePrefix("https://github.com/").removeSuffix("/").removeSuffix(".git")
        for (dir in listOf("plugins", "")) {
            val (c, b) = Api.callH("GET", "https://api.github.com/repos/$r/contents/$dir", mapOf("Accept" to "application/vnd.github+json"))
            if (c != 200) continue
            val arr = JSONArray(b); var n = 0
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                if (!f.optString("name").endsWith(".json")) continue
                val (fc, fb) = Api.callH("GET", f.optString("download_url"), emptyMap())
                if (fc != 200) continue
                val j = runCatching { JSONObject(fb) }.getOrNull() ?: continue
                savePlugin(Plug(j.optString("name").ifBlank { f.optString("name").removeSuffix(".json") }, j.optString("version", "1.0"), j.optString("skill"), j.optString("tool")))
                n++
            }
            if (n > 0) return@runCatching "✓ " + t("استُوردت ", "Imported ") + n + " plugin(s)"
        }
        "✗ " + t("لم أجد ملفات JSON للإضافات في هذا المستودع (plugins/*.json)", "No plugin JSON files found in this repo (plugins/*.json)")
    }.getOrElse { "✗ " + (it.message ?: "") }
}
