package com.aitermux

import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

/**
 * mohmol.org temporary inbox (https://mohmol.org/inbox).
 * The site is behind Cloudflare and has no documented API, so the page runs in an in-app WebView and a small JS hook
 * sends the address and the inbox text to the app every few seconds; the model reads them with the inbox_status tool.
 */
object TempMail {
    val address = mutableStateOf("")
    val pageText = mutableStateOf("")
    val updated = mutableStateOf(0L)

    fun reset() { pageText.value = ""; updated.value = 0L }
    fun pushAddr(a: String) { if (a.isNotBlank()) { address.value = a; Store.tokens["mail_address"] = a; Store.save() } }
    fun pushText(t: String) { pageText.value = t.take(8000); updated.value = System.currentTimeMillis() }

    fun codes(): List<String> = Regex("\\b\\d{4,8}\\b").findAll(pageText.value).map { it.value }.distinct().toList().takeLast(6)
    fun links(): List<String> = Regex("https?://[^\\s\"'<>)\\]]+").findAll(pageText.value).map { it.value.trimEnd('.', ',') }
        .filter { "mohmol.org" !in it }.distinct().take(10).toList()

    fun summary(): String {
        val sb = StringBuilder()
        sb.append(t("العنوان: ", "Address: ")).append(address.value.ifBlank { t("(لم يظهر بعد — افتح شاشة «البريد المؤقت» من الإعدادات)", "(not captured yet — open the “Temp inbox” screen in Settings)") }).append("\n")
        val c = codes(); if (c.isNotEmpty()) sb.append(t("الرموز المحتملة: ", "Possible codes: ")).append(c.joinToString(", ")).append("\n")
        val l = links(); if (l.isNotEmpty()) sb.append(t("الروابط: ", "Links: ")).append(l.joinToString("\n")).append("\n")
        sb.append(t("نص الصندوق (آخر 2500 حرف):\n", "Inbox text (last 2500 chars):\n")).append(pageText.value.takeLast(2500).ifBlank { "(empty)" })
        return sb.toString()
    }
}

class MailBridge {
    @JavascriptInterface fun pushText(t: String) { TempMail.pushText(t) }
    @JavascriptInterface fun pushAddr(a: String) { TempMail.pushAddr(a) }
}

private const val MAIL_JS = """(function(){
  try {
    if (window.__aiTermuxHook) return; window.__aiTermuxHook = true;
    setInterval(function(){
      try {
        var t = document.body ? document.body.innerText : '';
        var m = t.match(/[A-Za-z0-9._%+\-]+@mohmol\.org/i);
        if (m) window.__aiTermuxMail.pushAddr(m[0]);
        if (t) window.__aiTermuxMail.pushText(t.slice(0, 8000));
      } catch(e) {}
    }, 3000);
  } catch(e) {}
})();"""

private fun copyMail(act: MainActivity, s: String) {
    runCatching {
        val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("mail", s))
    }
}

/** Screen: the mohmol.org inbox page in a WebView, with the captured address shown above it. */
@Composable fun MailScreen(act: MainActivity, back: () -> Unit) {
    LaunchedEffect(Unit) { if (TempMail.address.value.isBlank()) TempMail.address.value = Store.tokens["mail_address"] ?: "" }
    Column(Modifier.fillMaxSize()) {
        Bar(t("البريد المؤقت — مهمل", "Temp inbox — mohmol"), back)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            G("✉ " + TempMail.address.value.ifBlank { t("أنشئ/انسخ العنوان من داخل الصفحة", "Create/copy the address inside the page") }, 12, color = Gold, modifier = Modifier.weight(1f))
            if (TempMail.address.value.isNotBlank()) TextButton({ copyMail(act, TempMail.address.value) }) { Text(t("نسخ", "Copy"), color = Gold) }
        }
        G(t("اترك الشاشة مفتوحة: التطبيق يقرأ العنوان والرسائل تلقائياً، والنموذج يصل إليها بأداة inbox_status.", "Keep this screen open: the app captures the address and messages, and the model reads them through the inbox_status tool."), 11, modifier = Modifier.padding(horizontal = 10.dp))
        AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                addJavascriptInterface(MailBridge(), "__aiTermuxMail")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript(MAIL_JS, null)
                    }
                }
                loadUrl("https://mohmol.org/inbox")
            }
        })
    }
}

/** Settings card: open the temp inbox, or show what was captured last. */
@Composable fun MailCard(act: MainActivity, setDiag: (String) -> Unit, go: (String) -> Unit) {
    G(t("البريد المؤقت (mohmol.org)", "Temporary inbox (mohmol.org)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("بريد مؤقت من موقع مهمل لاستقبال رسائل التفعيل ورموز التحقق عند التسجيل في الخدمات. تُفتح صفحة مهمل داخل التطبيق، فيلتقط التطبيق العنوان والرسائل ويعرضها للنموذج عبر أداة inbox_status. لا تستخدمه لحسابات تحتاج استعادة كلمة المرور لاحقاً.",
        "A disposable address from mohmol.org for activation messages and verification codes when signing up for services. The mohmol page opens inside the app, which captures the address and messages and exposes them to the model through the inbox_status tool. Do not use it for accounts whose password you may need to recover later."), 12)
    G("✉ " + TempMail.address.value.ifBlank { t("لم يُلتقط عنوان بعد", "No address captured yet") }, 12, color = Gold)
    Row {
        TextButton({ go("mail") }) { Text(t("فتح البريد المؤقت", "Open temp inbox"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(TempMail.summary()) } }) { Text(t("آخر ما التُقط", "Last captured"), color = Gold) }
    }
}
