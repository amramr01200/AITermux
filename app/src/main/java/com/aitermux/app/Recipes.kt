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
    val raw = when (what) { "install" -> r.install; "start" -> r.start; else -> r.check }
    // CLI-only tools have no start command: asking to "start" one checks it instead (and installs it when missing).
    val cliOnly = what == "start" && r.start.isBlank()
    var cmd = if (raw.isNotBlank()) raw else Boot.stepCommand(r, what)
    if (cmd.isBlank()) return "✓ ${r.name}: " + t("أداة سطر أوامر — لا يوجد ما يُشغَّل", "CLI tool — nothing to start")
    if (!allowCmd(cmd)) return t("أُلغي", "Cancelled")
    val inUbuntu = cmd.startsWith("ubuntu:")
    if (inUbuntu) cmd = cmd.removePrefix("ubuntu:").trim()
    if (what == "start" && !cliOnly) {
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
    if (cliOnly) {
        if (x.first == 0) return "✓ ${r.name}: " + t("جاهزة (أداة سطر أوامر)", "ready (CLI tool)") + (if (x.second.isNotBlank()) "\n" + x.second.takeLast(200) else "")
        if (r.install.isNotBlank()) return runRecipe(act, r, "install")
        return "✗ ${r.name}: " + t("غير مثبّتة", "not installed")
    }
    return if (what == "check") (if (x.first == 0) "✓ " + t("جاهزة", "ready") else "✗ " + t("غير مثبّتة", "not installed"))
    else (if (x.first == 0) "✓ " else "✗ ") + r.name + (if (x.first != 0) "\n" + x.second.takeLast(200) else "")
}

fun moreRecipes(): List<Recipe> = listOf(
    Recipe(uid(), "Agent-Reach", "pkg install -y python git && pip install --break-system-packages https://github.com/Panniantong/agent-reach/archive/main.zip && agent-reach install --env=auto",
        "", 0, "command -v agent-reach",
        t("يعطي النماذج وصولاً لقراءة يوتيوب وGitHub وReddit وRSS وغيرها (CLI باسم agent-reach، يستخدمه المساعد عبر أداة تنفيذ الأوامر). يمكن تشغيل «agent-reach install --env=auto --safe» يدوياً بدل ذلك لو أردت ألا يُنصِّب حزم نظام إضافية بنفسه.", "Gives models internet access to YouTube, GitHub, Reddit, RSS and more (CLI 'agent-reach', used by the assistant through the command tool). You can run 'agent-reach install --env=auto --safe' manually instead if you don't want it to install further system packages on its own.")),
    Recipe(uid(), "n8n", "pkg install -y nodejs git && npm install -g n8n",
        "nohup n8n start > ~/n8n.log 2>&1 &", 5678, "command -v n8n",
        t("منصة أتمتة سير عمل كاملة (تشبه Zapier)، بواجهة ويب ومنفذها 5678. ثقيلة نسبياً على الهاتف.", "Full workflow-automation platform (like Zapier), with a web UI on port 5678. Fairly heavy on a phone.")),
    Recipe(uid(), SAQL_RECIPE_NAME, SAQL_INSTALL, SAQL_START, SAQL_PORT, SAQL_CHECK,
        t("متاجر ثلاثية الأبعاد تُكتب بـ C++ وتُعرض حيّاً بـ WebGL 2 (Pythonation/saql-3d-stores). بعد التثبيت افتح http://127.0.0.1:8000، واكتب /plu saql في الدردشة.",
            "3D stores written in C++ and shown live with WebGL 2 (Pythonation/saql-3d-stores). After install open http://127.0.0.1:8000, and type /plu saql in chat."))
)

