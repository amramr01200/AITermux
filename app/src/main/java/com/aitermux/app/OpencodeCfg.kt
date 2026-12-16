package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONObject

private const val OC_CFG = "~/.config/opencode/opencode.json"

/** Merges a provider JSON block (either {"jarvis": {...}} or a full opencode.json with "provider") into OpenCode's
 * own config file inside Ubuntu, without touching other providers already configured there. */
suspend fun opencodeAddProviderJson(act: MainActivity, providerJson: String): String {
    val parsed = runCatching { JSONObject(providerJson) }.getOrElse { return "✗ " + t("JSON غير صالح: ", "Invalid JSON: ") + (it.message ?: "") }
    val provObj = if (parsed.has("provider")) parsed.getJSONObject("provider") else parsed
    if (provObj.length() == 0) return "✗ " + t("لا يوجد مزود في هذا JSON", "No provider found in this JSON")
    for (k in provObj.keys()) {
        val key = provObj.getJSONObject(k).optJSONObject("options")?.optString("apiKey").orEmpty()
        if (key.isBlank() || key.contains("ضع_") || key.equals("YOUR_KEY", true)) return "✗ " + t("ضع مفتاحك الفعلي في apiKey أولاً (مفتاح جديد، فلا تستخدم مفتاحاً سبق أن شاركته)", "Put your real apiKey first (a fresh key — never one you have already shared)")
    }
    val cur = Termux.execWait(act, Termux.ub("mkdir -p ~/.config/opencode && cat $OC_CFG 2>/dev/null || echo '{}'"), 30000)?.second?.trim().orEmpty()
    val base = runCatching { JSONObject(cur.ifBlank { "{}" }) }.getOrElse { JSONObject() }
    if (!base.has("\$schema")) base.put("\$schema", "https://opencode.ai/config.json")
    val provBase = if (base.has("provider")) base.getJSONObject("provider") else JSONObject().also { base.put("provider", it) }
    for (k in provObj.keys()) provBase.put(k, provObj.get(k))
    val b64 = android.util.Base64.encodeToString(base.toString(2).toByteArray(), android.util.Base64.NO_WRAP)
    val w = Termux.execWait(act, Termux.ub("mkdir -p ~/.config/opencode && echo $b64 | base64 -d > $OC_CFG && echo WROTE"), 30000)
    if (w == null || !w.second.contains("WROTE")) return "✗ " + t("فشلت الكتابة", "Write failed") + " " + (w?.second ?: "").takeLast(160)
    logCmd("opencode config += " + provObj.keys().asSequence().joinToString(","), 0, "ok")
    val ms = opencodeModels(act) ?: return "✓ " + t("أُضيف المزود، لكن تعذّر تحديث قائمة نماذج OpenCode الآن (حدّثها لاحقاً من الإضافة ← ربط الجميع)", "Provider added, but could not refresh OpenCode's model list now (refresh later from Add → Link all)")
    val existing = Store.provs.firstOrNull { it.kind == "opencode" }
    if (existing != null) { val i = Store.provs.indexOf(existing); Store.provs[i] = Store.merge(existing, ms) }
    else Store.provs.add(Prov(uid(), "OpenCode", "termux:opencode", "", "opencode", ms))
    Store.save()
    return "✓ " + t("أُضيف ودُمج. نماذج OpenCode الآن: ", "Added and merged. OpenCode models now: ") + ms.size
}

/** A ready-to-fill template for the Jarvis AI OpenAI-compatible provider (base URL only — the key is never pre-filled). */
/** Duplicates an existing OpenCode provider under a new id with a different key, so OpenCode exposes the same
 * models twice under two ids. The app's router then tries both automatically — an exhausted key on one just
 * routes to the other, with no extra logic needed since each (provider id, model) pair is tracked separately. */
suspend fun opencodeAddExtraKey(act: MainActivity, baseProviderId: String, newKey: String): String {
    if (newKey.isBlank()) return "✗ " + t("ضع المفتاح الجديد أولاً", "Enter the new key first")
    val cur = Termux.execWait(act, Termux.ub("cat $OC_CFG 2>/dev/null || echo '{}'"), 30000)?.second?.trim().orEmpty()
    val base = runCatching { JSONObject(cur.ifBlank { "{}" }) }.getOrElse { JSONObject() }
    val provBase = base.optJSONObject("provider") ?: return "✗ " + t("لا يوجد إعداد OpenCode بعد. أضف المزود الأساسي أولاً.", "No OpenCode config yet. Add the base provider first.")
    val src = provBase.optJSONObject(baseProviderId) ?: return "✗ " + t("لم أجد مزوداً بهذا المعرّف: ", "No provider found with id: ") + baseProviderId
    var n = 2; var newId = baseProviderId + "_$n"
    while (provBase.has(newId)) { n++; newId = baseProviderId + "_$n" }
    val dup = JSONObject(src.toString())
    dup.getJSONObject("options").put("apiKey", newKey.trim())
    return opencodeAddProviderJson(act, JSONObject().put(newId, dup).toString())
}

const val JARVIS_TEMPLATE = """{
  "jarvis": {
    "npm": "@ai-sdk/openai",
    "name": "Jarvis AI",
    "options": { "baseURL": "https://jarvisai.to/v1", "apiKey": "YOUR_KEY" },
    "models": {
      "gpt-6.3-astra": { "name": "GPT-6.3 Astra" },
      "gpt-6-astra": { "name": "GPT-6 Astra" },
      "gpt-6.1-sol": { "name": "GPT-6.1 Sol" }
    }
  }
}"""
