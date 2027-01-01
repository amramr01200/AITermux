package com.aitermux

import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * instanttempemail.com — مصدر ثالث للبريد المؤقت.
 * الموقع لا يوفر واجهة JSON موثوقة، فالصفحة تعمل داخل WebView مدمج، وخطاف JS يدفع العنوان ونص الصندوق
 * إلى التطبيق كل 3 ثوانٍ (نفس أسلوب TempMail/مهمل).
 */
object Mail3 {
    val address = mutableStateOf("")
    val pageText = mutableStateOf("")
    val updated = mutableStateOf(0L)
    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")

    fun reset() { pageText.value = ""; updated.value = 0L }

    fun pushAddr(a: String) {
        val v = a.trim().trimEnd('.', ',', ';')
        if (v.isBlank() || "@" !in v || v == address.value) return
        address.value = v
        Store.tokens["ite_address"] = v
        Store.save()
    }

    fun pushText(t: String) {
        if (t.isBlank()) return
        pageText.value = t.take(8000)
        updated.value = System.currentTimeMillis()
        EMAIL.find(t)?.value?.let { pushAddr(it) }
    }

    fun codes(): List<String> = Regex("\\b\\d{4,8}\\b").findAll(pageText.value).map { it.value }.distinct().toList().takeLast(6)

    fun links(): List<String> = Regex("https?://[^\\s\"'<>)\\]]+").findAll(pageText.value).map { it.value.trimEnd('.', ',') }
        .filter { "instanttempemail.com" !in it }.distinct().take(10).toList()

    fun summary(): String {
        val sb = StringBuilder()
        sb.append(t("العنوان: ", "Address: ")).append(address.value.ifBlank { t("(لم يُلتقط بعد — افتح صفحة instanttempemail من الكرت)", "(not captured yet — open the instanttempemail page from the card)") }).append("\n")
        val c = codes(); if (c.isNotEmpty()) sb.append(t("الرموز المحتملة: ", "Possible codes: ")).append(c.joinToString(", ")).append("\n")
        val l = links(); if (l.isNotEmpty()) sb.append(t("الروابط: ", "Links: ")).append(l.joinToString("\n")).append("\n")
        sb.append(t("نص الصندوق (آخر 2000 حرف):\n", "Inbox text (last 2000 chars):\n")).append(pageText.value.takeLast(2000).ifBlank { "(empty)" })
        return sb.toString()
    }
}

class Mail3Bridge {
    @JavascriptInterface fun pushText(t: String) { Mail3.pushText(t) }
    @JavascriptInterface fun pushAddr(a: String) { Mail3.pushAddr(a) }
}

private const val MAIL3_JS = """(function(){
  try {
    if (window.__aiTermuxHook3) return; window.__aiTermuxHook3 = true;
    setInterval(function(){
      try { var t = document.body ? document.body.innerText : '';
        if (t) window.__aiTermuxMail3.pushText(t.slice(0, 8000)); } catch(e) {}
    }, 3000);
  } catch(e) {}
})();"""

@Composable fun Mail3View(modifier: Modifier = Modifier) {
    AndroidView(modifier = modifier, factory = { ctx ->
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            addJavascriptInterface(Mail3Bridge(), "__aiTermuxMail3")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) { view?.evaluateJavascript(MAIL3_JS, null) }
            }
            loadUrl("https://instanttempemail.com/ar")
        }
    })
}
