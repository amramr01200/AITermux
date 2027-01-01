package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONObject

fun toolsPrompt(): String = """You can use tools. To use one, reply with ONLY a JSON object: {"tool":"<name>","args":{...}} and nothing else. You will receive the result and may call another tool. When you have the final answer, reply normally without JSON.
Tools:
- provision_all {groups, force}: install EVERYTHING the app knows — Termux packages, python libraries, node packages, the free AI agents (opencode, claude, codex, gemini, kilo, aider, llm, ollama) and the Go security tools — then save each one to the library so nothing is ever downloaded twice, inventory the environment, register the free models and sync the brain. Returns a full report of what worked and, for anything that failed, the exact command that fixes it. groups: core,dev,sec,python,node,ai,media (empty = all).
- provision_status {}: how many items are installed, how many failed, and the fixing command for each failure.
- termux_run {command}: run a shell command in Termux (the owner approves risky ones).
- recipe {name, step: install|start|check}: run a saved tool recipe.
- auto_boot {}: install and start every built-in tool now (reverse-engineering, security scanners, Kali with nmap/sqlmap/caido-cli, Ollama + a small local model), start the local servers and create the cloud brain space.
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
- scaffold {kind, name}: create a ready-to-run starter project in ~/proj/<name> — kind is html, python, node or android — with its README. Every file write is confirmed by the owner.
- todo_add {text}; todo_list {}; todo_done {id}: the owner's task list.
- git_clone {url, path}: clone a git repository into Termux.
- repo_scan {path}: inspect a cloned repository — branch, remote, last commits, working-tree changes, file count, tree, languages, README. Run it right after git_clone and before any edit.
- repo_find {path, query}: search text inside a cloned repository (40 hits).
- repo_edit {path, file, find, replace, all}: literal text replacement in one file of the repository; the owner confirms the diff before it is written.
- repo_diff {path}: working-tree diff of the repository (stat + patch).
- repo_commit {path, message}: stage everything and commit locally (owner confirms); does not push.
- repo_push {path}: push the current branch — needs a credential stored in Termux; reports exactly what git printed.
- repo_auth {}: safe read-only check of the GitHub CLI sign-in (gh auth status) before opening a private repository; says clearly what to run when the token is missing. No token is ever printed or saved.
- raptor_scan {mode: scan|agentic, path}: run RAPTOR's security scanner (Semgrep, +LLM validation with "agentic") on a path you own or are authorised to test. Always confirmed by the owner; slow.
- phone {goal}: operate the phone through the accessibility service (asks the owner first).
- mcp {server, tool, args}: call a tool on a connected MCP server.
- mail_address {}: the temporary address the app is currently using, and which service it came from.
- inbox_status {}: every temporary inbox (instanttempemail, mohmol, Guerrilla) with address, likely verification codes, links and text.
- inbox_clear {}: clear the captured inbox text of the web-based services.
- mail_new {}: create or open a temporary address (Guerrilla over its API, or the instanttempemail/mohmol page) and return it.
- mail_wait_code {pattern, timeout}: wait until a verification code or confirmation link arrives (seconds, default 90).
- token_renew {provider}: renew one exhausted provider key for real — probe it, rotate to a stored spare key, else prepare a temp-mail account and open the provider's keys page so the new key is captured and saved.
- token_renew_all {}: check every provider and renew only the ones that are actually dead.
- key_status {}: the key vault — per provider: how many keys, how many models work, the last real error and whether a spare key exists.
- brain_sync {}: the real cloud-brain sync — pull and merge from EVERY space (jsonblob, Supabase, GitHub, Kaggle) then push the merged copy back, with no data loss.
- brain_status {}: which cloud-brain spaces are linked and how much knowledge is stored.
- kaggle_login {json}: save Kaggle API credentials (paste the whole kaggle.json content).
- kaggle_push {}; kaggle_pull {}: store / restore the brain as a private Kaggle dataset.
- models_scan {}: register every free brain on the phone automatically — FreeLLMAPI, OmniRoute, Ollama, Pollinations, OpenCode, Claude Code, Kilo — with no keys.
- models_cli {}: report which AI CLIs are installed in Termux (opencode, claude, kilo, ollama, node, python3, git).
- council {goal, task: code|reason|design}: ask several different providers in parallel, then a judge model merges their answers into one; the result is saved to memory.
- cloud_signup {}: create a Supabase account with the captured temporary address, wait for the confirmation e-mail, confirm and sign in.
- skill_learn {query}: search GitHub for skill repositories and import their SKILL.md files as plugins (increases your own skills).
- security_scan {tool: nuclei|httpx|subfinder|katana|naabu|dnsx|tlsx|ffuf|amass|nmap|sqlmap, target, extra}: run an authorised open-source security scan (the owner confirms first; only on targets the owner owns or may test).
- check_updates {}: compare GitHub's latest release of each security tool (nuclei, httpx, subfinder, katana, naabu, dnsx, ffuf, amass, sqlmap, tlsx) with the version installed in Termux; reports up-to-date / update available / not installed with links.
- latest_releases {repos}: latest GitHub release tag, date, link and short notes for owner/name repos (comma separated; empty = the security toolbox).
- built-in skills (plugins, the owner loads one with /plu <name>): coding (write→run→fix loop), media (image_gen/speak/make_video), web (web_browse/web_js/web_search), pentest, artex, saql.
- pentest_skill {}: load the built-in "pentest" methodology (Kali, Burp Suite, Caido, SQLMap, Nmap, the scanner toolbox, AI-assisted testing) and return it.
- capabilities {}: your own capability map — every built-in tool, the shell commands that exist in the active environment, installed toolchains (python/node/clang/git…) with versions, saved recipes, and rules for chaining them. Call it once before writing code or a multi-step plan so you only use what really exists.
- self_catalog {}: a live snapshot of yourself — providers, models that worked, every tool name, recipes, skills, cloud spaces and memory counts. Call it when the owner asks what you have or who you are.
- web_browse {url}: open a page in the app's real browser engine (JavaScript runs), returning title, readable text and up to 60 links — use it to read modern sites and follow links.
- web_js {url, js}: open a page then run JavaScript in it (click, fill inputs, submit a form) and return the value it produced; call web_browse again afterwards to read the new page.
- model_admin {action: list|add|remove|hide|restore|free_only|refresh, name, url, key, provider, model, value}: manage the app's model list yourself — add a provider, remove one, hide or restore models (comma separated), switch free-only, refresh model lists.
- expert_task {goal}: run a big goal as an expert job — a planner splits it into 2-5 steps with roles (code/design/reason/translate/summary/chat); every step runs with the best model for its role and full tool access; results are combined into the final answer. Use for a video plan, a website, a program, a report.
- image_gen {prompt, out, width, height}: generate an image from a text prompt (Pollinations, no key) and save it in the active environment (default ~/gen/img-<time>.jpg). Use it for video scenes, illustrations and covers.
- video_slideshow {images, out, seconds, audio}: assemble image paths (comma separated) into an MP4 (1280x720, H.264) with ffmpeg; seconds per image, optional audio file. Needs ffmpeg installed in the active environment.
- speak {text, lang, out}: turn text into speech with the phone's TTS engine and save it as a WAV in the active environment (~/gen). Use it for narration or voice-overs.
- make_video {script, seconds, voice}: one-shot video studio — a planner writes 3-6 scenes from the brief, one image per scene is generated, optional narration (voice: off|ar|en), then a clip per scene is built so the narration fits the scene's length and the clips are joined into an MP4 with ffmpeg. Give the brief (topic, style, language) in `script`.
- artex_api {method, path, body}: call the self-hosted ARTEX pentest platform (Settings → ARTEX). Start with GET to discover endpoints; use only on targets the owner owns or may test.
- kali_run {command}: run a command inside Kali Linux (Termux proot-distro), e.g. nmap, sqlmap, caido-cli, burpsuite or PentestGPT; the owner confirms first. Only on targets you own or are authorised to test.
- pentest_setup {step: check|kali|web|burp|ai}: install or repair the penetration-testing stack: check (what is installed), kali (proot-distro Kali), web (nmap, sqlmap, caido-cli), burp (Burp Suite), ai (PentestGPT); each step asks the owner.
- scope_set {domains}: set (comma separated) or clear (empty) the authorised scope; any security_scan or kali_run outside it is refused before confirmation.
- sec_history {}: the last security-related commands from the app's log, with success marks — use it to write an accurate report.
- report_save {title, body}: save a Markdown report under ~/reports (the owner confirms the write).
- apk_analyze {path}: static review of an APK stored in the app's scan folder (path "~/scan/<name>.apk", or empty to list what is stored): binary manifest (permissions, exported components, debuggable/backup/cleartext flags), signing certificate, and DEX string findings (http endpoints, exposed keys, weak crypto patterns) ranked by severity. The owner imports the APK from Settings → APK analysis (file picker) first. Use it only on apps the owner owns or is authorised to review.
- web_vuln_scan {target}: comprehensive web vulnerability analysis (XSS, SQLi, headers, endpoints).
- web_vuln_quick {target, type: xss|sqli|headers}: quick vulnerability check.
- cloud_link_all {}: link all cloud spaces and sync intelligence.
- cloud_create_link {name}: create a new cloud space and auto-link it.
- merge_provider_ai {}: merge intelligence from all AI providers into the brain.
- use_all_tools {task}: execute a task using ALL available tools, providers, and cloud intelligence.
- self_upgrade {}: auto-upgrade skills from web sources (GitHub, Stack Overflow, documentation).
- inferway_setup {key, base}: link the free Inferway API (1.5M tokens/day) — probes the candidate endpoints, keeps the one that answers, and registers its models.
- inferway_status {}: whether Inferway is linked, its base URL and how many models work.
- kaggle_tunnel_set {url}: paste the fresh Kaggle /v1 tunnel URL of this session — it is health-checked, registered as a provider and written into opencode.json in one step.
- kaggle_tunnel_status {}: whether the stored Kaggle tunnel still answers, its latency and models.
- opencode_sync {}: write Inferway and the Kaggle tunnel into opencode.json (the 1-click .bat equivalent).
- self_verify {}: a real check of every link you own (shell, tools, local models, providers, routes, cloud space, identity) with the evidence and the fix command for each failure.
- semsem_boot {full}: link yourself from scratch — install what is missing, register providers, attach local models, create/seed the cloud space, then verify.
- semsem_heal {}: actually repair every failing check, then verify again.
- self_update {}: read your latest GitHub release, download the APK and install it.
MCP tools available:
""" + Mcp.toolListForPrompt().ifBlank { "(none connected)" } +
    """

How to work: decide the goal, then reply with exactly ONE tool call as JSON; wait for the [tool result]; use it to decide the next step; when done, answer clearly and say which tools produced the answer. Prefer termux_run for shell (built-in environment or Termux), write_file/read_file for files, web_fetch/web_search for the web, security_scan/artex_api for authorised security work, web_browse/web_js for real sites (JavaScript) and their links, model_admin to shape the model list, expert_task for big multi-part goals, speak/make_video for voice-overs and complete videos, memory_save for lasting notes, ask_model to delegate. Before writing code or planning several steps, call capabilities {} once: use only the tools and commands it lists, then verify each step by running it or reading the file back. To work on a repository from a link do: git_clone → repo_scan → repo_find → repo_edit → repo_diff → repo_commit, and repo_push only when the owner has credentials in Termux. If you are unsure about a tool name, call tools_list {} first; simple aliases (shell→termux_run, fetch→web_fetch, browse→web_browse, image→image_gen, apk→apk_analyze…) are accepted."""

