package com.aitermux

import org.json.JSONObject

/**
 * Unified tool router: a structured registry generated from the same catalogue the model receives
 * ([toolsPrompt]), a table of common aliases, nearest-name suggestions for mistyped tools,
 * normalisation of model tool calls (alias resolution, top-level args merged into `args`,
 * string-encoded args parsed) and human-readable usage hints.
 */
data class ToolSpec(val name: String, val args: List<String>, val desc: String)

/** Common alternative names models invent, mapped to the real tool. */
private val TOOL_ALIASES: Map<String, String> = mapOf(
    "shell" to "termux_run", "exec" to "termux_run", "bash" to "termux_run", "run" to "termux_run", "command" to "termux_run",
    "cat" to "read_file", "read" to "read_file", "file_read" to "read_file", "readfile" to "read_file",
    "write" to "write_file", "create_file" to "write_file", "save_file" to "write_file", "file_write" to "write_file",
    "fetch" to "web_fetch", "http_get" to "web_fetch", "http" to "web_fetch", "get_url" to "web_fetch",
    "browse" to "web_browse", "open_url" to "web_browse", "webpage" to "web_browse", "browser" to "web_browse",
    "js" to "web_js", "eval" to "web_js",
    "search" to "web_search", "google" to "web_search",
    "scan" to "security_scan", "sec" to "security_scan",
    "bootstrap" to "auto_boot", "auto_bootstrap" to "auto_boot", "install_all" to "auto_boot", "setup_all" to "auto_boot",
    "kali" to "kali_run", "linux" to "kali_run",
    "pentest" to "pentest_setup", "pentest_stack" to "pentest_setup", "pentest_install" to "pentest_setup",
    "image" to "image_gen", "gen_image" to "image_gen", "draw" to "image_gen", "image_generate" to "image_gen",
    "video" to "make_video", "makevideo" to "make_video", "make_movie" to "make_video",
    "tts" to "speak", "say" to "speak", "voice" to "speak",
    "apk" to "apk_analyze", "apk_scan" to "apk_analyze",
    "memory" to "memory_search", "remember" to "memory_save", "note" to "memory_save",
    "todo" to "todo_add", "todos" to "todo_list",
    "artex" to "artex_api",
    "models" to "model_admin", "model" to "model_admin", "providers_admin" to "model_admin",
    "expert" to "expert_task", "plan" to "expert_task", "delegate" to "expert_task",
    "report" to "report_save", "scope" to "scope_set", "scope_add" to "scope_set",
    "updates" to "check_updates", "releases" to "latest_releases",
    "mail" to "mail_inbox", "email" to "mail_inbox", "inbox" to "inbox_status",
    "temp_mail" to "mail_new", "throwaway" to "mail_new",
    "skill" to "skill_learn", "learn" to "skill_learn",
    "key" to "key_status", "keys" to "key_status",
    "ask" to "ask_model", "subtask" to "ask_model",
    "clone" to "git_clone", "phone_control" to "phone", "mcp_tool" to "mcp",
    "template" to "scaffold", "new_project" to "scaffold", "starter" to "scaffold", "project" to "scaffold",
    "repo" to "repo_scan", "repo_search" to "repo_find", "grep" to "repo_find", "commit" to "repo_commit", "push" to "repo_push",
    "repo_auth" to "repo_auth", "gh_auth" to "repo_auth", "gh_status" to "repo_auth", "gh_login" to "repo_auth"
)

/** Parses the tool lines of any catalogue text into specs (pure — no Android dependencies, unit-testable). */
fun toolSpecsFrom(prompt: String): List<ToolSpec> {
    val out = ArrayList<ToolSpec>()
    for (ln in prompt.lines()) {
        if (!ln.startsWith("- ")) continue
        val body = ln.removePrefix("- ")
        val name = body.substringBefore(' ').substringBefore('{').trim()
        if (!Regex("^[a-z_][a-z0-9_]*$").matches(name)) continue
        val ob = body.indexOf('{')
        val cb = if (ob >= 0) body.indexOf('}', ob) else -1
        val brace = if (cb > ob) body.substring(ob + 1, cb) else ""
        val args = brace.split(',').map { it.trim().substringBefore(':').trim() }
            .filter { it.isNotEmpty() && it != "..." }
        val desc = if (cb > ob) body.substring(cb + 1).trimStart().removePrefix(":").trim() else body.substringAfter(':').trim()
        out.add(ToolSpec(name, args, desc))
    }
    return out
}

/** The live registry: one entry per tool line of the prompt the model actually receives. */
fun toolSpecs(): List<ToolSpec> = toolSpecsFrom(toolsPrompt())

/** "name {arg1, arg2}" — how to call a tool. */
fun toolUsage(name: String, catalog: List<ToolSpec> = toolSpecs()): String {
    val s = catalog.firstOrNull { it.name == name } ?: return name + " {}"
    return if (s.args.isEmpty()) name + " {}" else name + " {" + s.args.joinToString(", ") + "}"
}

private fun editDistance(a: String, b: String): Int {
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var prev = dp[0]
        dp[0] = i
        for (j in 1..b.length) {
            val tmp = dp[j]
            dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = tmp
        }
    }
    return dp[b.length]
}

