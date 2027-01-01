package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * يسجّل كل عقل مجاني موجود على الهاتف بلا مفاتيح ولا نسخ ولصق:
 *  - خوادم محلية متوافقة مع OpenAI (FreeLLMAPI :3001، OmniRoute :20128، Ollama :11434)
 *  - Pollinations (بلا مفتاح، يعمل عبر الإنترنت)
 *  - وكلاء الترملس: OpenCode وClaude Code وKilo — كل منهم يجيب نماذجه المجانية
 * المزود الموجود يُحدَّث فقط ولا يُكرَّر.
 */
object FreeModels {

    private const val FREE = "http://127.0.0.1:3001/v1"
    private const val OMNI = "http://127.0.0.1:20128/v1"
    private const val OLLAMA = "http://127.0.0.1:11434"

    private fun upsert(name: String, url: String, kind: String, models: List<String>): String {
        val i = Store.provs.indexOfFirst { it.url.trimEnd('/') == url.trimEnd('/') }
        if (i >= 0) {
            if (models.isNotEmpty()) Store.provs[i] = Store.merge(Store.provs[i], models)
            return "• " + Store.provs[i].name + ": " + Store.provs[i].models.size
        }
        if (models.isEmpty()) return "– " + name + ": " + t("لا نماذج", "no models")
        Store.provs.add(Prov(uid(), name, url, "", kind, models))
        return "✓ " + name + ": " + models.size
    }

    private suspend fun modelsOf(url: String, kind: String): List<String> = withContext(Dispatchers.IO) {
        runCatching { Api.models(Prov("", "", url, "", kind, emptyList())) }.getOrDefault(emptyList())
    }

    suspend fun cliStatus(act: MainActivity): String = withContext(Dispatchers.IO) {
        val x = Termux.execWait(act,
            "for c in opencode claude kilo ollama node npm python3 git; do printf '%s=' \"$c\"; command -v $c >/dev/null 2>&1 && echo yes || echo no; done", 30000)
        val out = x?.second ?: return@withContext "✗ " + t("لا استجابة من الصدفة", "no shell reply")
        out.lines().filter { it.contains('=') }.joinToString("\n") { l -> (if (l.endsWith("yes")) "✓ " else "✗ ") + l.substringBefore('=') }
    }

    suspend fun autoRegister(act: MainActivity): String = withContext(Dispatchers.IO) {
        val out = mutableListOf<String>()
        for ((name, url) in listOf("FreeLLMAPI" to FREE, "OmniRoute" to OMNI)) {
            val ms = modelsOf(url, "openai")
            if (ms.isNotEmpty()) out.add(upsert(name, url, "openai", ms))
        }
        val ol = modelsOf(OLLAMA, "ollama")
        if (ol.isNotEmpty()) out.add(upsert("Ollama (محلي)", OLLAMA, "ollama", ol))

        if (Store.provs.none { "pollinations" in it.url }) {
            val ids = runCatching {
                val (c, b) = Api.call("GET", "https://text.pollinations.ai/models")
                if (c != 200) emptyList() else {
                    val a = JSONArray(b)
                    (0 until a.length()).mapNotNull { i ->
                        val o = a.opt(i)
                        when (o) {
                            is String -> o
                            is JSONObject -> o.optString("id").ifBlank { o.optString("name") }
                            else -> ""
                        }
                    }.filter { it.isNotBlank() }
                }
            }.getOrDefault(emptyList())
            if (ids.isNotEmpty()) out.add(upsert("Pollinations (بلا مفتاح)", "https://text.pollinations.ai/openai", "openai", ids))
        }

        val oc = Store.provs.firstOrNull { it.kind == "opencode" }
        val ocModels = runCatching { opencodeModels(act) }.getOrNull()
        if (oc != null) {
            if (!ocModels.isNullOrEmpty()) {
                val i = Store.provs.indexOf(oc)
                Store.provs[i] = Store.merge(Store.provs[i], ocModels)
                out.add("✓ OpenCode: " + ocModels.size)
            } else out.add("• OpenCode: " + oc.models.size)
        } else if (!ocModels.isNullOrEmpty()) {
            Store.provs.add(Prov(uid(), "OpenCode", "termux:opencode", "", "opencode", ocModels))
            out.add("✓ OpenCode: " + ocModels.size)
        }

        val local = Store.provs.filter { it.kind == "termux" || it.kind == "ollama" }.flatMap { it.models }.distinct()
        if (local.isNotEmpty() && Store.provs.none { it.kind == "claudecode" }) {
            Store.provs.add(Prov(uid(), "Claude Code", "termux:claudecode", "", "claudecode", local))
            out.add("✓ Claude Code: " + local.size)
        }
        if (local.isNotEmpty() && Store.provs.none { it.kind == "kilo" }) {
            Store.provs.add(Prov(uid(), "Kilo", "termux:kilo", "", "kilo", local))
            out.add("✓ Kilo: " + local.size)
        }

        Store.save()
        (listOf(t("إجمالي النماذج المجانية: ", "total free models: ") + Store.provs.sumOf { it.models.size }) + out).joinToString("\n")
    }
}
