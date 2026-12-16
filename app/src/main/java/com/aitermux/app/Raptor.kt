package com.aitermux

import kotlinx.coroutines.*

/** RAPTOR has no API/MCP server and needs real Linux namespaces for its sandbox and for Docker, neither available on
 * Android, so it only runs here in its standalone (no Claude Code, no container) mode inside proot Ubuntu, pointed
 * at your own local models through FreeLLMAPI. This is a heavy, explicitly offensive security tool: every run is
 * confirmed, and it is meant for code you own or are authorised to test, same as the other reverse-engineering tools. */
private const val RAPTOR_DIR = "~/raptor"

fun raptorRecipe() = Recipe(uid(), "RAPTOR (standalone)",
    "ubuntu:export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y python3 python3-pip python3-venv git nodejs npm pipx && " +
        "( [ -d $RAPTOR_DIR/.git ] || git clone --depth 1 https://github.com/gadievron/raptor.git $RAPTOR_DIR ) && cd $RAPTOR_DIR && " +
        "pip install --break-system-packages -r requirements.txt && pip install --break-system-packages semgrep",
    "", 0, "ubuntu:[ -d $RAPTOR_DIR ] && command -v python3",
    t("فحص أمني ثقيل (Semgrep) لشيفرة تملكها أو مصرَّح لك بفحصها فقط. يعمل هنا بدون Docker وبدون Claude Code، ويستخدم نماذجك المحلية عبر FreeLLMAPI.",
      "Heavy security scanner (Semgrep) for code you own or are authorised to test only. Runs here without Docker or Claude Code, using your local models via FreeLLMAPI."))

/** Runs RAPTOR's standalone pipeline (scan, or scan+LLM validation) against a path inside Termux/Ubuntu. Always confirmed first. */
suspend fun runRaptor(act: MainActivity, mode: String, targetPath: String): String {
    val target = targetPath.trim().ifBlank { return t("حدّد مساراً للفحص (داخل Termux)", "Give a path to scan (inside Termux)") }
    val cmd = t("فحص RAPTOR (", "RAPTOR scan (") + mode + ") " + target
    if (!allowCmd("RAPTOR $mode $target")) return "the owner declined this scan"
    val ready = Termux.execWait(act, Termux.ub("[ -d $RAPTOR_DIR ] && command -v python3 >/dev/null && echo ok"), 30000)
    if (ready == null || !ready.second.contains("ok")) return "✗ " + t("RAPTOR غير مثبّت بعد. ثبّته من وصفات الأدوات أولاً (قد يستغرق دقائق).", "RAPTOR is not installed yet. Install it from Tool recipes first (may take minutes).")
    val fl = Store.provs.firstOrNull { ":3001" in it.url && !it.url.startsWith("termux:") }
    if (fl != null) startAndWait(act, fl)
    val env = "export OPENAI_API_KEY=" + (fl?.key?.ifBlank { "none" } ?: "none") + " OPENAI_BASE_URL=" + (fl?.url ?: "") + " _RAPTOR_TRUSTED=1"
    val sub = if (mode == "agentic") "agentic --repo \"$target\" --max-cost-usd 2" else "scan --repo \"$target\""
    val run = Termux.execWait(act, Termux.ub("$env; cd $RAPTOR_DIR && python3 raptor.py $sub 2>&1 | tail -n 200"), 1800000)
    logCmd("raptor $mode $target", run?.first ?: -1, run?.second?.takeLast(160) ?: "")
    return if (run == null) "✗ " + t("لا رد من Termux", "No reply from Termux") else (if (run.first == 0) "✓ " else "✗ ") + run.second.takeLast(3000)
}
