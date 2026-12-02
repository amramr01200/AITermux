package com.aitermux

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.*
import org.json.JSONObject

private const val FL = "http://127.0.0.1:3001"
private const val OM = "http://127.0.0.1:20128"

/** FreeLLMAPI platform id for a library provider (null = not supported). */
fun flPlatform(p: Prov): String? {
    val u = p.url.lowercase()
    return when {
        "api.groq.com" in u -> "groq"
        "generativelanguage.googleapis.com" in u -> "google"
        "openrouter.ai" in u -> "openrouter"
        "integrate.api.nvidia.com" in u -> "nvidia"
        "api.mistral.ai" in u -> "mistral"
        "router.huggingface.co" in u -> "huggingface"
        "api.cerebras.ai" in u -> "cerebras"
        "models.github.ai" in u -> "github"
        else -> null
    }
}

/** OmniRoute provider id for a library provider. */
fun omniProvider(p: Prov): String? {
    val u = p.url.lowercase()
    return when {
        "api.groq.com" in u -> "groq"
        "generativelanguage.googleapis.com" in u -> "gemini"
        "openrouter.ai" in u -> "openrouter"
        "integrate.api.nvidia.com" in u -> "nvidia"
        "api.mistral.ai" in u -> "mistral"
        "api.openai.com" in u -> "openai"
        "router.huggingface.co" in u -> "huggingface"
        else -> null
    }
}

suspend fun flLogin(email: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val (code, body) = Api.call("POST", "$FL/api/auth/login", "", JSONObject().put("email", email).put("password", pass).toString())
        if (code !in 200..299) error("HTTP $code: " + body.take(200))
        val j = JSONObject(body)
        j.optString("token").ifBlank { j.optString("sessionToken") }.ifBlank { error("no token in: " + body.take(200)) }
    }
}

/** Logs in to FreeLLMAPI, fetches its unified key and stores it on the FreeLLMAPI provider. */
suspend fun flSync(act: MainActivity, email: String, pass: String): String {
    Store.tokens["fl_email"] = email; Store.tokens["fl_pass"] = pass; Store.save()
    val p = Store.provs.firstOrNull { ":3001" in it.url && !it.url.startsWith("termux:") }
        ?: return t("لا يوجد مزود FreeLLMAPI في المكتبة", "No FreeLLMAPI provider in the library")
    val se = startAndWait(act, p)
    if (se != null) return "✗ " + se.take(300)
    val tk = flLogin(email, pass).getOrElse { return "✗ " + t("فشل الدخول: ", "Login failed: ") + (it.message ?: "") }
    val r = withContext(Dispatchers.IO) { runCatching { Api.call("GET", "$FL/api/settings/api-key", tk) } }.getOrNull()
    val key = r?.let { Regex("freellmapi-[A-Za-z0-9_\\-]+").find(it.second)?.value }
        ?: return "✓ " + t("تم الدخول، لكن لم أجد المفتاح الموحد: ", "Logged in, but unified key not found: ") + (r?.second?.take(160) ?: "")
    val i = Store.provs.indexOfFirst { it.id == p.id }
    if (i >= 0) Store.provs[i] = Store.provs[i].copy(key = key)
    Store.save()
    return "✓ " + t("تم جلب المفتاح الموحد وحفظه في مزود FreeLLMAPI", "Unified key fetched and saved to the FreeLLMAPI provider")
}

suspend fun flPushOne(tk: String, p: Prov): String {
    val plat = flPlatform(p) ?: return "–"
    val r = withContext(Dispatchers.IO) {
        runCatching { Api.call("POST", "$FL/api/keys", tk, JSONObject().put("platform", plat).put("key", p.key).put("label", "aitermux").toString()) }
    }
    val x = r.getOrNull()
    return if (x != null && x.first in 200..299) "✓ $plat"
    else "✗ $plat " + (if (x != null) "(" + x.first + ") " + x.second.take(100) else r.exceptionOrNull()?.message ?: "")
}

