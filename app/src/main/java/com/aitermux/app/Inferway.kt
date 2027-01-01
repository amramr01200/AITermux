package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Inferway — مزود مجاني (١.٥M توكن/يوم) متوافق مع OpenAI.
 * العنوان مؤكد تجريبياً: https://api.inferway.ai/v1
 * ملاحظة: /v1/models عام (يرد بلا مفتاح)، لذلك نتأكد من المفتاح بنداء دردشة حقيقي
 * قبل الحفظ — وإلا لكان أي مفتاح خاطئ يبدو صحيحاً.
 */
object Inferway {
    const val NAME = "Inferway (1.5M/يوم)"
    const val BASE = "https://api.inferway.ai/v1"

    fun key(): String = Store.tokens["inferway_key"] ?: ""
    fun ready(): Boolean = key().isNotBlank()

    private fun normBase(b: String): String {
        val x = b.trim().ifBlank { BASE }.trimEnd('/')
        return if (x.endsWith("/v1")) x else x + "/v1"
    }

    suspend fun setup(act: MainActivity, key: String, base: String = ""): String = withContext(Dispatchers.IO) {
        val k = key.trim().ifBlank { key() }
        if (k.isBlank()) return@withContext "✗ " + t(
            "الصق مفتاح Inferway أولاً (inferway.ai ← API Keys)",
            "Paste the Inferway key first (inferway.ai → API Keys)"
        )
        val url = normBase(base)

        val probe = Prov("", NAME, url, k, "openai", emptyList())
        val ms = runCatching { Api.models(probe) }.getOrNull()
        if (ms.isNullOrEmpty()) return@withContext "✗ " + t(
            "لا نماذج من ", "no models from "
        ) + url + t("\nتحقق من الاتصال بالإنترنت.", "\ncheck the internet connection.")

        val chat = ms.filter { !Api.NON_CHAT.containsMatchIn(it) }
        if (chat.isEmpty()) return@withContext "✗ " + t("لا نماذج دردشة", "no chat models")

        // فحص المفتاح بنداء حقيقي — لأن قائمة النماذج عامة
        val test = Prov(uid(), NAME, url, k, "openai", chat)
        val model = chat.firstOrNull { "qwen4-35b-a3b-uncensored" in it }
            ?: chat.firstOrNull { "flash" in it }
            ?: chat.first()
        val res = runCatching { Api.chat(test, model, listOf(Msg("user", "ping")), emptyList()) }
        if (res.isFailure) return@withContext "✗ " + t(
            "المفتاح لم يُقبل: ", "key rejected: "
        ) + (res.exceptionOrNull()?.message ?: "").take(220) +
            "\n" + t("جرّب مفتاحاً جديداً من inferway.ai", "try a fresh key from inferway.ai")

        Store.tokens["inferway_key"] = k
        Store.tokens["inferway_base"] = url
        Store.save()

        val i = Store.provs.indexOfFirst { "inferway" in it.url.lowercase() }
        if (i >= 0) {
            Store.provs[i] = Store.merge(Store.provs[i].copy(url = url, key = k), chat)
        } else {
            Store.provs.add(Prov(uid(), NAME, url, k, "openai", chat))
        }
        Store.save()

        val pid = Store.provs.first { "inferway" in it.url.lowercase() }.id
        Store.okAt[pid + "|" + model] = System.currentTimeMillis()
        Store.bad.keys.filter { it.startsWith(pid + "|") }.forEach { Store.bad.remove(it) }
        Store.provState.remove(pid)
        Store.save()

        "✓ Inferway " + t("مربوط ويعمل", "linked and working") + "\n" +
            "• " + url + "\n" +
            "• " + chat.size + t(" نموذج دردشة · فُحص بـ ", " chat models · tested with ") + model + "\n" +
            "• " + t("الأقوى للكود: ", "best for code: ") +
            chat.filter { "qwen4-35b-a3b-uncensored" in it || "deepseek-v4.1-uncensored" in it || "opus-5.6" in it }
                .joinToString(", ").ifBlank { model } + "\n" +
            t("المساعد الآن لديه نموذج — قل له: provision_all", "the assistant now has a model — tell it: provision_all")
    }

    suspend fun status(): String = withContext(Dispatchers.IO) {
        if (!ready()) return@withContext t(
            "Inferway: غير مربوط — استخدم inferway_setup {key}",
            "Inferway: not linked — use inferway_setup {key}"
        )
        val p = Store.provs.firstOrNull { "inferway" in it.url.lowercase() }
            ?: return@withContext "✗ " + t("لا مزود Inferway", "no Inferway provider")
        val t0 = System.currentTimeMillis()
        val ms = runCatching { Api.models(p) }.getOrNull()
        val dt = System.currentTimeMillis() - t0
        if (ms == null) "✗ Inferway " + p.url + t(" لا يستجيب", " not responding")
        else {
            val ok = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
            "✓ Inferway\n• " + p.url + "\n• " + ms.size + t(" نموذج · ", " models · ") +
                ok + t(" يعمل · ", " working · ") + dt + "ms\n• " +
                t("مفتاح: ", "key: ") + key().take(6) + "…" + key().takeLast(4)
        }
    }
}