/** Reverse-engineering / analysis tools (use them only on apps and files you own or are allowed to analyse). */
fun reRecipes(): List<Recipe> = listOf(
    Recipe(uid(), "apktool", "pkg install -y apktool", "", 0, "command -v apktool", "Decode / rebuild APK resources."),
    Recipe(uid(), "jadx", "pkg install -y jadx", "", 0, "command -v jadx", "APK / DEX to Java decompiler (may be missing from your repo)."),
    Recipe(uid(), "radare2", "pkg install -y radare2", "", 0, "command -v r2", "Binary analysis framework."),
    Recipe(uid(), "binwalk", "pip install --break-system-packages binwalk", "", 0, "command -v binwalk", "Firmware / file signature scanner."),
    Recipe(uid(), "frida-tools", "pip install --break-system-packages frida-tools", "", 0, "command -v frida", "Dynamic instrumentation (may not install on Android)."),
    Recipe(uid(), "FLOSS (flare-floss)", "pip install --break-system-packages flare-floss", "", 0, "command -v floss",
        t("يستخرج النصوص المموَّهة من ملفات تنفيذية (مفيد في تحليل البرمجيات الخبيثة). أداة سطر أوامر بايثون بسيطة.", "Extracts obfuscated strings from executables (useful for malware analysis). A simple Python CLI tool.")),
    Recipe(uid(), "GDB + pwndbg", "pkg install -y gdb git python && ( [ -d ~/pwndbg ] || git clone --depth 1 https://github.com/pwndbg/pwndbg ~/pwndbg ) && cd ~/pwndbg && ./setup.sh",
        "", 0, "command -v gdb && [ -d ~/pwndbg ]",
        t("مُصحّح ثنائيات مع إضافة pwndbg التي تجعل عرض الذاكرة والتعليمات أوضح.", "A binary debugger plus the pwndbg plugin for clearer memory/disassembly views.")),
    Recipe(uid(), "Rizin", "pkg install -y rizin", "", 0, "command -v rizin",
        t("بديل مفتوح المصدر لـradare2 لتحليل الثنائيات (سطر أوامر فقط؛ Cutter واجهته الرسومية غير مناسبة للهاتف فلم تُضَف).", "An open-source radare2 alternative for binary analysis (CLI only; its Cutter GUI needs a desktop, so it is not included here).")),
    Recipe(uid(), "Ghidra (headless)",
        "pkg install -y wget unzip && (pkg install -y openjdk-25 || pkg install -y openjdk-21) && u=\$(wget -qO- https://api.github.com/repos/NationalSecurityAgency/ghidra/releases/latest | grep -o 'https://[^\"]*ghidra_[^\"]*_PUBLIC_[^\"]*\\.zip' | head -1) && wget -O ~/ghidra.zip \"\$u\" && unzip -o ~/ghidra.zip -d ~/ghidra_install && rm ~/ghidra.zip && echo done",
        "", 0, "find ~/ghidra_install -maxdepth 1 -iname 'ghidra_*' | head -1 | grep -q .",
        t("إطار NSA الشهير للهندسة العكسية، بوضعه السطري فقط (analyzeHeadless) دون واجهة رسومية، إذ تحتاج الواجهة حاسوباً. يجلب الإصدار الأحدث دائماً من GitHub. ثقيل جداً (مئات الميجابايت) وقد يكون بطيئاً على الهاتف. إصدارات جيدرا الحديثة تحتاج JDK أحدث من 21 أحياناً؛ لو فشل التثبيت بسبب الجافا، نفّذ يدوياً «pkg search openjdk» واختر الإصدار الأحدث المتوفر.", "The famous NSA reverse-engineering suite, command-line only (analyzeHeadless) — its GUI needs a desktop. Always fetches the latest release from GitHub. Very heavy (hundreds of MB) and may be slow on a phone. Recent Ghidra releases sometimes need a JDK newer than 21; if install fails on Java, run 'pkg search openjdk' manually and pick the newest one available.")),
    Recipe(uid(), "DS-Bot (DSH Web)", "pkg install -y nodejs-lts git python build-essential && npm install -g pnpm && npx -y @deepseek-ai/dsh@0.2.2-rc.1 plugin --profile web add ds-bot",
        "cd ~ && nohup npx -y @deepseek-ai/dsh@0.2.2-rc.1 web > ~/dsbot.log 2>&1 &", 0, "[ -d ~/.dsh ]",
        "EXPERIMENTAL: multi-agent bot team on DeepSeek Harness. Needs Node 22.19+ and a model key set inside DSH. The web address is printed in ~/dsbot.log.")
)