/** Pushes every library key into FreeLLMAPI's own provider list. */
suspend fun flPush(act: MainActivity): String {
    val email = Store.tokens["fl_email"] ?: ""; val pass = Store.tokens["fl_pass"] ?: ""
    if (email.isBlank() || pass.isBlank()) return t("أدخل البريد وكلمة المرور أولاً", "Enter the email and password first")
    Store.provs.firstOrNull { ":3001" in it.url && !it.url.startsWith("termux:") }?.let { fp ->
        val se = startAndWait(act, fp); if (se != null) return "✗ " + se.take(300)
    }
    val tk = flLogin(email, pass).getOrElse { return "✗ " + (it.message ?: "") }
    val out = Store.provs.filter { it.key.isNotBlank() && flPlatform(it) != null }.map { flPushOne(tk, it) }
    return if (out.isEmpty()) t("لا توجد مفاتيح مناسبة في المكتبة", "No suitable keys in the library") else out.joinToString("\n")
}

/** Pushes every library key into OmniRoute through its management API (needs an Access Token with write scope). */
suspend fun omniPush(act: MainActivity): String {
    val tok = Store.tokens["omni_token"] ?: ""
    if (tok.isBlank()) return t("الصق رمز الوصول (oma_live_...) من OmniRoute: الإعدادات ← Access Tokens", "Paste the OmniRoute Access Token (oma_live_...) from Settings → Access Tokens")
    Store.provs.firstOrNull { ":20128" in it.url && !it.url.startsWith("termux:") }?.let { op ->
        val se = startAndWait(act, op); if (se != null) return "✗ " + se.take(300)
    }
    val out = mutableListOf<String>()
    for (p in Store.provs) {
        val id = omniProvider(p) ?: continue
        if (p.key.isBlank()) continue
        val r = withContext(Dispatchers.IO) { runCatching { Api.call("POST", "$OM/api/providers", tok, JSONObject().put("provider", id).put("apiKey", p.key).toString()) } }
        val x = r.getOrNull()
        out.add(if (x != null && x.first in 200..299) "✓ $id" else "✗ $id " + (if (x != null) "(" + x.first + ") " + x.second.take(100) else r.exceptionOrNull()?.message ?: ""))
    }
    return if (out.isEmpty()) t("لا توجد مفاتيح مناسبة في المكتبة", "No suitable keys in the library") else out.joinToString("\n")
}

/** Called after a provider is added: links it to FreeLLMAPI / OmniRoute when their credentials are saved. */
suspend fun linkAutoPush(p: Prov): String {
    if (p.key.isBlank()) return ""
    val sb = StringBuilder()
    val email = Store.tokens["fl_email"]; val pass = Store.tokens["fl_pass"]
    if (!email.isNullOrBlank() && !pass.isNullOrBlank() && flPlatform(p) != null && withContext(Dispatchers.IO) { Api.aliveUrl("$FL/v1/models") }) {
        val tk = flLogin(email, pass)
        sb.append("\n↗ FreeLLMAPI: ").append(tk.fold({ flPushOne(it, p) }, { "✗ " + (it.message ?: "").take(80) }))
    }
    val ot = Store.tokens["omni_token"]
    val oid = omniProvider(p)
    if (!ot.isNullOrBlank() && oid != null && withContext(Dispatchers.IO) { Api.aliveUrl("$OM/v1/models") }) {
        val r = withContext(Dispatchers.IO) { runCatching { Api.call("POST", "$OM/api/providers", ot, JSONObject().put("provider", oid).put("apiKey", p.key).toString()) } }.getOrNull()
        sb.append("\n↗ OmniRoute: ").append(if (r != null && r.first in 200..299) "✓ $oid" else "✗ $oid" + (if (r != null) " (" + r.first + ")" else ""))
    }
    return sb.toString()
}

/** The dashboard (Vite client, port 5173) is only started on demand, to spare Termux. */
suspend fun openFreeDashboard(act: MainActivity) {
    Store.provs.firstOrNull { ":3001" in it.url && !it.url.startsWith("termux:") }?.let { startAndWait(act, it) }
    val url = "http://127.0.0.1:5173"
    if (!withContext(Dispatchers.IO) { Api.aliveUrl(url) }) {
        Toast.makeText(act, t("جارٍ تشغيل لوحة FreeLLMAPI…", "Starting the FreeLLMAPI dashboard…"), Toast.LENGTH_LONG).show()
        Termux.execWait(act, detached(Termux.START_FREE_DASH), 30000)
        for (i in 1..60) { delay(1000); if (withContext(Dispatchers.IO) { Api.aliveUrl(url) }) break }
    }
    runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
