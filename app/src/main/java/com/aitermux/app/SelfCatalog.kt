package com.aitermux

/**
 * كتالوج حي: وصف دقيق لما يملكه المساعد فعلاً الآن — مزودين، نماذج، أدوات، وصفات،
 * مهارات، مساحات سحابية، وذاكرة. يُبنى من ذاكرة التطبيق فقط (سريع، بلا شل)،
 * ويُخزَّن مؤقتاً 60 ثانية.
 */
object SelfCatalog {

    private const val TTL = 60_000L
    @Volatile private var cached = ""
    @Volatile private var at = 0L

    /** يفرّغ الكاش — نادِه بعد أي تغيير في المزودين/الأدوات/المساحات. */
    fun invalidate() { cached = ""; at = 0L }

    fun text(): String {
        val now = System.currentTimeMillis()
        if (cached.isNotBlank() && now - at < TTL) return cached
        val s = runCatching { build() }.getOrElse { "## SELF-CATALOG\n(error: ${it.message})" }
        cached = s; at = now
        return s
    }

    private fun host(u: String): String =
        u.substringAfter("://", u).substringBefore('/').ifBlank { u }

    fun build(): String {
        val sb = StringBuilder()
        sb.appendLine("## SELF-CATALOG (live, generated on this device)")
        sb.appendLine("env=${Store.envMode} · toolsOn=${Store.toolsOn} · lang=${Store.lang} · autonomy=${Store.autonomy}")
        sb.appendLine("lastRoute=${Store.lastRoute.ifBlank { "-" }}")

        sb.appendLine()
        sb.appendLine("### AI providers (${Store.provs.size})")
        var total = 0
        for (p in Store.provs.take(14)) {
            total += p.models.size
            val ok = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
            val st = Store.provState[p.id]?.substringBefore('|')?.takeIf { it.isNotBlank() }?.let { Health.label(it) }
            sb.appendLine("• ${p.name} [${p.kind}] ${host(p.url)} — ${p.models.size} models, $ok worked" + (if (st != null) " · $st" else ""))
            if (p.models.isNotEmpty())
                sb.appendLine("    " + p.models.take(8).joinToString(", ") + (if (p.models.size > 8) " …" else ""))
        }
        if (Store.provs.size > 14) sb.appendLine("• … +${Store.provs.size - 14} more")
        sb.appendLine("total models listed: $total")

        sb.appendLine()
        val names = toolCatalogLines()
            .map { it.removePrefix("- ").substringBefore(' ').substringBefore('{').substringBefore(':').trim() }
            .filter { it.isNotBlank() }
        sb.appendLine("### Built-in tools (${names.size})")
        sb.appendLine(names.joinToString(", "))
        sb.appendLine("(details: call tools_list {} or capabilities {})")

        sb.appendLine()
        sb.appendLine("### Recipes (${Store.recipes.size})")
        sb.appendLine(Store.recipes.take(15)
            .joinToString(", ") { it.name + (if (it.port > 0) " :${it.port}" else "") }.ifBlank { "-" })

        val sk = runCatching { plugins().map { it.name } }.getOrDefault(emptyList())
        sb.appendLine()
        sb.appendLine("### Skills (${sk.size}): " + sk.take(20).joinToString(", ").ifBlank { "-" })

        val sp = runCatching { spaces() }.getOrDefault(emptyList())
        sb.appendLine()
        sb.appendLine("### Cloud brain")
        sb.appendLine("spaces=${sp.size}" + (if (sp.isNotEmpty()) " → " + sp.take(6).joinToString(", ") { host(it.url) } else ""))
        sb.appendLine("supabase=" + (if (sbToken() != null) "signed in" else "not signed in") +
            " · github=" + (if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) "configured" else "not configured"))

        sb.appendLine()
        val mem = runCatching { Memory.all().size }.getOrDefault(0)
        sb.appendLine("### Memory & inventory")
        sb.appendLine("notes=$mem · todos=${Store.todos.size} · chats=${Store.chats.size}")
        sb.appendLine("inventory: " + (Store.inventory.lines().firstOrNull()?.take(160) ?: "not scanned"))

        sb.appendLine()
        sb.appendLine("### Rules")
        sb.appendLine("Use only the tools/models above. Call capabilities {} before multi-step work. For security scans respect the authorised scope.")
        return sb.toString()
    }
}
