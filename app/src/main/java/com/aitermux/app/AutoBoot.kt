package com.aitermux

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock

/**
 * Automatic bootstrap (no orders from the owner): every time the app starts it makes sure its tools exist,
 * installs what is missing (reverse-engineering, security scanners, Kali), starts the local servers
 * (Ollama, FreeLLMAPI, OmniRoute), pulls a small local model when there is none, links the models it finds
 * as providers, and creates a cloud brain space when there is none.
 *
 * "Boot" holds only pure helpers so the planning rules can be unit-tested without Android.
 */
object Boot {
    /** Small model pulled once when Ollama has no model at all. */
    val OLLAMA_MODELS = listOf("qwen2.5:1.5b")
    /** Kali packages installed automatically inside the proot container. */
    val KALI_TOOLS = listOf("nmap", "sqlmap", "caido-cli")

    private val ANSI = Regex("\u001B\\[[0-9;]*[A-Za-z]")

    fun clean(s: String): String = s.replace(ANSI, "").replace("\r", "")

    /** Parses `ollama list` output into model names (the header line and columns are dropped). */
    fun ollamaModels(out: String): List<String> {
        val rows = clean(out).lines().map { it.trim() }.filter { it.isNotEmpty() }
        return rows.dropWhile { it.startsWith("NAME", true) }
            .map { it.split(Regex("\\s+")).first() }
            .filter { it.isNotBlank() && !it.startsWith("NAME", true) }
            .distinct()
    }

    /** `ollama list` prints a NAME header whenever the binary works (even with zero models). */
    fun ollamaAvailable(listOut: String): Boolean = clean(listOut).lines().any { it.trim().startsWith("NAME", true) }

    /** Parses `proot-distro list` into the installed distribution names (the "* name" rows). */
    fun installedDistros(out: String): List<String> =
        clean(out).lines().map { it.trim() }.filter { it.startsWith("*") }
            .map { it.removePrefix("*").trim().split(Regex("\\s+")).first().lowercase() }
            .filter { it.isNotBlank() }

    /** The command that installs Kali, or null when Kali is already installed. */
    fun kaliInstallCommand(distrosOut: String, prootPresent: Boolean): String? = when {
        !prootPresent -> "pkg install -y proot-distro && proot-distro install kali 2>&1 | tail -n 25"
        "kali" !in installedDistros(distrosOut) -> "proot-distro install kali 2>&1 | tail -n 25"
        else -> null
    }

    /** Installs Ubuntu inside proot-distro when missing (ubuntu: recipes, BugHunter, RAPTOR). */
    fun ubuntuInstallCommand(distrosOut: String, prootPresent: Boolean): String? = when {
        !prootPresent -> null
        "ubuntu" !in installedDistros(distrosOut) -> "proot-distro install ubuntu 2>&1 | tail -n 25"
        else -> null
    }

    fun kaliToolsCheck(): String =
        "proot-distro login kali -- sh -c 'command -v nmap; command -v sqlmap; command -v caido-cli' 2>&1 | tail -n 12"

    /** Executable names found in the `command -v` output. */
    fun kaliTools(out: String): List<String> = clean(out).lines().map { it.trim() }
        .filter { it.startsWith("/") }.map { it.substringAfterLast('/') }.distinct()

    fun missingKaliTools(out: String): List<String> {
        val have = kaliTools(out)
        return KALI_TOOLS.filter { it !in have }
    }

    fun kaliToolsInstallCommand(missing: List<String>): String =
        "proot-distro login kali -- sh -c 'apt-get update >/dev/null 2>&1; DEBIAN_FRONTEND=noninteractive apt-get install -y " +
            missing.joinToString(" ") + " 2>&1 | tail -n 15'"

