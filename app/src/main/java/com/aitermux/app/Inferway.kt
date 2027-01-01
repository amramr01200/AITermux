package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Inferway — مزود مجاني (١.٥M توكن/يوم) متوافق مع OpenAI.
 * لا نعرف عنوان الـ API مسبقاً، لذلك يجرّب عدة عناوين محتملة ويحتفظ بأول واحد يرد
 * بقائمة نماذج حقيقية. لو فشل الكل، يمكن تمرير base يدوياً.
 */
object Inferway {
    const val NAME = "Inferway (1.5M/يوم)"

    private val CANDIDATES = listOf(
        "https://api.inferway.ai/v1",
        "https://inferway.ai/v1",
        "https://api.inferway.ai",
        "https://inferway.ai/api/v1"
    )

    fun key(): String = Store.tokens["inferway_key"] ?: ""
    fun base(): String = Store.tokens["inferway_base"] ?: ""
    fun ready(): Boolean = key().isNotBlank() && base().isNotBlank()

    suspend fun setup(act: MainActivity, key: String, base: String = ""): String = withContext(Dispatchers.IO) {
        val k = key.trim().ifBlank { key() }
        if (k.isBlank()) return@withContext "✗ " + t(
            "الصق مفتاح Inferway أولاً (inferway.ai ← API Keys)",
            "Paste the Inferway key first (inferway.ai → API Keys)"
        )
        Store.tokens["inferway_key"] = k
        Store.save()

        val cands = ArrayList<String>()
        if (base.isNotBlank()) cands.add(base.trim().trimEnd('/'))
        cands.addAll(CANDIDATES)
        val tried = mutableListOf<String>()

        for (b in cands.distinct()) {
            val url = if (b.endsWith("/v1")) b else b + "/v1"
            val p = Prov("", NAME, url, k, "openai", emptyList())
            val ms = runCatching { Api.models(p) }.getOrNull()
            if (!ms.isNullOrEmpty()) {
                Store.tokens["inferway_base"] = url
                Store.save()
                val i = Store.provs.indexOfFirst { "inferway" in it.url.lowercase() }
                if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i].copy(url = url, key = k), ms)
                else Store.provs.add(Prov(uid(), NAME, url, k, "openai", ms))
                Store.save()
                return@withContext "✓ Inferway\n• " + url + "\n• " + ms.size +
                    t(" نموذج:\n• ", " models:\n• ") + ms.take(10).joinToString("\n• ")
            }
            tried.add(url)
        }
        "✗ " + t(
            "لم يستجب أي عنوان. مرّر base يدوياً، مثلاً: inferway_setup {key:\"…\", base:\"https://api.inferway.ai/v1\"}\nالمحاولات:\n",
            "No endpoint answered. Pass base manually, e.g. inferway_setup {key:\"…\", base:\"https://api.inferway.ai/v1\"}\nTried:\n"
        ) + tried.joinToString("\n")
    }

    suspend fun status(): String = withContext(Dispatchers.IO) {
        if (!ready()) return@withContext t(
            "Inferway: غير مربوط — استخدم inferway_setup {key}",
            "Inferway: not linked — use inferway_setup {key}"
        )
        val p = Store.provs.firstOrNull { "inferway" in it.url.lowercase() }
            ?: return@withContext "✗ " + t("لا مزود Inferway", "no Inferway provider")
        val ms = runCatching { Api.models(p) }.getOrNull()
        if (ms == null) "✗ Inferway " + base() + t(" لا يستجيب", " not responding")
        else "✓ Inferway · " + base() + "\n• " + ms.size + t(" نموذج · ", " models · ") +
            p.models.count { Store.okAt.containsKey(p.id + "|" + it) } + t(" يعمل", " working")
    }
}
