package com.aitermux

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

data class SetupItem(val group: String, val name: String, val kind: String, val pkg: String)

/** Everything the app installs into Termux (one pass, idempotent, continues when an item fails). */
val SETUP_ITEMS: List<SetupItem> =
    listOf("python", "nodejs-lts", "golang", "rust", "clang", "make", "cmake", "php", "openjdk-17").map { SetupItem("runtime", it, "pkg", it) } +
    listOf(SetupItem("ai", "ollama", "pkg", "ollama"), SetupItem("ai", "llama.cpp", "pkg", "llama-cpp"), SetupItem("ai", "tgpt", "pkg", "tgpt"), SetupItem("ai", "aichat", "pkg", "aichat"),
        SetupItem("py", "numpy", "pkg", "python-numpy"), SetupItem("py", "pandas", "pkg", "python-pandas")) +
    listOf("ollama", "openai", "groq", "google-genai", "huggingface_hub", "langchain", "g4f", "requests", "beautifulsoup4", "python-dotenv").map { SetupItem("pip", "pip:$it", "pip", it) } +
    listOf("git", "curl", "wget", "nano", "vim", "neovim", "tmux", "htop", "ffmpeg", "imagemagick", "sqlite", "openssh", "openssl", "termux-api").map { SetupItem("system", it, "pkg", it) }

private const val SETUP_HEAD = """#!/data/data/com.termux/files/usr/bin/bash
D=§HOME/.aitermux; mkdir -p "§D"; S="§D/status.tsv"; MODE="§1"
rm -f "§D/done"; : > "§S.new"; touch "§S"
rec(){ printf '%s\t%s\t%s\n' "§1" "§2" "§3" >> "§S.new"; }
export DEBIAN_FRONTEND=noninteractive
if [ "§MODE" = "update" ]; then pkg upgrade -y >"§D/upgrade.log" 2>&1 || true; else pkg update -y >"§D/update.log" 2>&1 || true; fi
inst_pkg(){ n="§1"; p="§2"
  if [ "§MODE" != "update" ] && dpkg -s "§p" >/dev/null 2>&1; then rec "§n" ok installed; return; fi
  if pkg install -y "§p" >"§D/§n.log" 2>&1; then rec "§n" ok installed; else rec "§n" fail "§(tail -n 2 "§D/§n.log" | tr '\n\t' '  ' | cut -c1-160)"; fi
}
inst_pip(){ p="§1"
  if [ "§MODE" != "update" ] && pip show "§p" >/dev/null 2>&1; then rec "pip:§p" ok installed; return; fi
  if pip install -U "§p" >"§D/pip-§p.log" 2>&1; then rec "pip:§p" ok installed; else rec "pip:§p" fail "§(tail -n 2 "§D/pip-§p.log" | tr '\n\t' '  ' | cut -c1-160)"; fi
}
inst_cmd(){ n="§1"; c="§2"; k="§3"
  if [ "§MODE" != "update" ] && bash -c "§k" >/dev/null 2>&1; then rec "§n" ok installed; return; fi
  if bash -c "§c" >"§D/§n.log" 2>&1; then rec "§n" ok installed; else rec "§n" fail "§(tail -n 2 "§D/§n.log" | tr '\n\t' '  ' | cut -c1-160)"; fi
}
"""

private const val SETUP_TAIL = """mv "§S.new" "§S"
awk -F'\t' 'BEGIN{printf "{\"items\":["} {gsub(/"/,"\\\"",§3); printf "%s{\"name\":\"%s\",\"status\":\"%s\",\"msg\":\"%s\"}",(NR>1?",":""),§1,§2,§3} END{print "]}"}' "§S" > "§D/manifest.json"
if [ -d "§HOME/storage/shared" ]; then mkdir -p "§HOME/storage/shared/AITermux" && cp "§D/manifest.json" "§HOME/storage/shared/AITermux/manifest.json"; fi
date > "§D/done"
"""

private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

fun setupScript(): String {
    val calls = SETUP_ITEMS.joinToString("\n") { if (it.kind == "pip") "inst_pip ${it.pkg}" else "inst_pkg ${it.name} ${it.pkg}" }
    val custom = Store.setupCustom.joinToString("\n") { line ->
        val p = line.split('\t')
        "inst_cmd ${shq(p.getOrElse(0) { "tool" })} ${shq(p.getOrElse(1) { "true" })} ${shq(p.getOrElse(2) { "command -v " + p.getOrElse(0) { "true" } }.ifBlank { "false" })}"
    }
    return (SETUP_HEAD + calls + "\n" + custom + "\n" + SETUP_TAIL).replace('§', '$')
}