    /** Parses model manifest paths (relative to <models>/manifests) into Ollama names such as qwen2.5:1.5b. */
    fun diskModels(paths: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in paths) {
            val p = clean(raw).trim().trimStart('.', '/')
            if (p.isBlank() || p.contains("-partial")) continue
            val parts = p.split('/').filter { it.isNotEmpty() }
            if (parts.size < 2) continue
            val tag = parts.last()
            val pre = parts.dropLast(1)
            val name = when {
                pre.size >= 3 && pre[0].contains('.') -> {
                    val ns = pre[1]; val rest = pre.drop(2).joinToString("/")
                    if (ns == "library") rest else ns + "/" + rest
                }
                pre.size == 2 && pre[0] == "library" -> pre[1]
                else -> pre.joinToString("/")
            }
            if (name.isBlank() || tag.isBlank()) continue
            out.add(name + ":" + tag)
        }
        return out.toList()
    }

    /** Lists Ollama model manifests already on the Termux disk (OLLAMA_MODELS or ~/.ollama/models) — works without the server. */
    fun ollamaScanCommand(): String =
        "D=\"\${OLLAMA_MODELS:-\$HOME/.ollama/models}/manifests\"; [ -d \"\$D\" ] && (cd \"\$D\" && find . -type f 2>/dev/null | sed 's#^\\./##' | head -300)"

    /** Serves Ollama when it is not running, then lists its models. */
    fun ollamaStartCommand(): String = "pgrep -x ollama >/dev/null || (nohup ollama serve >/dev/null 2>&1 &); sleep 2; ollama list 2>/dev/null"

    /** Pull the default model when none is installed; null when there is already a model. */
    fun modelPullCommand(have: List<String>): String? =
        if (have.isNotEmpty()) null else "ollama pull " + OLLAMA_MODELS.first()

    /** Command for a recipe step. A blank "start" on a CLI-only tool falls back to its check (never an error). */
    fun stepCommand(r: Recipe, step: String): String = when (step) {
        "install" -> r.install
        "start" -> r.start.ifBlank { r.check }
        else -> r.check
    }

    /** What to run at boot, in order: install the missing ones, then start what has a server. */
    fun bootPlan(recipes: List<Recipe>, status: Map<String, Boolean>): List<Pair<Recipe, String>> {
        val out = ArrayList<Pair<Recipe, String>>()
        for (r in recipes) {
            val ok = status[r.id] ?: false
            when {
                !ok && r.install.isNotBlank() -> {
                    out.add(r to "install")
                    if (r.start.isNotBlank()) out.add(r to "start")
                }
                ok && r.start.isNotBlank() -> out.add(r to "start")
            }
        }
        return out
    }

    /** Built-in recipes the caller does not have yet, compared by name (case-insensitive). */
    fun missingRecipes(existing: List<Recipe>, wanted: List<Recipe>): List<Recipe> {
        val names = existing.map { it.name.trim().lowercase() }.toSet()
        return wanted.filter { it.name.trim().lowercase() !in names }
    }

    /** Deterministic file name for a saved log: aitermux-boot-YYYYMMDD-HHMMSS.txt. */
    fun logFileName(ts: Long): String =
        "aitermux-boot-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date(ts)) + ".txt"

    /** Full text of the log file: a dated header, a rule, then every line. */
    fun logText(lines: List<String>, ts: Long): String {
        val h = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(ts))
        return "AI+Termux — boot log — " + h + "\n" + "=".repeat(40) + "\n" +
            (if (lines.isEmpty()) "(empty)" else lines.joinToString("\n")) + "\n"
    }

    /** "✓ N · ✗ M" over boot log lines. */
    fun summary(lines: List<String>): String {
        val ok = lines.count { it.trimStart().startsWith("✓") }
        val bad = lines.count { it.trimStart().startsWith("✗") }
        return "✓ $ok · ✗ $bad"
    }

    /** Kali Linux via proot-distro inside Termux. */
    fun kaliRecipe(): Recipe = Recipe(uid(), "Kali Linux",
        "pkg install -y proot-distro && proot-distro install kali 2>&1 | tail -n 25", "", 0,
        "proot-distro list 2>/dev/null | grep -Eq '^\\s*\\*\\s*kali'",
        t("Kali Linux بلا روت داخل Termux عبر proot-distro (يحتاج تطبيق Termux الخارجي ومساحة ~1–2GB). يُثبَّت تلقائياً مع nmap وsqlmap وcaido-cli.",
            "Kali Linux rootless inside Termux via proot-distro (needs the external Termux app and ~1–2GB). Installed automatically with nmap, sqlmap and caido-cli."))
}

object BootState {
    @Volatile var running = false
    @Volatile var lastRun = 0L
}

/** Lines of the last bootstrap shown in Settings (kept in memory). */
object BootLog {
    // Plain thread-safe list (NOT Compose snapshot state): a global state created lazily inside a
    // composition crashes with "Reading a state that was created after the snapshot was taken".
    private val items = java.util.concurrent.CopyOnWriteArrayList<String>()
    val lines: List<String> get() = items
    fun push(s: String) {
        items.add(s)
        while (items.size > 200) runCatching { items.removeAt(0) }
    }
    fun clear() { items.clear() }
    /** Last file written by saveBootLogFile (for the “saved to …” line). */
    @Volatile var lastSaved: java.io.File? = null
}

