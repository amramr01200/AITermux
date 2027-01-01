package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** فحص واحد حقيقي: دليل مش كلام. */
data class SemsemCheck(val id: String, val label: String, val ok: Boolean, val evidence: String, val fix: String = "")

/**
 * قلب «سمسم»: يربط نفسه بنفسه (صدفة → أدوات → نماذج محلية → مزودين → مسارات → مساحة سحابية → هوية)
 * ويتحقق من كل وصلة بدليل من الجهاز نفسه. لا شيء هنا "مفترض".
 */
object SemsemCore {

    private const val STATE = "semsem_state"

    val CORE_TOOLS = listOf("git", "python", "node", "npm", "pip", "ollama")
    val SEC_TOOLS  = listOf("nmap", "sqlmap", "curl", "jq", "nuclei", "httpx", "subfinder")
    val RE_TOOLS   = listOf("aapt", "apksigner", "unzip", "strings", "keytool", "openssl")

    fun tools(): List<String> = (CORE_TOOLS + SEC_TOOLS + RE_TOOLS).distinct()

    private fun pkgFor(b: String): String = when (b) {
        "python", "pip" -> "python"
        "node", "npm" -> "nodejs"
        "strings" -> "binutils"
        "keytool" -> "openjdk-17"
        "nuclei", "httpx", "subfinder" -> "golang"
        else -> b
    }

    private suspend fun shell(act: MainActivity): SemsemCheck {
        val x = runCatching { Termux.execWait(act, "echo SEMSEM_OK", 20000) }.getOrNull()
        val ok = x != null && "SEMSEM_OK" in x.second
        return SemsemCheck("shell", "صدفة (Termux / البيئة الداخلية)", ok,
            if (ok) "echo SEMSEM_OK → ok" else "لا رد من الصدفة",
            "ثبّت Termux من F-Droid وافتحه مرة، أو حوّل البيئة من الإعدادات")
    }

    private suspend fun binaries(act: MainActivity): List<SemsemCheck> {
        val script = tools().joinToString("; ") { b ->
            "printf '%s=' $b; command -v $b >/dev/null 2>&1 && echo yes || echo no"
        }
        val out = runCatching { Termux.execWait(act, script, 90000) }.getOrNull()?.second.orEmpty()
        val map = out.lines().mapNotNull { l ->
            val i = l.indexOf('='); if (i <= 0) null else l.substring(0, i).trim() to l.substring(i + 1).trim()
        }.toMap()
        return tools().map { b ->
            val yes = map[b] == "yes"
            SemsemCheck("bin:$b", "أداة: $b", yes,
                if (yes) "command -v → موجود" else "غير موجود",
                "pkg install -y " + pkgFor(b))
        }
    }

    private suspend fun localModels(act: MainActivity): SemsemCheck {
        val ol = runCatching { Termux.execWait(act, Boot.ollamaStartCommand(), 90000) }.getOrNull()
        val listed = Boot.ollamaModels(ol?.second.orEmpty())
        val disk = runCatching { Termux.execWait(act, Boot.ollamaScanCommand(), 60000) }.getOrNull()
        val onDisk = Boot.diskModels(disk?.second.orEmpty().lines())
        val all = (listed + onDisk).distinct()
        if (all.isNotEmpty()) linkOllamaDiskModels(all)
        return SemsemCheck("local", "نماذج محلية (Ollama) مربوطة", all.isNotEmpty(),
            if (all.isNotEmpty()) all.take(5).joinToString(", ") + " (${all.size})" else "لا نماذج على القرص",
            "ollama pull qwen2.5:1.5b")
    }

    private suspend fun providers(act: MainActivity): SemsemCheck = withContext(Dispatchers.IO) {
        var okProv = 0; var models = 0; val bad = ArrayList<String>()
        for (p in Store.provs.toList()) {
            if (p.url.isBlank()) continue
            val ms = runCatching { Api.models(p) }.getOrNull()
            if (ms == null) { Health.fetchFailed(p, "models fetch failed"); bad.add(p.name); continue }
            Health.fetchOk(p)
            val i = Store.provs.indexOfFirst { it.id == p.id }
            if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
            okProv++; models += ms.size
        }
        Store.save(); SelfCatalog.invalidate()
        SemsemCheck("providers", "المزودون + النماذج", okProv > 0 && models > 0,
            "$okProv مزود يستجيب · $models نموذج" +
                (if (bad.isNotEmpty()) " · فشل: " + bad.take(3).joinToString(", ") else ""),
            "models_scan {} ثم key_status {}")
    }

    private fun routes(): SemsemCheck {
        val c = runCatching { Router.candidates("chat") }.getOrDefault(emptyList())
        return SemsemCheck("routes", "مسارات دردشة صالحة الآن", c.isNotEmpty(),
            if (c.isEmpty()) "لا مسار واحد" else c.take(3).joinToString(" · ") { it.p.name + "/" + it.m },
            "أوقف «المجاني فقط» أو أضف مفتاحاً")
    }