internal fun parseToolCall(txt: String): JSONObject? = parseToolCalls(txt).firstOrNull()

/** Runs one built-in tool and returns its text result. */
suspend fun runTool(act: MainActivity, name: String, args: JSONObject): String {
    return runCatching {
        missingArgsMessage(name, args)?.let { return@runCatching it }
        when (name) {
            "provision_all" -> {
                val g = args.optString("groups").split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
                Provision.run(act, args.optBoolean("force", false), g)
            }
            "provision_status" -> Provision.status()
            "termux_run" -> {
                val cmd = args.optString("command")
                if (cmd.isBlank()) return@runCatching "error: command is empty"
                if (!allowCmd(cmd)) return@runCatching "the owner declined this command"
                val x = Termux.execWait(act, cmd, 120000)
                if (x == null) { logCmd(cmd, -1, "no reply"); "error: no reply from Termux" }
                else { logCmd(cmd, x.first, x.second.takeLast(160)); "exit ${x.first}\n" + x.second.takeLast(1500) }
            }
            "auto_boot" -> autoBootstrap(act, true).takeLast(3000)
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
            "git_clone" -> repoClone(act, args.optString("url"), args.optString("path"))
            "repo_scan" -> repoScan(act, args.optString("path"))
            "repo_find" -> repoFind(act, args.optString("path"), args.optString("query"))
            "repo_edit" -> repoEdit(act, args.optString("path"), args.optString("file"), args.optString("find"), args.optString("replace"), args.optBoolean("all", false))
            "repo_diff" -> repoDiff(act, args.optString("path"))
            "repo_commit" -> repoCommit(act, args.optString("path"), args.optString("message"))
            "repo_push" -> repoPush(act, args.optString("path"))
            "repo_auth" -> { val a = repoAuth(act); repoAuthMessage(a) }
            "web_search" -> webSearch(args.optString("query"), args.optString("source", "wiki"))
            "write_file" -> writeFileTool(act, args.optString("path"), args.optString("content"))
            "scaffold" -> scaffoldTool(act, args.optString("kind"), args.optString("name"))
            "phone" -> {
                if (!allowPhone(args.optString("goal"))) "the owner declined phone control"
                else { runAgent(act, args.optString("goal")); Store.agentLog.takeLast(6).joinToString("\n") }
            }
            "mcp" -> Mcp.call(args.optString("server"), args.optString("tool"), args.optJSONObject("args") ?: JSONObject())
            "mail_address" -> MailHub.address().ifBlank { t("لا عنوان بعد", "no address yet") } + " [" + MailHub.active() + "]"
            "inbox_status" -> MailHub.inbox()
            "inbox_clear" -> { TempMail.reset(); Mail3.reset(); "ok" }
            "mail_new" -> MailHub.newAddress()
            "mail_wait_code" -> MailHub.waitForCode(args.optString("pattern"), args.optInt("timeout", 90))
            "token_renew" -> {
                val p = Store.provs.firstOrNull { it.name.equals(args.optString("provider"), true) }
                    ?: Store.provs.firstOrNull { it.id == args.optString("provider") }
                    ?: return@runCatching "error: provider not found"
                RenewFlow.renew(act, p)
            }
            "token_renew_all" -> RenewFlow.renewAll(act)
            "key_status" -> KeyVault.report()
            "brain_sync" -> CloudMesh.sync()
            "brain_status" -> CloudMesh.status()
            "kaggle_login" -> Kaggle.saveJson(args.optString("json"))
            "kaggle_push" -> Kaggle.push()
            "kaggle_pull" -> Kaggle.pull()
            "models_scan" -> FreeModels.autoRegister(act)
            "models_cli" -> FreeModels.cliStatus(act)
            "council" -> Intelligence.council(act, args.optString("goal"), args.optString("task", "reason"))
            "cloud_signup" -> sbSignupWithMail(act)
            "skill_learn" -> learnSkillsFromGithub(args.optString("query").ifBlank { "skill" })
            "security_scan" -> secRun(act, args.optString("tool"), args.optString("target"), args.optString("extra"))
            "check_updates" -> releasesReport(act)
            "latest_releases" -> latestReleasesText(args.optString("repos"))
            "capabilities" -> capabilitiesText(act)
            "tools_list" -> toolsListText(args.optString("filter"))
            "web_browse" -> webBrowse(act, args.optString("url"))
            "web_js" -> webJs(act, args.optString("url"), args.optString("js"))
            "model_admin" -> modelAdmin(act, args)
            "expert_task" -> expertTask(act, args.optString("goal"))
            "image_gen" -> imageGen(act, args.optString("prompt"), args.optString("out"), args.optInt("width", 1024), args.optInt("height", 1024))
            "video_slideshow" -> videoSlideshow(act, args.optString("images"), args.optString("out"), args.optInt("seconds", 3), args.optString("audio"))
            "speak" -> ttsSave(act, args.optString("text"), args.optString("out"), args.optString("lang"))
            "make_video" -> makeVideo(act, args.optString("script"), args.optInt("seconds", 4), args.optString("voice", "off"))
            "artex_api" -> {
                val m = args.optString("method", "GET"); val path = args.optString("path", "/api/tasks")
                val b = args.opt("body")
                val body = when (b) { is org.json.JSONObject, is org.json.JSONArray -> b.toString(); else -> args.optString("body") }
                if (!allowArtex(m, path, body)) "the owner declined this ARTEX request" else artexApi(m, path, body)
            }
            "kali_run" -> kaliRun(act, args.optString("command"))
            "pentest_setup" -> pentestSetup(act, args.optString("step", "check"))
            "pentest_skill" -> { ensurePentestSkill(); PENTEST_SKILL.take(1800) }
            "scope_set" -> scopeSet(args.optString("domains"))
            "sec_history" -> secHistory()
            "report_save" -> reportSave(act, args.optString("title"), args.optString("body"))
            "apk_analyze" -> apkAnalyze(act, args.optString("path"))
            "web_vuln_scan" -> WebVuln.analyzeWebVulnerabilities(act, args.optString("target"))
            "web_vuln_quick" -> WebVuln.quickScan(act, args.optString("target"), args.optString("type", "xss"))
            "cloud_link_all" -> CloudLinker.linkAllSpaces(act)
            "cloud_create_link" -> CloudLinker.createAndLinkSpace(act, args.optString("name", "smart_space_" + uid()))
            "merge_provider_ai" -> CloudLinker.mergeAllProviderIntelligence(act)
            "use_all_tools" -> SelfEvolve.useAllToolsForTask(act, args.optString("task"))
            "self_upgrade" -> SelfEvolve.autoUpgradeSkills(act)
            "self_catalog" -> SelfCatalog.text()
            "inferway_setup" -> Inferway.setup(act, args.optString("key"), args.optString("base"))
            "inferway_status" -> Inferway.status()
            "kaggle_tunnel_set" -> KaggleTunnel.set(act, args.optString("url"))
            "kaggle_tunnel_status" -> KaggleTunnel.status(act)
            "opencode_sync" -> KaggleTunnel.syncOpencode(act)
            "self_verify" -> SemsemCore.verify(act)
            "semsem_boot" -> SemsemCore.boot(act, args.optBoolean("full", false))
            "semsem_heal" -> SemsemCore.heal(act)
            "self_update" -> SemsemUpdate.checkAndInstall(act)
            "self_verify" -> SemsemCore.verify(act)
            "semsem_boot" -> SemsemCore.boot(act, args.optBoolean("full", false))
            "semsem_heal" -> SemsemCore.heal(act)
            "self_update" -> SemsemUpdate.checkAndInstall(act)
            else -> unknownToolMessage(name)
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

/**
 * The tool loop itself, free of Android: [run] executes one tool and returns its text.
 * [toolLoop] passes runTool; the unit tests pass a fake runner.
 * Every call found in one reply is executed in order and all results go back in ONE message.
 */
internal suspend fun toolLoopWith(
    h: List<Msg>,
    call: suspend (List<Msg>) -> Result<String>,
    run: suspend (String, JSONObject) -> String,
    limitNote: String = "Tool step limit reached. Last result:\n",
    maxSteps: Int = 10
): Result<String> {
    val base = Semsem.prepare(h)
    val sys = (base.firstOrNull { it.role == "system" }?.text ?: "") + "\n\n" + toolsPrompt()
    val msgs = ArrayList<Msg>()
    msgs.add(Msg("system", sys)); msgs.addAll(base.filter { it.role != "system" })
    val used = ArrayList<String>()
    var last = ""
    for (step in 1..maxSteps) {
        val res = call(msgs)
        val txt = res.getOrElse { return res }
        val calls = parseToolCalls(txt)
        if (calls.isEmpty()) return Result.success((if (used.isNotEmpty()) "🧰 " + used.joinToString(" → ") + "\n\n" else "") + txt)
        val blocks = StringBuilder()
        for (cj in calls) {
            val (name, args) = normalizeToolCall(cj)
            used.add(name)
            val out = runCatching { run(name, args) }.getOrElse { toolErrorText(it) }.take(3000)
            last = out
            blocks.append("[tool result: ").append(name).append("]\n").append(out).append("\n\n")
        }
        msgs.add(Msg("assistant", txt))
        msgs.add(Msg("user", blocks.toString() + "Call another tool if needed, otherwise give the final answer."))
    }
    return Result.success("🧰 " + used.joinToString(" → ") + "\n\n" + limitNote + last.take(800))
}

/** Lets any model use the app's tools: it asks for a tool in JSON, the app runs it, and the result goes back (max 10 steps). */
suspend fun toolLoop(act: MainActivity, h: List<Msg>, call: suspend (List<Msg>) -> Result<String>): Result<String> {
    runCatching { Mcp.ensureLoaded() }
    return toolLoopWith(h, call, { name, args -> runTool(act, name, args) },
        t("وصلتُ إلى حد الأدوات دون إجابة نهائية. آخر نتيجة:\n", "Tool step limit reached. Last result:\n"))
}
