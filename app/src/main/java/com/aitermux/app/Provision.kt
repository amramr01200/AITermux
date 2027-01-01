package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** عنصر واحد في كتالوج التثبيت الشامل. */
data class ProvItem(
    val id: String,
    val name: String,
    val kind: String,
    val check: String,
    val install: String,
    val group: String = "core",
    val note: String = ""
)

/**
 * التثبيت الشامل: يتصل بـ Termux، يفحص كل ما يملكه التطبيق، يثبّت الناقص فقط،
 * يحفظ النتيجة في المكتبة (فلا يُنزَّل شيء مرتين)، ثم يعطيك تقريراً كاملاً
 * بما نجح وما فشل ومع أمر الإصلاح لكل فاشل.
 */
object Provision {

    private const val KEY = "prov_state"
    private const val DONE = "prov_done"
    private const val LOG = "prov_log"

    // ── الكتالوج ────────────────────────────────────────────────────────────────
    private fun pkg(name: String, group: String = "core", bin: String = name) =
        ProvItem("pkg:$name", name, "pkg", "command -v $bin", "pkg install -y $name", group)

    private fun pip(p: String, group: String = "python", mod: String = p) =
        ProvItem("pip:$p", p, "pip", "python -c \"import $mod\" 2>/dev/null", "pip install --upgrade --no-input $p", group)

    private fun npm(p: String, group: String = "node", bin: String = "") =
        ProvItem(
            "npm:$p", p, "npm",
            if (bin.isBlank()) "npm ls -g --depth=0 2>/dev/null | grep -q \"$p\"" else "command -v $bin",
            "npm install -g $p", group
        )

    private fun go(path: String, bin: String, group: String = "sec") =
        ProvItem(
            "go:$bin", bin, "go", "command -v $bin",
            "go install $path@latest >/dev/null 2>&1; ln -sf \$HOME/go/bin/$bin \$PREFIX/bin/$bin 2>/dev/null; command -v $bin",
            group, "يحتاج golang. لو فشل: pkg install golang ثم أعد المحاولة."
        )

    val CATALOG: List<ProvItem> = listOf(
        // ── أساسيات ──
        pkg("git"), pkg("curl"), pkg("wget"), pkg("jq"), pkg("tar"), pkg("unzip"), pkg("zip"),
        pkg("coreutils"), pkg("findutils"), pkg("less"), pkg("file"), pkg("tree"), pkg("ncdu"),
        pkg("ripgrep", "core", "rg"), pkg("fd"), pkg("fzf"), pkg("tmux"), pkg("htop"), pkg("rsync"),
        pkg("openssl"), pkg("gnupg", "core", "gpg"), pkg("ca-certificates", "core", "openssl"),
        pkg("nano"), pkg("vim"), pkg("bat"), pkg("openssh", "core", "ssh"),
        pkg("termux-api"), pkg("git-lfs", "core", "git-lfs"),

        // ── برمجة ──
        pkg("python"), pkg("nodejs", "dev", "node"), pkg("clang", "dev", "clang"),
        pkg("make", "dev", "make"), pkg("cmake", "dev", "cmake"), pkg("pkg-config", "dev", "pkg-config"),
        pkg("binutils", "dev", "ld"), pkg("golang", "dev", "go"), pkg("rust", "dev", "rustc"),
        pkg("sqlite", "dev", "sqlite3"), pkg("libxml2", "dev", "xml2-config"), pkg("libxslt", "dev", "xslt-config"),

        // ── شبكات وأمن ──
        pkg("nmap", "sec"), pkg("sqlmap", "sec"), pkg("dnsutils", "sec", "dig"), pkg("whois", "sec"),
        pkg("net-tools", "sec", "netstat"), pkg("traceroute", "sec"), pkg("tcpdump", "sec"),
        pkg("socat", "sec"), pkg("netcat-openbsd", "sec", "nc"), pkg("hydra", "sec"), pkg("nikto", "sec"),
        pkg("proot-distro", "sec"),

        // ── وسائط ──
        pkg("ffmpeg", "media"), pkg("imagemagick", "media", "convert"),

        // ── بايثون ──
        pip("requests"), pip("httpx"), pip("beautifulsoup4", "python", "bs4"), pip("lxml"),
        pip("pandas"), pip("numpy"), pip("matplotlib"), pip("scikit-learn", "python", "sklearn"),
        pip("openai"), pip("anthropic"), pip("google-generativeai", "python", "google.generativeai"),
        pip("tqdm"), pip("rich"), pip("python-dotenv", "python", "dotenv"), pip("pyyaml", "python", "yaml"),
        pip("fastapi"), pip("uvicorn"), pip("flask"), pip("jinja2"),
        pip("pypdf"), pip("python-docx", "python", "docx"), pip("openpyxl"),
        pip("yt-dlp", "media", "yt_dlp"), pip("kaggle"),
        pip("aider-chat", "ai", "aider"), pip("llm", "ai"),
        pip("duckduckgo-search", "ai", "duckduckgo_search"), pip("trafilatura"),

        // ── node ──
        npm("typescript", "node", "tsc"), npm("ts-node", "node", "ts-node"), npm("nodemon", "node", "nodemon"),
        npm("pm2", "node", "pm2"), npm("axios"), npm("express"), npm("cheerio", "node", "cheerio"),
        npm("prettier", "node", "prettier"), npm("eslint", "node", "eslint"),

        // ── وكلاء ذكاء مجانيون ──
        npm("@anthropic-ai/claude-code", "ai", "claude"),
        npm("opencode-ai", "ai", "opencode"),
        npm("@google/gemini-cli", "ai", "gemini"),
        npm("@openai/codex", "ai", "codex"),
        npm("@kilocode/cli", "ai", "kilo"),
        pkg("ollama", "ai"),

        // ── أدوات فحص (Go) ──
        go("github.com/projectdiscovery/nuclei/v3/cmd/nuclei", "nuclei"),
        go("github.com/projectdiscovery/httpx/cmd/httpx", "httpx"),
        go("github.com/projectdiscovery/subfinder/v2/cmd/subfinder", "subfinder"),
        go("github.com/projectdiscovery/katana/cmd/katana", "katana"),
        go("github.com/projectdiscovery/naabu/v2/cmd/naabu", "naabu"),
        go("github.com/projectdiscovery/dnsx/cmd/dnsx", "dnsx"),
        go("github.com/projectdiscovery/tlsx/cmd/tlsx", "tlsx"),
        go("github.com/ffuf/ffuf/v2", "ffuf")
    )

