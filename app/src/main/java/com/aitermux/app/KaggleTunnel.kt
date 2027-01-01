package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * نفق Kaggle GPU: كل جلسة Kaggle جديدة تعطي رابط /v1 جديد.
 * kaggle_tunnel_set يفحص الرابط، يسجّله كمزود، ويكتبه في opencode.json في خطوة واحدة
 * — بديل الـ .bat في الفيديو، بلا تحرير JSON يدوياً.
 */
object KaggleTunnel {
    const val NAME = "Kaggle GPU (T4×2)"

    fun url(): String = Store.tokens["kg_tunnel"] ?: ""

    private fun norm(u: String): String {
        var x = u.trim().trimEnd('/')
        if (x.isBlank()) return ""
        if (!x.startsWith("http")) x = "https://" + x
        if (!x.endsWith("/v1")) x = x + "/v1"
        return x
    }

    suspend fun set(act: MainActivity, raw: String): String = withContext(Dispatchers.IO) {
        val u = norm(raw)
        if (u.isBlank()) return@withContext "✗ " + t(
            "الصق رابط النفق، مثل https://xxxx.trycloudflare.com",
            "Paste the tunnel URL, e.g. https://xxxx.trycloudflare.com"
        )
        val p = Prov("", NAME, u, "", "openai", emptyList())
        val ms = runCatching { Api.models(p) }.getOrNull()
        if (ms.isNullOrEmpty()) return@withContext "✗ " + t(
            "النفق لا يستجيب على ", "tunnel not answering at "
        ) + u + "/models\n" + t(
            "تأكد أن خلية Kaggle تعمل وأن النفق مفتوح.",
            "Make sure the Kaggle cell is running and the tunnel is open."
        )
        Store.tokens["kg_tunnel"] = u
        Store.save()
        val i = Store.provs.indexOfFirst { it.url == u || it.name == NAME }
        if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i].copy(url = u, key = ""), ms)
        else Store.provs.add(Prov(uid(), NAME, u, "", "openai", ms))
        Store.save()
        val oc = runCatching { syncOpencode(act) }.getOrElse { "" }
        "✓ Kaggle tunnel\n• " + u + "\n• " + ms.size + t(" نموذج: ", " models: ") +
            ms.take(6).joinToString(", ") + "\n" + oc
    }

    suspend fun status(act: MainActivity): String = withContext(Dispatchers.IO) {
        val u = url()
        if (u.isBlank()) return@withContext t(
            "Kaggle tunnel: غير مضبوط — استخدم kaggle_tunnel_set {url}",
            "Kaggle tunnel: not set — use kaggle_tunnel_set {url}"
        )
        val p = Prov("", NAME, u, "", "openai", emptyList())
        val t0 = System.currentTimeMillis()
        val ms = runCatching { Api.models(p) }.getOrNull()
        val dt = System.currentTimeMillis() - t0
        if (ms.isNullOrEmpty()) "✗ " + u + t(
            " لا يستجيب (انتهت الجلسة؟ أعد تشغيل الخلية ثم kaggle_tunnel_set)",
            " not responding (session over? restart the cell then kaggle_tunnel_set)"
        )
        else "✓ " + u + " · " + ms.size + t(" نموذج · ", " models · ") + dt + "ms\n" +
            ms.take(8).joinToString("\n")
    }

    /** يكتب Inferway وKaggle في opencode.json داخل Ubuntu — بديل الـ .bat. */
    suspend fun syncOpencode(act: MainActivity): String = withContext(Dispatchers.IO) {
        val prov = JSONObject()

        val iw = Store.provs.firstOrNull { "inferway" in it.url.lowercase() }
        if (iw != null && iw.key.isNotBlank()) {
            val models = JSONObject()
            iw.models.take(20).forEach { m -> models.put(m, JSONObject().put("name", m)) }
            prov.put("inferway", JSONObject()
                .put("npm", "@ai-sdk/openai-compatible")
                .put("name", "Inferway")
                .put("options", JSONObject().put("baseURL", iw.url).put("apiKey", iw.key))
                .put("models", models))
        }

        val kg = url()
        if (kg.isNotBlank()) {
            val p = Store.provs.firstOrNull { it.url == kg }
            val models = JSONObject()
            (p?.models ?: emptyList()).take(20).forEach { m -> models.put(m, JSONObject().put("name", m)) }
            prov.put("kaggle", JSONObject()
                .put("npm", "@ai-sdk/openai-compatible")
                .put("name", "Kaggle GPU")
                .put("options", JSONObject().put("baseURL", kg).put("apiKey", "kaggle"))
                .put("models", models))
        }

        if (prov.length() == 0) return@withContext "– " + t(
            "لا شيء لكتابته في OpenCode بعد (سجّل Inferway أو نفق Kaggle أولاً)",
            "nothing to write to OpenCode yet (link Inferway or the Kaggle tunnel first)"
        )
        opencodeAddProviderJson(act, JSONObject().put("provider", prov).toString())
    }
}
