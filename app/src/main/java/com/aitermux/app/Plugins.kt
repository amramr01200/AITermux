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

/** Splits a SKILL.md's YAML-ish frontmatter (--- name: ... description: ... ---) from its markdown body.
 * Real Skill files (Claude Code, OpenCode, OpenClaw/ClawHub...) all use this same simple format. */
private fun parseSkillMd(raw: String): Triple<String, String, String>? {
    if (!raw.trimStart().startsWith("---")) return null
    val body = raw.trimStart().removePrefix("---")
    val end = body.indexOf("\n---")
    if (end < 0) return null
    val front = body.substring(0, end)
    val rest = body.substring(end + 4).trimStart('\n', '\r')
    fun field(k: String) = Regex("(?m)^$k\\s*:\\s*(.+)$").find(front)?.groupValues?.get(1)?.trim()?.trim('"', '\'')
    val name = field("name") ?: return null
    val desc = field("description") ?: ""
    return Triple(name, desc, rest)
}

/** Finds every SKILL.md anywhere in a GitHub repo (any depth) via its file tree, and imports each as a plugin:
 * the frontmatter's name/description plus the instructions body become the skill text the model reads.
 * This is the real, general "Skill" format used by Claude Code, OpenCode and OpenClaw's ClawHub marketplace —
 * importing this way only ever pulls in instructions text, never OpenClaw's own agent runtime or gateway. */
suspend fun importSkillRepo(repo: String): String = withContext(Dispatchers.IO) {
    runCatching {
        val r = repo.trim().removePrefix("https://github.com/").removeSuffix("/").removeSuffix(".git")
        val (ic, ib) = Api.callH("GET", "https://api.github.com/repos/$r", mapOf("Accept" to "application/vnd.github+json"))
        if (ic != 200) return@runCatching "✗ " + t("تعذّر الوصول للمستودع (HTTP $ic)", "Could not reach the repository (HTTP $ic)")
        val branch = JSONObject(ib).optString("default_branch", "main")
        val (tc, tb) = Api.callH("GET", "https://api.github.com/repos/$r/git/trees/$branch?recursive=1", mapOf("Accept" to "application/vnd.github+json"))
        if (tc != 200) return@runCatching "✗ " + t("تعذّرت قراءة ملفات المستودع (HTTP $tc)", "Could not list repository files (HTTP $tc)")
        val tree = JSONObject(tb).optJSONArray("tree") ?: JSONArray()
        var n = 0
        for (i in 0 until tree.length()) {
            val path = tree.getJSONObject(i).optString("path")
            if (!path.endsWith("SKILL.md", ignoreCase = true)) continue
            val (fc, fb) = Api.callH("GET", "https://raw.githubusercontent.com/$r/$branch/$path", emptyMap())
            if (fc != 200) continue
            val parsed = parseSkillMd(fb) ?: continue
            savePlugin(Plug(parsed.first, "1.0", (parsed.second + "\n\n" + parsed.third).trim(), ""))
            n++
        }
        if (n > 0) "✓ " + t("استُوردت ", "Imported ") + n + " " + t("مهارة من ", "skill(s) from ") + r
        else "✗ " + t("لم أجد أي SKILL.md في هذا المستودع", "No SKILL.md found in this repository")
    }.getOrElse { "✗ " + (it.message ?: "") }
}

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
