package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONObject

private fun toolsPrompt(): String = """You can use tools. To use one, reply with ONLY a JSON object: {"tool":"<name>","args":{...}} and nothing else. You will receive the result and may call another tool. When you have the final answer, reply normally without JSON.
Tools:
- termux_run {command}: run a shell command in Termux (the owner approves risky ones).
- recipe {name, step: install|start|check}: run a saved tool recipe.
- list_recipes {}: saved tools, their ports and notes.
- read_file {path}: read a text file (first 4000 characters).
- memory_search {query}; memory_save {title, body}: the owner's knowledge notes.
- inventory {}: installed Android apps and Termux packages.
- providers {}: AI providers, models that work and why others do not.
- ask_model {task: code|design|reason|translate|summary|chat, prompt}: delegate a sub-task to the best model for that task.
- web_learn {query}: learn a programming method from Stack Overflow and save it.
- web_fetch {url}: read a public web page as text.
- web_search {query, source: wiki|github|so}: search Wikipedia, GitHub repositories or Stack Overflow.
- write_file {path, content}: create or overwrite a file in Termux (the owner sees a diff first; a .bak copy is kept).
- todo_add {text}; todo_list {}; todo_done {id}: the owner's task list.
- git_clone {url, path}: clone a git repository into Termux.
- raptor_scan {mode: scan|agentic, path}: run RAPTOR's security scanner (Semgrep, +LLM validation with "agentic") on a path you own or are authorised to test. Always confirmed by the owner; slow.
- phone {goal}: operate the phone through the accessibility service (asks the owner first).
- mcp {server, tool, args}: call a tool on a connected MCP server.
MCP tools available:
""" + Mcp.toolListForPrompt().ifBlank { "(none connected)" }

private fun parseToolCall(txt: String): JSONObject? {
    val a = txt.indexOf('{'); val b = txt.lastIndexOf('}')
    if (a < 0 || b <= a || txt.substring(0, a).trim().length > 40) return null
    val j = runCatching { JSONObject(txt.substring(a, b + 1)) }.getOrNull() ?: return null
    return if (j.has("tool")) j else null
}

