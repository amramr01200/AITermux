package com.aitermux
import kotlinx.coroutines.launch

/** Picks the best available model for each request type, and learns from what worked. */
object Router {
    val TASKS = listOf("code", "design", "reason", "translate", "summary", "vision", "chat")

    fun label(task: String): String = when (task) {
        "code" -> t("برمجة", "Code"); "design" -> t("تصميم وصفحات", "Design"); "reason" -> t("تفكير ومنطق", "Reasoning")
        "translate" -> t("ترجمة", "Translation"); "summary" -> t("تلخيص", "Summary"); "vision" -> t("صور", "Vision"); else -> t("محادثة", "Chat")
    }

    private val rxDesign = Regex("(?i)\\b(html|css|landing|website|web page|ui|ux|mockup|layout)\\b|صفحة|تصميم|واجهة|موقع|إعلان")
    private val rxCode = Regex("(?i)\\b(code|function|class|bug|compile|python|kotlin|java|javascript|typescript|sql|regex|script|api|git|bash|docker)\\b|كود|برمج|دالة|سكربت|```|def |import ")
    private val rxReason = Regex("(?i)\\b(prove|solve|calculate|equation|logic|theorem|step by step|math)\\b|احسب|معادلة|حل |منطق|برهن|استنتج")
    private val rxTranslate = Regex("(?i)\\b(translate|translation)\\b|ترجم|ترجمة")
    private val rxSummary = Regex("(?i)\\b(summari[sz]e|summary|tl;dr)\\b|لخص|تلخيص|ملخص")
    private val sizeRx = Regex("(\\d{1,3})b")

    fun classify(text: String, hasImages: Boolean, design: Boolean): String = when {
        hasImages -> "vision"
        design || rxDesign.containsMatchIn(text) -> "design"
        rxCode.containsMatchIn(text) -> "code"
        rxReason.containsMatchIn(text) -> "reason"
        rxTranslate.containsMatchIn(text) -> "translate"
        rxSummary.containsMatchIn(text) || text.length > 6000 -> "summary"
        else -> "chat"
    }

    private fun skey(task: String, r: Route) = task + "|" + r.key

    private fun stat(task: String, r: Route): Triple<Int, Int, Long> {
        val p = Store.taskStats[skey(task, r)]?.split(',') ?: return Triple(0, 0, 0L)
        return Triple(p.getOrNull(0)?.toIntOrNull() ?: 0, p.getOrNull(1)?.toIntOrNull() ?: 0, p.getOrNull(2)?.toLongOrNull() ?: 0L)
    }

    private fun has(id: String, vararg k: String) = k.any { it in id }

    /** Check if a provider is exhausted */
    private fun isProviderExhausted(p: Prov): Boolean {
        if (p.key.isBlank()) return false
        
        val badCount = Store.bad.filterKeys { it.startsWith(p.id + "|") }.size
        val okCount = Store.okAt.filterKeys { it.startsWith(p.id + "|") }.size
        
        if (badCount > 5) return true
        if (okCount > 0 && badCount > okCount * 2) return true
        
        val badMsgs = Store.bad.values.filter { it.startsWith(p.id + "|") }
        val quotaErrors = badMsgs.count { 
            "quota" in it.lowercase() || "limit" in it.lowercase() || 
            "payment" in it.lowercase() || "insufficient" in it.lowercase() ||
            "invalid" in it.lowercase() || "expired" in it.lowercase()
        }
        
        return quotaErrors >= 3
    }

