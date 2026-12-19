package com.aitermux

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A saved, reusable way to install / start / check a tool in Termux (commands are remembered, never asked for again). */
data class Recipe(val id: String, val name: String, val install: String, val start: String, val port: Int, val check: String, val notes: String)

/** apt/dpkg (Termux native or inside the Ubuntu proot) only lets one installer run at a time; running two at once
 * fails with "Could not get lock". Every pkg/apt-get-based install in the app goes through this one lock so the
 * fully-automatic setup, button-triggered installs and tool installs never collide with each other. */
object InstallLock { val mutex = Mutex() }

private val RISKY = Regex("rm\\s+-[a-z]*r[a-z]*f?\\s+(/|~|\\\$HOME)|mkfs|dd\\s+if=|:\\(\\)\\s*\\{|chmod\\s+-R\\s+7|(curl|wget)[^|]*\\|\\s*(sudo\\s+)?(ba)?sh|>\\s*/dev/(sd|block)", RegexOption.IGNORE_CASE)

fun risky(cmd: String): Boolean = RISKY.containsMatchIn(cmd)

fun defaultRecipes(): List<Recipe> = listOf(
    Recipe(uid(), "FreeLLMAPI", "pkg install -y nodejs-lts git && ( [ -d ~/freellmapi ] || git clone https://github.com/tashfeenahmed/freellmapi.git ~/freellmapi ) && cd ~/freellmapi && npm install --no-audit --no-fund",
        Termux.START_FREE, 3001, "[ -d ~/freellmapi/node_modules ]", "Unified free LLM gateway (server only)."),
    Recipe(uid(), "OmniRoute", "pkg install -y nodejs python build-essential git && npm install -g omniroute", Termux.START_OMNI, 20128, "command -v omniroute", "AI gateway with dashboard on the same port."),
    Recipe(uid(), "Ollama", "pkg install -y ollama", Termux.START, 11434, "command -v ollama", "Local models.")
)

/** Asks the user when the autonomy level requires it (default: only for risky commands). */
suspend fun allowCmd(cmd: String): Boolean {
    if (Store.autonomy == "auto") return true
    if (Store.autonomy == "risky" && !risky(cmd)) return true
    val d = CompletableDeferred<Boolean>()
    Store.confirm = Pair(cmd, d)
    val ok = d.await()
    Store.confirm = null
    return ok
}

fun logCmd(cmd: String, code: Int, out: String) {
    Store.cmdLog.add(System.currentTimeMillis().toString() + "\t" + code + "\t" + cmd.take(160).replace('\t', ' ').replace('\n', ' ') + "\t" + out.take(160).replace('\t', ' ').replace('\n', ' '))
    while (Store.cmdLog.size > 150) Store.cmdLog.removeAt(0)
    Store.saveRecipes()
}

/** Runs one step of a recipe. A command starting with "ubuntu:" runs inside proot Ubuntu. */
suspend fun runRecipe(act: MainActivity, r: Recipe, what: String): String {
    var cmd = when (what) { "install" -> r.install; "start" -> r.start; else -> r.check }
    if (cmd.isBlank()) return t("لا يوجد أمر لهذه الخطوة", "No command for this step")
    if (!allowCmd(cmd)) return t("أُلغي", "Cancelled")
    val inUbuntu = cmd.startsWith("ubuntu:")
    if (inUbuntu) cmd = cmd.removePrefix("ubuntu:").trim()
    if (what == "start") {
        if (r.port > 0 && withContext(Dispatchers.IO) { Api.aliveUrl("http://127.0.0.1:${r.port}") }) return "✓ ${r.name} :${r.port} (" + t("يعمل بالفعل", "already running") + ")"
        val x = Termux.execWait(act, detached(cmd), 30000)
        if (x == null) { logCmd(cmd, -1, "no reply"); return "✗ " + t("لا رد من Termux", "No reply from Termux") }
        if (r.port > 0) {
            for (i in 1..90) { delay(1000); if (withContext(Dispatchers.IO) { Api.aliveUrl("http://127.0.0.1:${r.port}") }) { logCmd(cmd, 0, "up on ${r.port}"); return "✓ ${r.name} :${r.port}" } }
            logCmd(cmd, 1, "no answer on ${r.port}")
            return "✗ ${r.name}: " + t("لم يستجب بعد 90 ثانية", "no answer after 90 s")
        }
        logCmd(cmd, 0, "started"); return "✓ ${r.name}"
    }
    val x = if (what == "install") InstallLock.mutex.withLock { Termux.execWait(act, if (inUbuntu) Termux.ub(cmd) else cmd, 1800000) }
             else Termux.execWait(act, if (inUbuntu) Termux.ub(cmd) else cmd, 60000)
    if (x == null) { logCmd(cmd, -1, "no reply"); return "✗ " + t("لا رد من Termux", "No reply from Termux") }
    logCmd(cmd, x.first, x.second.takeLast(160))
    return if (what == "check") (if (x.first == 0) "✓ " + t("جاهزة", "ready") else "✗ " + t("غير مثبّتة", "not installed"))
    else (if (x.first == 0) "✓ " else "✗ ") + r.name + (if (x.first != 0) "\n" + x.second.takeLast(200) else "")
}

/** Reverse-engineering / analysis tools (use them only on apps and files you own or are allowed to analyse). */
fun reRecipes(): List<Recipe> = listOf(
    Recipe(uid(), "apktool", "pkg install -y apktool", "", 0, "command -v apktool", "Decode / rebuild APK resources."),
    Recipe(uid(), "jadx", "pkg install -y jadx", "", 0, "command -v jadx", "APK / DEX to Java decompiler (may be missing from your repo)."),
    Recipe(uid(), "radare2", "pkg install -y radare2", "", 0, "command -v r2", "Binary analysis framework."),
    Recipe(uid(), "binwalk", "pip install binwalk", "", 0, "command -v binwalk", "Firmware / file signature scanner."),
    Recipe(uid(), "frida-tools", "pip install frida-tools", "", 0, "command -v frida", "Dynamic instrumentation (may not install on Android)."),
    Recipe(uid(), "DS-Bot (DSH Web)", "pkg install -y nodejs-lts git python build-essential && npm install -g pnpm && npx -y @deepseek-ai/dsh@0.2.2-rc.1 plugin --profile web add ds-bot",
        "cd ~ && nohup npx -y @deepseek-ai/dsh@0.2.2-rc.1 web > ~/dsbot.log 2>&1 &", 0, "[ -d ~/.dsh ]",
        "EXPERIMENTAL: multi-agent bot team on DeepSeek Harness. Needs Node 22.19+ and a model key set inside DSH. The web address is printed in ~/dsbot.log.")
)