/** Runs one built-in tool and returns its text result. */
suspend fun runTool(act: MainActivity, name: String, args: JSONObject): String {
    return runCatching {
        when (name) {
            "termux_run" -> {
                val cmd = args.optString("command")
                if (cmd.isBlank()) return@runCatching "error: command is empty"
                if (!allowCmd(cmd)) return@runCatching "the owner declined this command"
                val x = Termux.execWait(act, cmd, 120000)
                if (x == null) { logCmd(cmd, -1, "no reply"); "error: no reply from Termux" }
                else { logCmd(cmd, x.first, x.second.takeLast(160)); "exit ${x.first}\n" + x.second.takeLast(1500) }
            }
            "recipe" -> {
                val r = Store.recipes.firstOrNull { it.name.equals(args.optString("name"), true) } ?: return@runCatching "error: no recipe named '${args.optString("name")}'"
                runRecipe(act, r, args.optString("step", "check"))
            }
            "list_recipes" -> Store.recipes.joinToString("\n") { it.name + (if (it.port > 0) " :${it.port}" else "") + (if (it.notes.isNotBlank()) " — " + it.notes.take(80) else "") }.ifBlank { "(none)" }
            "read_file" -> {
                val p = args.optString("path").let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")
                val x = Termux.execWait(act, "f=\"§P\"; if [ -f \"§f\" ]; then head -c 4000 \"§f\"; else echo 'file not found'; fi".replace("§P", p).replace('§', '$'), 30000)
                x?.second ?: "error: no reply from Termux"
            }
            "memory_search" -> Memory.recall(args.optString("query"), 5).joinToString("\n").ifBlank { "(no related notes)" }
            "memory_save" -> { Memory.add(args.optString("title"), args.optString("body"), "assistant"); "saved" }
            "inventory" -> Store.inventory.ifBlank { "(not scanned yet: ask the owner to run the programs scan)" }.take(3500)
            "providers" -> Store.provs.joinToString("\n") { p ->
                val ok = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
                p.name + ": " + p.models.size + " models, $ok worked" + (Store.provState[p.id]?.let { " [" + Health.label(it.substringBefore('|')) + "]" } ?: "")
            }
            "ask_model" -> autoCall(act, listOf(Msg("user", args.optString("prompt"))), emptyList(), args.optString("task", "chat").ifBlank { "chat" }).fold({ it.take(3000) + "\n[" + Store.lastRoute + "]" }, { "error: " + (it.message ?: "") })
            "web_learn" -> webLearn(act, args.optString("query"))
            "web_fetch" -> webFetch(args.optString("url"))
            "raptor_scan" -> runRaptor(act, args.optString("mode", "scan"), args.optString("path"))
            "todo_add" -> { addTodo(args.optString("text")); "added" }
            "todo_list" -> todosForPrompt()
            "todo_done" -> { toggleTodo(args.optString("id")); "ok" }
            "git_clone" -> {
                val url = args.optString("url"); val path = args.optString("path").ifBlank { url.substringAfterLast('/').removeSuffix(".git") }
                val x = Termux.execWait(act, "git clone --depth 1 \"$url\" \"$path\" 2>&1 | tail -n 15", 300000)
                x?.second ?: "error: no reply from Termux"
            }
            "web_search" -> webSearch(args.optString("query"), args.optString("source", "wiki"))
            "write_file" -> writeFileTool(act, args.optString("path"), args.optString("content"))
            "phone" -> {
                if (!allowPhone(args.optString("goal"))) "the owner declined phone control"
                else { runAgent(act, args.optString("goal")); Store.agentLog.takeLast(6).joinToString("\n") }
            }
            "mcp" -> Mcp.call(args.optString("server"), args.optString("tool"), args.optJSONObject("args") ?: JSONObject())
            else -> "error: unknown tool '$name'"
        }
    }.getOrElse { "error: " + (it.message ?: "") }
}

private suspend fun allowPhone(goal: String): Boolean {
    val d = CompletableDeferred<Boolean>()
    Store.confirm = Pair(t("السماح للمساعد بتشغيل المتحكم على الهاتف: ", "Let the assistant operate the phone: ") + goal, d)
    val ok = withTimeoutOrNull(120000) { d.await() } ?: false
    Store.confirm = null
    return ok
}

/** Lets any model use the app's tools: it asks for a tool in JSON, the app runs it, and the result goes back (max 6 steps). */
suspend fun toolLoop(act: MainActivity, h: List<Msg>, call: suspend (List<Msg>) -> Result<String>): Result<String> {
    runCatching { Mcp.ensureLoaded() }
    val sys = (h.firstOrNull { it.role == "system" }?.text ?: "") + "\n\n" + toolsPrompt()
    val msgs = ArrayList<Msg>()
    msgs.add(Msg("system", sys)); msgs.addAll(h.filter { it.role != "system" })
    val used = ArrayList<String>()
    var last = ""
    for (step in 1..6) {
        val res = call(msgs)
        val txt = res.getOrElse { return res }
        val j = parseToolCall(txt) ?: return Result.success((if (used.isNotEmpty()) "🧰 " + used.joinToString(" → ") + "\n\n" else "") + txt)
        val name = j.optString("tool")
        used.add(name)
        val out = runTool(act, name, j.optJSONObject("args") ?: JSONObject()).take(3000)
        last = out
        msgs.add(Msg("assistant", txt))
        msgs.add(Msg("user", "[tool result: $name]\n$out\n\nCall another tool if needed, otherwise give the final answer."))
    }
    return Result.success("🧰 " + used.joinToString(" → ") + "\n\n" + t("وصلتُ إلى حد الأدوات دون إجابة نهائية. آخر نتيجة:\n", "Tool step limit reached. Last result:\n") + last.take(800))
}