fun vpnActive(c: Context): Boolean = runCatching {
    val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

fun applyTsv(lines: List<String>) {
    for (l in lines) {
        if (l.isBlank()) continue
        val p = l.split('\t', limit = 3)
        if (p.size >= 2) Store.setup[p[0]] = p[1] + "|" + p.getOrElse(2) { "" }
    }
    Store.saveSetup()
}

suspend fun pollSetup(act: MainActivity, maxSec: Int) {
    Store.setupRunning = true
    var waited = 0
    var misses = 0
    while (waited < maxSec) {
        delay(6000); waited += 6
        val r = Termux.execWait(act, "if [ -f ~/.aitermux/done ]; then echo DONE; cat ~/.aitermux/status.tsv 2>/dev/null; else echo RUN; cat ~/.aitermux/status.tsv.new 2>/dev/null; fi", 30000)
        if (r == null) { if (++misses > 5) break; continue }
        misses = 0
        val lines = r.second.lines()
        applyTsv(lines.drop(1))
        if (lines.firstOrNull()?.trim() == "DONE") break
    }
    Store.setupRunning = false
}

/** Writes the installer to ~/.aitermux/setup.sh, runs it detached inside Termux and follows its progress. */
suspend fun runSetup(act: MainActivity, mode: String) {
    if (Store.setupRunning) return
    Store.setupRunning = true
    Bg.begin(act.applicationContext)
    try {
        if (Env.useBuiltin(act)) {
            runCatching { Env.ensure(act) }
            Store.setup["env:builtin"] = "ok|builtin"
            Store.setupAsked = true
            Store.saveSetup()
            Notif.ready(act.applicationContext, t("البيئة الداخلية جاهزة", "Built-in environment ready"), t("تجهيز Termux", "Termux setup"))
            return
        }
        val b64 = android.util.Base64.encodeToString(setupScript().toByteArray(), android.util.Base64.NO_WRAP)
        val w = Termux.execWait(act, "mkdir -p ~/.aitermux && echo $b64 | base64 -d > ~/.aitermux/setup.sh", 60000)
        if (w == null || w.first != 0) {
            Toast.makeText(act, t("تعذّر الوصول إلى Termux (تحقق من allow-external-apps)", "Cannot reach Termux (check allow-external-apps)"), Toast.LENGTH_LONG).show()
            return
        }
        Termux.execWait(act, detached("bash ~/.aitermux/setup.sh $mode > ~/.aitermux/setup.log 2>&1"), 30000)
        pollSetup(act, 4 * 3600)
        val ok = Store.setup.values.count { it.startsWith("ok") }
        val bad = Store.setup.values.count { it.startsWith("fail") }
        Notif.ready(act.applicationContext, "✓ $ok · ✗ $bad", t("اكتمل تجهيز Termux", "Termux setup finished"))
    } finally {
        Store.setupRunning = false
        Bg.end(act.applicationContext)
    }
}

/** Called at startup: resumes progress tracking, or offers the first-run setup. */
suspend fun initSetup(act: MainActivity) {
    if (Env.useBuiltin(act)) { runCatching { Env.ensure(act) }; Store.setupAsked = true; Store.saveSetup(); return }
    val r = Termux.execWait(act, "if [ -f ~/.aitermux/done ]; then echo DONE; cat ~/.aitermux/status.tsv 2>/dev/null; elif [ -f ~/.aitermux/status.tsv.new ]; then echo RUN; cat ~/.aitermux/status.tsv.new; else echo NONE; fi", 30000) ?: return
    val lines = r.second.lines()
    when (lines.firstOrNull()?.trim()) {
        "DONE" -> applyTsv(lines.drop(1))
        "RUN" -> { applyTsv(lines.drop(1)); pollSetup(act, 1800) }
        else -> {
            if (Store.autoSetupAll) { Store.setupAsked = true; Store.saveSetup(); runSetup(act, "missing"); installBugHunter(act) }
            else if (!Store.setupAsked) Store.askSetup = true
        }
    }
}

/** Starts every saved recipe that has a start command and is not already answering on its port. Runs quietly, logged. */
suspend fun startAllRecipes(act: MainActivity) {
    for (r in Store.recipes.toList()) {
        if (r.start.isBlank()) continue
        runCatching { runRecipe(act, r, "start") }
    }
}

/** "No longer has a Release file" means Ubuntu's own servers deleted this exact point-release's package index
 * (interim releases are only served for ~9 months, then the mirrors remove them). Repointing sources.list at
 * old-releases.ubuntu.com serves every past release indefinitely, and is Ubuntu's own documented fix for this. */
suspend fun fixUbuntuRepos(act: MainActivity): String {
    val cmd = "sed -i -E 's\\|https?://(ports\\.)?archive\\.ubuntu\\.com/ubuntu-ports\\|http://old-releases.ubuntu.com/ubuntu-ports\\|g; " +
        "s\\|https?://ports\\.ubuntu\\.com/ubuntu-ports\\|http://old-releases.ubuntu.com/ubuntu-ports\\|g; " +
        "s\\|https?://archive\\.ubuntu\\.com/ubuntu\\|http://old-releases.ubuntu.com/ubuntu\\|g' /etc/apt/sources.list " +
        "/etc/apt/sources.list.d/*.list 2>/dev/null; apt-get update"
    val x = InstallLock.mutex.withLock { Termux.execWait(act, Termux.ub(cmd), 180000) }
    return if (x == null) "✗ " + t("لا رد من Termux", "No reply from Termux")
    else (if (x.first == 0) "✓ " + t("أُصلحت المستودعات. أعد تثبيت RAPTOR أو Claude-BugHunter الآن.", "Repositories fixed. Reinstall RAPTOR or Claude-BugHunter now.")
          else "✗ ") + x.second.takeLast(400)
}

const val BH_REPO = "https://github.com/elementalsouls/Claude-BugHunter.git"

/** Claude-BugHunter skills (OpenCode / Claude Code) installed once inside Ubuntu; the commit is recorded, updates only on request. */
suspend fun installBugHunter(act: MainActivity): String {
    Store.bundles["bughunter"] = "run|" + System.currentTimeMillis() + "|"
    Store.saveSetup()
    val x = InstallLock.mutex.withLock {
        val ub = Termux.execWait(act, "proot-distro login ubuntu -- true >/dev/null 2>&1 && echo ok", 90000)
        if (ub == null || !ub.second.contains("ok")) Termux.execWait(act, "command -v proot-distro >/dev/null || pkg install -y proot-distro; proot-distro install ubuntu", 2400000)
        val cmd = "export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y git python3 python3-pip && ( [ -d ~/Claude-BugHunter/.git ] && (cd ~/Claude-BugHunter && git pull --ff-only) || git clone --depth 1 $BH_REPO ~/Claude-BugHunter ) && cd ~/Claude-BugHunter && ( bash scripts/install.sh > ~/bh-install.log 2>&1 && echo BH_OK ); cd ~/Claude-BugHunter 2>/dev/null && git rev-parse --short HEAD"
        Termux.execWait(act, Termux.ub(cmd), 2400000)
    }
    val out = x?.second ?: ""
    val ok = out.contains("BH_OK")
    val hash = out.lines().lastOrNull { it.trim().matches(Regex("[0-9a-f]{6,12}")) }?.trim() ?: ""
    Store.bundles["bughunter"] = (if (ok) "ok" else "fail") + "|" + System.currentTimeMillis() + "|" + (if (ok) hash else out.takeLast(200).replace("|", " ").replace("\n", " "))
    Store.saveSetup()
    return (if (ok) "✓ " else "✗ ") + "Claude-BugHunter" + (if (!ok) "\n" + out.takeLast(200) else " ($hash)")
}

@Composable fun SetupDialog(act: MainActivity) {
    AlertDialog(onDismissRequest = { Store.askSetup = false; Store.setupAsked = true; Store.saveSetup() }, containerColor = Sf,
        title = { G(t("تجهيز Termux والأدوات", "Set up Termux & tools"), 18, true, Gold) },
        text = {
            Column {
                G(t("يثبّت التطبيق الحزم والأدوات المطلوبة (لغات البرمجة، أدوات الذكاء الاصطناعي، مكتبات بايثون، أدوات النظام) مرة واحدة، ويحفظ الحالة في ملف منفصل، ويكمل رغم فشل أي أداة. الحجم كبير (Rust وGo وJava) فيُفضّل Wi-Fi.", "The app installs the required packages and tools once, saves the state in a separate file and continues if an item fails. It is large (Rust, Go, Java): prefer Wi-Fi."), 14)
                if (vpnActive(act)) G("⚠ " + t("VPN مفعّل الآن: أوقفه أثناء التثبيت ثم أعد تشغيله.", "VPN is on: turn it off while installing, then turn it back on."), 13, color = Gold)
                G(t("ثم تُثبَّت مهارات Claude-BugHunter لـ OpenCode (أدوات اختبار أمني للأهداف المصرّح بها فقط).", "Then the Claude-BugHunter skills for OpenCode are installed (security testing for authorized targets only)."), 13)
            }
        },
        confirmButton = {
            TextButton({
                Store.askSetup = false; Store.setupAsked = true; Store.saveSetup()
                Store.appScope.launch { runSetup(act, "missing"); installBugHunter(act) }
            }) { Text(t("ابدأ الآن", "Start now"), color = Gold) }
        },
        dismissButton = { TextButton({ Store.askSetup = false; Store.setupAsked = true; Store.saveSetup() }) { Text(t("لاحقاً", "Later"), color = Gold) } })
}
