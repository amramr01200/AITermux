package com.aitermux

import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * تجديد التوكن الحقيقي: بدل تخمين endpoints تسجيل غير موثقة، التطبيق يفتح صفحة المفاتيح الرسمية للمزود
 * داخل WebView، يجهّز حساباً على بريد مؤقت وكلمة سر، يراقب الصندوق لكود التحقق، ثم يلتقط المفتاح الجديد
 * من الصفحة ويحفظه في المزود. ضغطة واحدة منك (دخول Google أو captcha) والباقي تلقائي.
 */
object RenewFlow {

    fun keysPage(p: Prov): String {
        val u = p.url.lowercase()
        return when {
            "openrouter" in u -> "https://openrouter.ai/settings/keys"
            "groq" in u -> "https://console.groq.com/keys"
            "generativelanguage" in u || "gemini" in u -> "https://aistudio.google.com/app/apikey"
            "nvidia" in u -> "https://build.nvidia.com/settings/api-keys"
            "huggingface" in u -> "https://huggingface.co/settings/tokens"
            "deepseek" in u -> "https://platform.deepseek.com/api_keys"
            "mistral" in u -> "https://console.mistral.ai/api-keys"
            "openai" in u -> "https://platform.openai.com/api-keys"
            "github" in u -> "https://github.com/settings/personal-access-tokens"
            "anthropic" in u || "claude" in u -> "https://console.anthropic.com/settings/keys"
            "together" in u -> "https://api.together.xyz/settings/api-keys"
            "cometapi" in u -> "https://www.cometapi.com/console"
            "dahl" in u -> "https://inference.dahl.global"
            else -> p.url.substringBefore("/v1").ifBlank { p.url }
        }
    }

    private fun keyRx(p: Prov): Regex {
        val u = p.url.lowercase()
        return when {
            "openrouter" in u -> Regex("sk-or-v1-[A-Za-z0-9]{20,}")
            "groq" in u -> Regex("gsk_[A-Za-z0-9]{20,}")
            "openai" in u -> Regex("sk-(?:proj-)?[A-Za-z0-9_\\-]{20,}")
            "anthropic" in u || "claude" in u -> Regex("sk-ant-[A-Za-z0-9_\\-]{20,}")
            "huggingface" in u -> Regex("hf_[A-Za-z0-9]{20,}")
            "github" in u -> Regex("github_pat_[A-Za-z0-9_]{20,}|ghp_[A-Za-z0-9]{20,}")
            "nvidia" in u -> Regex("nvapi-[A-Za-z0-9_\\-]{20,}")
            "gemini" in u || "generativelanguage" in u -> Regex("AIza[0-9A-Za-z_\\-]{30,}")
            else -> Regex("(?:sk|gsk|hf|nvapi|AIza)[-_A-Za-z0-9]{18,}")
        }
    }

    /** يجد مفتاحاً من هذا المزود داخل نص الصفحة ويحفظه. */
    fun capture(p: Prov, text: String): String {
        val k = keyRx(p).find(text)?.value ?: return ""
        val i = Store.provs.indexOfFirst { it.id == p.id }
        if (i < 0 || Store.provs[i].key == k) return ""
        Store.provs[i] = Store.provs[i].copy(key = k)
        Store.bad.keys.filter { it.startsWith(p.id + "|") }.forEach { Store.bad.remove(it) }
        Store.provState.remove(p.id)
        Store.save()
        Memory.add("key renew " + p.name, "new key " + k.take(8) + "… " + t("التُقط من صفحة المزود تلقائياً", "captured from the provider page automatically"), "renew")
        return k
    }

    suspend fun prepareAccount(p: Prov): String {
        val (e0, _) = KeyVault.account(p.id)
        if (e0.isNotBlank()) return "✓ " + t("حساب محفوظ: ", "saved account: ") + e0
        var mail = MailHub.address()
        if (mail.isBlank()) { MailHub.newAddress(); mail = MailHub.address() }
        if (mail.isBlank()) return "✗ " + t("لا بريد متاح", "no e-mail available")
        val pass = Store.tokens["acc_" + p.id + "_pass"]?.takeIf { it.length >= 10 } ?: (uid() + uid().uppercase() + "Aa1!")
        KeyVault.saveAccount(p.id, mail, pass)
        return "✓ " + t("حساب جديد: ", "new account: ") + mail + " / " + pass
    }

    suspend fun renew(act: MainActivity, p: Prov): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("=== ").append(t("تجديد مفتاح ", "Renewing key ")).append(p.name).append(" ===\n")
        sb.append(KeyVault.probe(p)).append("\n")
        val rot = KeyVault.rotate(p)
        if (rot.startsWith("✓")) return@withContext sb.append(rot).append("\n").append(t("تم التجديد من المفاتيح المحفوظة.", "Renewed from the stored keys.")).toString()
        sb.append(rot).append("\n")
        sb.append(prepareAccount(p)).append("\n")
        Store.tokens["renew_pid"] = p.id
        Store.save()
        sb.append(t("افتح صفحة المفاتيح داخل التطبيق (كرت الدماغ السحابي ← تجديد المفاتيح)، سجّل الدخول بضغطة، وسيُلتقط المفتاح ويُحفظ تلقائياً:\n",
            "Open the keys page inside the app (Cloud brain card → key renewal), sign in with one tap, and the key is captured and saved automatically:\n"))
        sb.append(keysPage(p))
        sb.toString()
    }

    suspend fun renewAll(act: MainActivity): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        for (p in Store.provs.toList()) {
            if (p.key.isBlank() && p.kind !in setOf("opencode", "claudecode", "kilo", "termux", "ollama")) continue
            val ok = p.models.any { Store.okAt.containsKey(p.id + "|" + it) }
            val bad = Store.bad.filterKeys { it.startsWith(p.id + "|") }.size
            if (ok && bad == 0) continue
            sb.append(renew(act, p)).append("\n\n")
        }
        sb.toString().ifBlank { t("كل المفاتيح سليمة.", "All keys are healthy.") }
    }
}

class RenewBridge(private val pid: String) {
    @JavascriptInterface fun pushText(t: String) {
        val p = Store.provs.firstOrNull { it.id == pid } ?: return
        RenewFlow.capture(p, t)
    }
}

@Composable fun RenewWebView(p: Prov, modifier: Modifier = Modifier) {
    val url = RenewFlow.keysPage(p)
    AndroidView(modifier = modifier, factory = { ctx ->
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(RenewBridge(p.id), "__aiTermuxRenew")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, u: String?) {
                    view?.evaluateJavascript("""(function(){ if(window.__rHook) return; window.__rHook=true; setInterval(function(){ try{ if(document.body) window.__aiTermuxRenew.pushText(document.body.innerText.slice(0,20000)); }catch(e){} }, 2000); })();""", null)
                }
            }
            loadUrl(url)
        }
    })
}