    // ── الحالة ──────────────────────────────────────────────────────────────────
    fun state(): JSONObject = runCatching { JSONObject(Store.tokens[KEY] ?: "{}") }.getOrElse { JSONObject() }
    private fun saveState(o: JSONObject) { Store.tokens[KEY] = o.toString(); Store.save() }
    fun isDone(): Boolean = Store.tokens[DONE] == "1"
    fun markDone() { Store.tokens[DONE] = "1"; Store.save() }
    fun groups(): List<String> = CATALOG.map { it.group }.distinct()
    fun lastLog(): String = Store.tokens[LOG] ?: ""

    private fun log(s: String) { Store.tokens[LOG] = s.take(20000); Store.save() }

    /** ملخص سريع للحالة. */
    fun status(): String {
        val st = state()
        val ok = CATALOG.count { st.optString(it.id) == "ok" }
        val fail = CATALOG.count { st.optString(it.id) == "fail" }
        val sb = StringBuilder()
        sb.append(t("📦 التثبيت الشامل\n", "📦 Provisioning\n"))
        sb.append(t("مثبّت ويعمل: ", "installed & working: ")).append(ok).append("/").append(CATALOG.size).append("\n")
        sb.append(t("فشل: ", "failed: ")).append(fail).append("\n")
        sb.append(t("اكتمل أول مرة: ", "completed once: ")).append(if (isDone()) t("نعم", "yes") else t("لا", "no")).append("\n")
        if (fail > 0) {
            sb.append("\n").append(t("الفاشل:", "Failed:"))
            CATALOG.filter { st.optString(it.id) == "fail" }.take(20).forEach {
                sb.append("\n• ").append(it.name).append(" → ").append(it.install)
            }
        }
        sb.append("\n\n").append(t("المجموعات: ", "groups: ")).append(groups().joinToString(", "))
        return sb.toString()
    }