    fun score(task: String, r: Route): Double {
        val id = r.m.lowercase()
        var s = if (Health.tier(r.key) == 0) 3.0 else 0.5
        
        if (isProviderExhausted(r.p)) {
            s -= 100.0
            return s
        }
        
        if (r.free) s += 1.5
        if (task == "vision") { if (!isVision(r.m)) return -100.0; s += 3.0 }
        val size = sizeRx.find(id)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        when (task) {
            "code" -> { if (has(id, "coder", "code", "codestral", "devstral", "deepseek")) s += 2.0; s += minOf(size, 120) / 60.0 }
            "reason" -> { if (has(id, "r1", "reason", "think", "qwq", "o1", "o3", "o4", "opus", "gpt-5")) s += 2.0; s += minOf(size, 120) / 60.0 }
            "design" -> { if (has(id, "claude", "gemini", "gpt", "glm", "kimi", "qwen3-coder")) s += 1.0; s += minOf(size, 120) / 60.0 }
            "translate" -> if (has(id, "gemma", "gpt", "claude", "qwen", "gemini", "mistral")) s += 1.0
            "summary" -> if (has(id, "gemini", "flash", "long", "128k", "claude")) s += 1.0
            "chat" -> if (has(id, "flash", "mini", "instruct", "chat")) s += 0.5
        }
        s += minOf(Fresh.parse(r.m)?.second ?: 0, 6) * 0.15
        if (r.p.kind == "claudecode" || r.p.kind == "opencode" || r.p.kind == "kilo") s -= 3.0
        val (ok, fail, ms) = stat(task, r)
        if (ok + fail > 0) s += 4.0 * ((ok + 1.0) / (ok + fail + 2.0) - 0.5)
        if (ok >= 2 && ms in 1..8000) s += 0.5
        return s
    }

    fun candidates(task: String): List<Route> {
        Fresh.prepare()
        val out = ArrayList<Pair<Route, Double>>()
        for (p in Store.provs) {
            if (isProviderExhausted(p)) continue
            if (p.kind == "dify") continue
            for (m in p.models) {
                if (Api.NON_CHAT.containsMatchIn(m) || Fresh.stale(m)) continue
                val r = Route(p, m, isFreeRoute(p, m), listOf(0))
                if (r.key in Store.routeOff || Health.tier(r.key) == 2) continue
                if (Store.routerFreeOnly && !enabledRoute(r)) continue
                val sc = score(task, r)
                if (sc > -50) out.add(r to sc)
            }
        }
        return out.sortedByDescending { it.second }.map { it.first }
    }

    fun record(task: String, r: Route, ok: Boolean, ms: Long) {
        val (o, f, avg) = stat(task, r)
        val navg = if (ok) (if (o == 0) ms else (avg * 3 + ms) / 4) else avg
        Store.taskStats[skey(task, r)] = "${if (ok) o + 1 else o},${if (ok) f else f + 1},$navg"
        Store.saveRecipes()
    }
}

/** Tries the best routes with smart failover and auto-recovery. */
suspend fun autoCall(act: MainActivity, h: List<Msg>, imgs: List<String>, task: String, only: ((Route) -> Boolean)? = null): Result<String> {
    val hx = Semsem.prepare(h)
    val cands = Router.candidates(task).let { c -> if (only == null) c else c.filter(only) }.take(10)
    
    if (cands.isEmpty()) return Result.failure<String>(Exception(t("لا توجد نماذج صالحة. أضف مزودين أو أوقف المجاني فقط.", "No usable model. Add providers or turn off Free only.")))
    
    var lastErr = ""
    var exhaustedProviders = mutableSetOf<String>()
    
    for (r in cands) {
        if (r.p.id in exhaustedProviders) continue
        
        val t0 = System.currentTimeMillis()
        val res = callRoute(act, r.p, r.m, hx, imgs)
        val ms = System.currentTimeMillis() - t0
        
        Health.record(r.p, r.m, res)
        Router.record(task, r, res.isSuccess, ms)
        
        if (res.isSuccess) { 
            Store.lastRoute = r.p.name + " · " + r.m + " [" + task + "]"
            Store.save()
            return res 
        }
        
        lastErr = res.exceptionOrNull()?.message ?: ""
        
        val errMsg = lastErr.lowercase()
        if ("quota" in errMsg || "limit" in errMsg || "payment" in errMsg || 
            "invalid" in errMsg || "expired" in errMsg || "401" in errMsg || "403" in errMsg) {
            exhaustedProviders.add(r.p.id)
            Store.bad[r.key] = lastErr.take(200)
            Store.save()
        }
    }
    
    if (exhaustedProviders.isNotEmpty()) {
        Store.appScope.launch {
            SelfEvolve.smartProviderSwitch(act)
        }
    }
    
    return Result.failure<String>(Exception(t("فشلت كل النماذج. آخر خطأ: ", "All models failed. Last error: ") + lastErr))
}