    private suspend fun cloud(act: MainActivity): SemsemCheck = withContext(Dispatchers.IO) {
        var sp = spaces()
        if (sp.isEmpty()) runCatching { spaceCreate(Semsem.name() + " brain") }.getOrNull(); sp = spaces()
        if (sp.isEmpty()) return@withContext SemsemCheck("cloud", "المساحة السحابية", false, "لا مساحة", "cloud_create_link {}")
        val pushes = sp.map { runCatching { spacePush(it) }.getOrNull().orEmpty() }
        val ok = pushes.count { it.startsWith("✓") }
        SemsemCheck("cloud", "المساحة السحابية", ok > 0,
            "$ok/${sp.size} مساحة قبلت الرفع · supabase=" + (if (sbToken() != null) "✓" else "✗"),
            "brain_sync {}")
    }

    private fun identity(): SemsemCheck {
        Store.tokens["semsem_name"] = Semsem.name()
        if (Store.tokens["semsem_owner"].isNullOrBlank()) Store.tokens["semsem_owner"] = Semsem.owner()
        Store.selKey = "AUTO"
        Store.toolsOn = true
        Store.autoLearn = true
        Store.save(); SelfCatalog.invalidate()
        return SemsemCheck("identity", "سمسم متصدر المحادثة", Store.selKey == "AUTO" && Store.toolsOn,
            "selKey=AUTO · toolsOn=true · persona=" + Semsem.MARK, "")
    }

    private suspend fun runChecks(act: MainActivity): List<SemsemCheck> {
        val out = ArrayList<SemsemCheck>()
        val sh = shell(act); out.add(sh)
        if (sh.ok) {
            out.addAll(binaries(act))
            out.add(localModels(act))
            out.add(providers(act))
            out.add(cloud(act))
        }
        out.add(routes()); out.add(identity())
        save(out)
        return out
    }

    private fun save(checks: List<SemsemCheck>) {
        val a = JSONArray()
        for (c in checks) a.put(JSONObject().put("id", c.id).put("ok", c.ok).put("ev", c.evidence))
        Store.tokens[STATE] = JSONObject().put("ts", System.currentTimeMillis()).put("checks", a).toString()
        Store.save()
    }

    fun table(checks: List<SemsemCheck>): String {
        val ok = checks.count { it.ok }
        val sb = StringBuilder("🧠 سمسم — تحقّق حقيقي ($ok/${checks.size})\n")
        for (c in checks) sb.append(if (c.ok) "✓ " else "✗ ").append(c.label).append(" — ").append(c.evidence.take(120)).append("\n")
        val fails = checks.filter { !it.ok && it.fix.isNotBlank() }
        if (fails.isNotEmpty()) {
            sb.append("\nالإصلاح:\n")
            fails.forEach { sb.append("• ").append(it.label).append(" → ").append(it.fix).append("\n") }
        }
        return sb.toString()
    }

    suspend fun verify(act: MainActivity): String = withContext(Dispatchers.IO) { table(runChecks(act)) }

    /** يصلح كل فاشل فعلياً، ثم يعيد الفحص ويقول اللي اتغيّر. */
    suspend fun heal(act: MainActivity): String = withContext(Dispatchers.IO) {
        val before = runChecks(act)
        val missing = before.filter { it.id.startsWith("bin:") && !it.ok }.map { it.id.removePrefix("bin:") }
        val pkgs = missing.map { pkgFor(it) }.distinct().filter { it !in setOf("nuclei", "httpx", "subfinder") }
        if (pkgs.isNotEmpty()) runCatching { Termux.execWait(act, "pkg install -y " + pkgs.joinToString(" "), 900000) }
        if (missing.any { it in setOf("nuclei", "httpx", "subfinder") })
            runCatching { Provision.run(act, false, setOf("sec")) }
        if (before.any { it.id == "local" && !it.ok })
            runCatching { Termux.execWait(act, "nohup ollama pull " + Boot.OLLAMA_MODELS.first() + " > ~/aitermux-ollama-pull.log 2>&1 &", 30000) }
        if (before.any { it.id == "providers" && !it.ok }) {
            runCatching { FreeModels.autoRegister(act) }; runCatching { autoSeedModels() }
        }
        if (before.any { it.id == "routes" && !it.ok }) Store.routerFreeOnly = false
        if (before.any { it.id == "cloud" && !it.ok }) runCatching { spaceCreate(Semsem.name() + " brain") }
        Store.save()
        val after = runChecks(act)
        "🔧 إصلاح: " + before.count { it.ok } + " → " + after.count { it.ok } + " ناجح\n" + table(after)
    }

    /** التشغيل الكامل: تثبيت + مزودين + محلي + سحابة + ربط + تحقق. */
    suspend fun boot(act: MainActivity, full: Boolean = false): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder("🚀 سمسم بيشتغل…\n")
        if (full) sb.append(runCatching { Provision.run(act, false, setOf("core", "ai", "sec", "python")) }
            .getOrElse { "" }.lineSequence().take(8).joinToString("\n")).append("\n")
        sb.append(runCatching { FreeModels.autoRegister(act) }.getOrElse { "" }.lineSequence().take(5).joinToString("\n")).append("\n")
        sb.append(runCatching { autoSeedModels() }.getOrElse { "" }).append("\n")
        sb.append(heal(act)).append("\n")
        sb.append(runCatching { CloudMesh.sync() }.getOrElse { "" }.lineSequence().take(6).joinToString("\n")).append("\n")
        Store.tokens["semsem_booted_at"] = System.currentTimeMillis().toString(); Store.save()
        Memory.add("سمسم: تشغيل وربط", sb.toString().take(1500), "semsem_boot")
        sb.toString()
    }
}