/**
 * Runs the whole automatic bootstrap once per launch (or when forced). Safe to call often: it is skipped
 * while the big Termux setup is still running, and at most once every 30 minutes unless forced.
 */
suspend fun autoBootstrap(act: MainActivity, force: Boolean = false): String {
    if (!force && !Store.autoBootOn) return ""
    if (BootState.running || Store.setupRunning) return ""
    val now = System.currentTimeMillis()
    if (!force && now - BootState.lastRun < 30 * 60_000L) return ""
    BootState.running = true
    BootState.lastRun = now
    val log = ArrayList<String>()
    fun add(s: String) {
        val line = s.trimEnd()
        if (line.isBlank()) return
        log.add(line); BootLog.push(line)
    }
    try {
        add("🔄 " + t("التهيئة التلقائية: أدوات + نماذج + خدمات + مساحة سحابية", "Auto-bootstrap: tools + models + services + cloud space"))
        if (Env.useBuiltin(act)) add("· " + t("البيئة الداخلية للتطبيق", "the app's built-in environment"))

        // 1) every built-in tool is in the recipe list (defaults, reverse engineering, security toolbox, Kali)
        val wanted = defaultRecipes() + reRecipes() + secRecipes() + listOf(Boot.kaliRecipe())
        val added = Boot.missingRecipes(Store.recipes.toList(), wanted)
        if (added.isNotEmpty()) {
            Store.recipes.addAll(added); Store.saveRecipes()
            add("+ " + added.size + " " + t("أداة أُضيفت للقائمة", "tools added to the list"))
        }
        runCatching { importBundledLibrary(act) }.getOrNull()?.let { add(it) }
        val auto = Store.recipes.filter { r -> wanted.any { it.name.equals(r.name, true) } }.toList()

        // 2) check what is already there (one quick check per tool)
        val status = HashMap<String, Boolean>()
        for (r in auto) {
            val cmd = Boot.stepCommand(r, "check")
            if (cmd.isBlank()) { status[r.id] = false; continue }
            val c = if (cmd.startsWith("ubuntu:")) Termux.ub(cmd.removePrefix("ubuntu:").trim()) else cmd
            val x = runCatching { Termux.execWait(act, c, 60_000) }.getOrNull()
            status[r.id] = x != null && x.first == 0
        }

        // 3) install the missing ones, then start the servers
        for ((r, step) in Boot.bootPlan(auto, status)) {
            val out = runCatching { runRecipe(act, r, step) }.getOrElse { "✗ " + (it.message ?: "") }
            val ok = out.trimStart().startsWith("✓")
            add((if (ok) "✓ " else "✗ ") + (if (step == "install") "📦 " else "▶ ") + r.name +
                (if (ok) "" else " → " + out.lines().firstOrNull().orEmpty().take(120)))
        }

        // 4) Kali + its toolbox (skipped when the built-in environment has no proot-distro)
        val pd = runCatching { Termux.execWait(act, "command -v proot-distro >/dev/null && echo PROOT_YES; proot-distro list 2>/dev/null", 60_000) }.getOrNull()
        val proot = pd?.second?.contains("PROOT_YES") == true
        var hasKali = Boot.installedDistros(pd?.second ?: "").contains("kali")
        if (!proot && Env.useBuiltin(act)) {
            add("– " + t("Kali يحتاج تطبيق Termux الخارجي", "Kali needs the external Termux app"))
        } else {
            Boot.kaliInstallCommand(pd?.second ?: "", proot)?.let { cmd ->
                add("🐉 " + t("تثبيت Kali (مرة واحدة، ~1–2GB)…", "Installing Kali (once, ~1–2GB)…"))
                val full = if (proot) cmd else "pkg install -y proot-distro && " + cmd
                val x = runCatching { InstallLock.mutex.withLock { Termux.execWait(act, full, 3_600_000) } }.getOrNull()
                if (x?.first == 0) {
                    hasKali = true
                    add("✓ Kali " + t("مثبّت", "installed"))
                } else add("✗ Kali → " + (x?.second ?: "").lines().lastOrNull { it.isNotBlank() }.orEmpty().take(110))
            }
        }
        if (hasKali) {
            val kt = runCatching { Termux.execWait(act, Boot.kaliToolsCheck(), 180_000) }.getOrNull()
            val miss = Boot.missingKaliTools(kt?.second ?: "")
            if (miss.isNotEmpty()) {
                add("🐉 " + t("أدوات Kali الناقصة: ", "Missing Kali tools: ") + miss.joinToString(", "))
                val x = runCatching { InstallLock.mutex.withLock { Termux.execWait(act, Boot.kaliToolsInstallCommand(miss), 2_400_000) } }.getOrNull()
                add((if (x?.first == 0) "✓ " else "✗ ") + "Kali: " + miss.joinToString(", "))
            } else add("✓ " + t("أدوات Kali جاهزة", "Kali tools ready"))
        }

        // 4b) Ubuntu inside proot-distro (needed by ubuntu: recipes, BugHunter and RAPTOR)
        if (proot) Boot.ubuntuInstallCommand(pd?.second ?: "", proot)?.let { cmd ->
            add("🐧 " + t("تثبيت Ubuntu (مرة واحدة)…", "Installing Ubuntu (once)…"))
            val x = runCatching { InstallLock.mutex.withLock { Termux.execWait(act, cmd, 3_600_000) } }.getOrNull()
            add((if (x?.first == 0) "✓ " else "✗ ") + "Ubuntu" + (if (x?.first != 0) " → " + (x?.second ?: "").lines().lastOrNull { it.isNotBlank() }.orEmpty().take(100) else ""))
        }

        // 5) cloud brain space (created once, then kept in sync)
        val sp = spaces()
        if (sp.isEmpty() && Store.tokens["brain_space_auto"] != "1") {
            val r = runCatching { spaceCreate(t("مساحة الذكاء", "Brain space")) }.getOrNull() ?: "✗"
            add(r.take(140))
            if (r.startsWith("✓")) { Store.tokens["brain_space_auto"] = "1"; Store.save() }
        } else sp.firstOrNull()?.let { s ->
            add(runCatching { spacePush(s) }.getOrNull()?.take(120) ?: "")
            runCatching { if (sbToken() != null) add(sbSync().take(160)) }
        }

        // 6) local models: read what is already on disk first (instant, no server needed), then serve Ollama;
        //    a missing model is pulled in the background — the app never waits for a download
        val diskOut = runCatching { Termux.execWait(act, Boot.ollamaScanCommand(), 60_000) }.getOrNull()
        val disk = Boot.diskModels(diskOut?.second.orEmpty().lines())
        val ol = runCatching { Termux.execWait(act, Boot.ollamaStartCommand(), 90_000) }.getOrNull()
        val listed = Boot.ollamaModels(ol?.second.orEmpty())
        val all = (disk + listed).distinct()
        if (all.isNotEmpty()) {
            linkOllamaDiskModels(all)
            add("✓ ollama: " + all.size + " " + t("نموذج على القرص أُضيفت لمزود Ollama", "models on disk added to the Ollama provider") +
                (if (listed.isEmpty()) " (" + t("الخادم لم يكن يعمل بعد", "server was not up yet") + ")" else ""))
        } else {
            val pull = Boot.modelPullCommand(emptyList())!!
            val model = Boot.OLLAMA_MODELS.first()
            if (Boot.ollamaAvailable(ol?.second.orEmpty()) && Store.tokens["ollama_pull_started"] != model) {
                val x = runCatching { Termux.execWait(act, detached("$pull > ~/aitermux-ollama-pull.log 2>&1"), 30_000) }.getOrNull()
                if (x != null) { Store.tokens["ollama_pull_started"] = model; Store.save() }
                add("⬇ $pull " + t("بدأ التنزيل في الخلفية (التطبيق لا ينتظره)", "download started in the background (the app does not wait)"))
            } else add("– ollama: " + t("لا نماذج على القرص بعد", "no models on disk yet"))
        }

        runCatching { scanLocal(act) }
        runCatching { autoSeedModels() }
        Store.save()
        add("✓ " + t("اكتملت التهيئة", "Bootstrap finished") + " — " + Boot.summary(log))
        return log.joinToString("\n")
    } finally {
        BootState.running = false
    }
}

/** Adds the models found on the Ollama disk to the local Ollama provider at once — no server round-trip needed. */
fun linkOllamaDiskModels(names: List<String>): Int {
    if (names.isEmpty()) return 0
    val base = "http://127.0.0.1:11434"
    val i = Store.provs.indexOfFirst { it.url == base || it.url == "$base/v1" || it.url.startsWith("$base/") }
    if (i >= 0) {
        val cur = Store.provs[i]
        val merged = (cur.models + names).distinct()
        if (merged.size != cur.models.size) Store.provs[i] = Store.merge(cur, merged)
    } else {
        Store.provs.add(Prov(uid(), "Ollama 127.0.0.1:11434", base, "", "termux", names, emptyList(), false, Termux.START))
    }
    Store.save()
    return Store.provs.firstOrNull { it.url == base || it.url == "$base/v1" }?.models?.size ?: names.size
}