/** Nearest real tool name for a mistyped one (alias first, then edit distance / containment). */
fun toolSuggest(name: String, catalog: List<ToolSpec> = toolSpecs()): String? {
    val n = name.lowercase().trim()
    val specs = catalog.map { it.name }
    if (n in specs) return n
    TOOL_ALIASES[n]?.let { if (it in specs) return it }
    return specs.filter { it.contains(n) || n.contains(it) }.maxByOrNull { minOf(it.length, n.length) }
        ?: specs.minByOrNull { editDistance(n, it) }?.takeIf { editDistance(n, it) <= 3 }
}

/** Normalises a raw tool call from a model: alias → real name, args merged/parsed. */
fun normalizeToolCall(j: JSONObject): Pair<String, JSONObject> {
    // "tool" names the tool; "name" only does so when "tool" is absent — otherwise it is a real
    // argument (scaffold {kind, name}), and dropping it would silently lose the value.
    val hasTool = j.has("tool") && j.optString("tool").isNotBlank()
    var name = (if (hasTool) j.optString("tool") else j.optString("name")).trim().lowercase()
    TOOL_ALIASES[name]?.let { name = it }
    val raw = j.opt("args") ?: j.opt("arguments") ?: j.opt("parameters")
    val args = when (raw) {
        is JSONObject -> JSONObject(raw.toString())
        is String -> runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        else -> JSONObject()
    }
    for (k in j.keys()) {
        if (k == "tool" || k == "args" || k == "arguments" || k == "parameters") continue
        if (k == "name" && !hasTool) continue
        if (!args.has(k)) args.put(k, j.get(k))
    }
    return name to args
}

/** Rejects a call that needs arguments but arrived empty (pure; runTool uses it). */
fun missingArgsMessage(name: String, args: JSONObject, catalog: List<ToolSpec> = toolSpecs()): String? {
    val sp = catalog.firstOrNull { it.name == name } ?: return null
    if (sp.args.isEmpty() || args.length() > 0) return null
    return "error: '$name' needs arguments. usage: " + toolUsage(name, catalog)
}

/** Bare (unfenced) prose allowed before a tool call before the reply is taken as plain text. */
private const val BARE_PREFIX_LIMIT = 60

/**
 * Index of the `}` closing the `{` at [start], skipping braces inside JSON strings; -1 when unbalanced.
 */
private fun matchingBrace(text: String, start: Int): Int {
    var depth = 0
    var inStr = false
    var esc = false
    var i = start
    while (i < text.length) {
        val c = text[i]
        if (inStr) {
            if (esc) esc = false
            else if (c == '\\') esc = true
            else if (c == '"') inStr = false
        } else when (c) {
            '"' -> inStr = true
            '{' -> depth++
            '}' -> { depth--; if (depth == 0) return i }
        }
        i++
    }
    return -1
}

/** Collects every top-level tool-call object in [text], skipping blobs that are not valid calls. */
private fun collectToolCalls(text: String, maxPrefix: Int, out: MutableList<JSONObject>) {
    var i = 0
    var lastEnd = 0
    while (i < text.length) {
        if (text[i] != '{') { i++; continue }
        val end = matchingBrace(text, i)
        if (end < 0) { i++; continue }
        val j = runCatching { JSONObject(text.substring(i, end + 1)) }.getOrNull()
        val prefix = text.substring(lastEnd, i).count { !it.isWhitespace() }
        if (j != null && (j.has("tool") || j.has("name")) && prefix <= maxPrefix) {
            out.add(j)
            lastEnd = end + 1
        }
        i = end + 1
    }
}

/**
 * Every tool-call object in a model reply, in order: fenced blocks first (no prefix limit inside a
 * fence), otherwise bare JSON after at most [BARE_PREFIX_LIMIT] characters of prose. Broken JSON is
 * skipped without hiding a valid call that follows it; nested objects are never reported twice.
 */
fun parseToolCalls(txt: String): List<JSONObject> {
    val s = txt.trim()
    if (s.isEmpty()) return emptyList()
    val out = ArrayList<JSONObject>()
    for (m in Regex("```([\\s\\S]*?)```").findAll(s)) collectToolCalls(m.groupValues[1], Int.MAX_VALUE, out)
    if (out.isNotEmpty()) return out
    collectToolCalls(s, BARE_PREFIX_LIMIT, out)
    return out
}

/** The text a thrown tool failure becomes for the model (never empty). */
fun toolErrorText(t: Throwable): String =
    "error: " + (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)

/** The message the model receives when it calls a tool that does not exist (pure; runTool uses it). */
fun unknownToolMessage(name: String, catalog: List<ToolSpec> = toolSpecs()): String {
    val sg = toolSuggest(name, catalog)
    return if (sg != null) "error: unknown tool '$name'. did you mean '$sg'? usage: " + toolUsage(sg, catalog)
    else "error: unknown tool '$name'. Call tools_list {} to see every tool with its arguments."
}

/** The one-line catalogue for the model's tools_list tool. */
fun toolsListText(filter: String = "", catalog: List<ToolSpec> = toolSpecs()): String {
    val f = filter.trim().lowercase()
    val specs = catalog.filter { f.isEmpty() || it.name.contains(f) || it.desc.lowercase().contains(f) }
    return specs.joinToString("\n") { toolUsage(it.name) + " — " + it.desc.take(110) }.ifBlank { "(no tool matches '" + filter + "')" }
}