    /**
     * التشغيل الكامل. [onlyGroups] فارغة = كل الكتالوج.
     * يعيد التقرير النصي الكامل.
     */
    suspend fun run(
        act: MainActivity,
        force: Boolean = false,
        onlyGroups: Set<String> = emptySet(),
        register: Boolean = true,
        onStep: (String) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val items = CATALOG.filter { onlyGroups.isEmpty() || it.group in onlyGroups }
        val sb = StringBuilder()
        sb.append(t("📦 التثبيت الشامل — AI+Termux\n", "📦 Full provisioning — AI+Termux\n"))
        sb.append("• ").append(t("البيئة: ", "environment: ")).append(Env.activeName(act)).append("\n")
        sb.append("• ").append(t("العناصر: ", "items: ")).append(items.size).append("\n\n")

        onStep(t("فحص الاتصال بصدفة…", "checking the shell…"))
        val probe = runCatching { Termux.execWait(act, "echo PROV_OK", 25000) }.getOrNull()
        if (probe == null || "PROV_OK" !in probe.second) {
            val msg = sb.append("✗ ").append(
                t(
                    "لا صدفة متاحة. ثبّت Termux من F-Droid، افتحه مرة واحدة، ثم افتح التطبيق وامنح صلاحية RUN_COMMAND.",
                    "No shell reachable. Install Termux from F-Droid, open it once, then open this app and grant RUN_COMMAND."
                )
            ).toString()
            log(msg); return@withContext msg
        }

        if (Env.useBuiltin(act)) {
            sb.append("⚠ ").append(
                t(
                    "البيئة الداخلية لا تدعم pkg/pip/npm — التثبيت سيفشل. حوّل إلى Termux الخارجي من الإعدادات ← البيئة.",
                    "The built-in environment has no pkg/pip/npm — installs will fail. Switch to external Termux in Settings → Environment."
                )
            ).append("\n\n")
        }

        // 1) فحص الموجود
        onStep(t("فحص المثبّت مسبقاً…", "scanning what already exists…"))
        val checkScript = items.joinToString("\n") {
            "( ${it.check} ) >/dev/null 2>&1 && echo \"${it.id}=1\" || echo \"${it.id}=0\""
        }
        val present = HashSet<String>()
        runCatching { Termux.execWait(act, checkScript, 240000) }.getOrNull()?.second?.lines()?.forEach { line ->
            if (line.endsWith("=1")) present.add(line.substringBefore('='))
        }

        val already = items.filter { it.id in present && !force }
        val missing = items.filter { it.id !in present || force }
        sb.append("✓ ").append(t("موجود مسبقاً: ", "already present: ")).append(already.size).append("\n")
        sb.append("… ").append(t("يحتاج تثبيتاً: ", "to install: ")).append(missing.size).append("\n\n")

        val st = state()
        already.forEach { st.put(it.id, "ok") }

        // 2) حزم Termux
        val pkgs = missing.filter { it.kind == "pkg" }.map { it.name }
        if (pkgs.isNotEmpty()) {
            onStep(t("تحديث فهارس الحزم…", "updating the package index…"))
            runCatching { Termux.execWait(act, "pkg update -y >/dev/null 2>&1; true", 900000) }
            val chunks = pkgs.chunked(6)
            chunks.forEachIndexed { i, chunk ->
                onStep(t("تثبيت الحزم ", "installing packages ") + (i + 1) + "/" + chunks.size)
                val r = runCatching { Termux.execWait(act, "pkg install -y " + chunk.joinToString(" "), 900000) }.getOrNull()
                val ok = r != null && (r.first == 0 || "already installed" in r.second)
                chunk.forEach { n -> st.put("pkg:$n", if (ok) "ok" else "fail") }
                sb.append(if (ok) "✓ " else "✗ ").append("pkg: ").append(chunk.joinToString(", ")).append("\n")
                if (!ok) sb.append("   ").append((r?.second ?: "").takeLast(180).replace("\n", " ")).append("\n")
            }
        }

        // 3) بايثون
        val pips = missing.filter { it.kind == "pip" }.map { it.name }
        if (pips.isNotEmpty()) {
            val chunks = pips.chunked(6)
            chunks.forEachIndexed { i, chunk ->
                onStep(t("تثبيت بايثون ", "installing python ") + (i + 1) + "/" + chunks.size)
                val r = runCatching { Termux.execWait(act, "pip install --upgrade --no-input " + chunk.joinToString(" "), 900000) }.getOrNull()
                val ok = r != null && r.first == 0
                chunk.forEach { n -> st.put("pip:$n", if (ok) "ok" else "fail") }
                sb.append(if (ok) "✓ " else "✗ ").append("pip: ").append(chunk.joinToString(", ")).append("\n")
                if (!ok) sb.append("   ").append((r?.second ?: "").takeLast(180).replace("\n", " ")).append("\n")
            }
        }

        // 4) node
        val npms = missing.filter { it.kind == "npm" }.map { it.name }
        if (npms.isNotEmpty()) {
            val chunks = npms.chunked(4)
            chunks.forEachIndexed { i, chunk ->
                onStep(t("تثبيت node ", "installing node ") + (i + 1) + "/" + chunks.size)
                val r = runCatching { Termux.execWait(act, "npm install -g " + chunk.joinToString(" "), 900000) }.getOrNull()
                val ok = r != null && r.first == 0
                chunk.forEach { n -> st.put("npm:$n", if (ok) "ok" else "fail") }
                sb.append(if (ok) "✓ " else "✗ ").append("npm: ").append(chunk.joinToString(", ")).append("\n")
                if (!ok) sb.append("   ").append((r?.second ?: "").takeLast(180).replace("\n", " ")).append("\n")
            }
        }

        // 5) أدوات Go (واحداً واحداً — بطيئة)
        missing.filter { it.kind == "go" }.forEach { item ->
            onStep(t("تثبيت ", "installing ") + item.name)
            val r = runCatching { Termux.execWait(act, item.install, 900000) }.getOrNull()
            val ok = r != null && r.first == 0 && "command -v" !in (r.second)
            st.put(item.id, if (ok) "ok" else "fail")
            sb.append(if (ok) "✓ " else "✗ ").append("go: ").append(item.name).append("\n")
        }

        // 6) تحقق نهائي
        onStep(t("تحقق نهائي…", "final verification…"))
        val now = HashSet<String>()
        runCatching { Termux.execWait(act, checkScript, 240000) }.getOrNull()?.second?.lines()?.forEach { line ->
            if (line.endsWith("=1")) now.add(line.substringBefore('='))
        }
        val okItems = items.filter { it.id in now }
        val failItems = items.filter { it.id !in now }
        okItems.forEach { st.put(it.id, "ok") }
        failItems.forEach { if (st.optString(it.id) != "ok") st.put(it.id, "fail") }
        saveState(st)

        // 7) التقرير
        sb.append("\n══════════ ").append(t("التقرير النهائي", "Final report")).append(" ══════════\n")
        sb.append("✅ ").append(t("مثبّت ويعمل: ", "installed & working: ")).append(okItems.size).append("/").append(items.size).append("\n")
        sb.append("⏱ ").append(t("المدة: ", "duration: ")).append((System.currentTimeMillis() - t0) / 1000).append(t(" ثانية", "s")).append("\n")

        if (failItems.isNotEmpty()) {
            sb.append("\n❌ ").append(t("لم يكتمل — والأمر الذي يعالجه:", "not completed — and the command that fixes it:")).append("\n")
            failItems.forEach {
                sb.append("• ").append(it.name).append("  [").append(it.kind).append("]\n")
                sb.append("   → ").append(it.install).append("\n")
                if (it.note.isNotBlank()) sb.append("   💡 ").append(it.note).append("\n")
            }
        }

        // 8) المكتبة: وصفات دائمة فلا يُنزَّل شيء مرتين
        var added = 0
        okItems.filter { it.kind == "pkg" || it.kind == "go" }.forEach { item ->
            val nm = "pkg:" + item.name
            if (Store.recipes.none { it.name.equals(nm, true) }) {
                Store.recipes.add(
                    Recipe(uid(), nm, item.install, "", 0, "command -v " + item.name,
                        t("مثبّت تلقائياً — لا يحتاج تنزيلاً ثانياً", "auto-provisioned — never downloaded again"))
                )
                added++
            }
        }
        if (added > 0) Store.saveRecipes()
        sb.append("\n📚 ").append(t("أُضيف إلى المكتبة: ", "added to the library: ")).append(added)
            .append(t(" وصفة دائمة", " permanent recipe(s)")).append("\n")

        // 9) يفهم ما لديه
        onStep(t("جرد البيئة…", "inventorying the environment…"))
        runCatching { Store.inventory = scanInventory(act) }
        Memory.add(t("بيئة كاملة (تثبيت شامل)", "full environment (provisioning)"), sb.toString().take(1800), "provision")

        // 10) يدمج: نماذج + دماغ
        if (register) {
            onStep(t("تسجيل النماذج المجانية…", "registering free models…"))
            val reg = runCatching { FreeModels.autoRegister(act) }.getOrElse { "✗ " + (it.message ?: "") }
            sb.append("\n🤖 ").append(reg.lineSequence().take(6).joinToString(" · ")).append("\n")
            onStep(t("مزامنة الدماغ السحابي…", "syncing the cloud brain…"))
            val sync = runCatching { CloudMesh.sync() }.getOrElse { "✗ " + (it.message ?: "") }
            sb.append("🧠 ").append(sync.lineSequence().take(5).joinToString(" · ")).append("\n")
        }

        if (failItems.isEmpty()) markDone()
        val out = sb.toString()
        log(out)
        out
    }

    /** يُشغَّل تلقائياً مرة واحدة عند أول تشغيل للتطبيق. */
    suspend fun ensure(act: MainActivity) {
        if (isDone()) return
        if (Store.tokens["prov_auto"] == "0") return
        runCatching { run(act) }
    }
}
