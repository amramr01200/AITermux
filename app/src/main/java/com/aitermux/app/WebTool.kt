package com.aitermux

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * A real browser engine for the assistant: an offscreen WebView (JavaScript enabled) that loads a page,
 * waits for it to settle, then returns its title, readable text and links — or evaluates JavaScript in the
 * page (click, fill fields, submit forms) and returns the value. This is what makes "read a site and follow
 * its links" work on modern JavaScript pages, unlike the plain HTTP fetch.
 */

private var bwView: WebView? = null

private fun browseBlocked(host: String) = host == "localhost" || host == "0.0.0.0" || host.startsWith("127.") ||
    host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("172.") || host.endsWith(".local")

private fun browseNorm(u: String): String = u.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://" + it }

@SuppressLint("SetJavaScriptEnabled")
private suspend fun browseEngine(act: MainActivity): WebView? = withContext(Dispatchers.Main) {
    bwView ?: runCatching {
        val w = WebView(act)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.loadsImagesAutomatically = false
        w.settings.userAgentString = w.settings.userAgentString.replace("; wv", "")
        w.webViewClient = WebViewClient()
        bwView = w
        w
    }.getOrNull()
}

private suspend fun browseLoad(w: WebView, url: String, settleMs: Long = 3500): Boolean = withContext(Dispatchers.Main) {
    val done = CompletableDeferred<Unit>()
    w.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, u: String?) { if (!done.isCompleted) done.complete(Unit) }
    }
    val started = runCatching { w.loadUrl(url) }.isSuccess
    if (!started) return@withContext false
    withTimeoutOrNull(20000) { done.await() }
    delay(settleMs)
    true
}

private suspend fun browseEval(w: WebView, code: String): String? = withContext(Dispatchers.Main) {
    val d = CompletableDeferred<String?>()
    runCatching { w.evaluateJavascript(code) { v -> if (!d.isCompleted) d.complete(v) } }.onFailure { if (!d.isCompleted) d.complete(null) }
    withTimeoutOrNull(15000) { d.await() }
}

private fun browseText(v: String?): String? {
    if (v == null || v == "null") return null
    return runCatching { JSONTokener(v).nextValue() as? String }.getOrNull() ?: v.trim('"')
}

private const val BROWSE_EXTRACT = """(function(){
  var t=document.title||'';
  var u=location.href;
  var body=(document.body&&(document.body.innerText||document.body.textContent))||'';
  var txt=body.replace(/\s+/g,' ').slice(0,6000);
  var seen={}; var ls=[];
  var as=document.querySelectorAll('a[href]');
  for(var i=0;i<as.length&&ls.length<60;i++){var a=as[i];var h=a.href;if(!h||h.indexOf('http')!==0)continue;if(seen[h])continue;seen[h]=1;
    var s=(a.innerText||a.getAttribute('aria-label')||'').replace(/\s+/g,' ').trim().slice(0,80);ls.push({u:h,t:s});}
  return JSON.stringify({title:t,url:u,text:txt,links:ls});
})()"""

/** Opens a page in the app's browser engine (JavaScript runs) and returns title, text and links. */
suspend fun webBrowse(act: MainActivity, url: String): String = withContext(Dispatchers.Default) {
    runCatching {
        val u0 = browseNorm(url)
        val host = u0.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
        if (!u0.startsWith("http") || browseBlocked(host)) return@runCatching "error: only public http(s) URLs are allowed"
        val w = browseEngine(act) ?: return@runCatching "error: the browser engine is unavailable on this device"
        if (!browseLoad(w, u0)) return@runCatching "error: the page could not be loaded"
        val raw = browseText(browseEval(w, BROWSE_EXTRACT))
            ?: return@runCatching "error: the page gave no readable content (JavaScript blocked or timed out)"
        val j = runCatching { JSONObject(raw) }.getOrNull() ?: return@runCatching raw.take(4000)
        val sb = StringBuilder()
        sb.append(t("العنوان: ", "Title: ")).append(j.optString("title")).append("\n")
        sb.append(t("الرابط: ", "URL: ")).append(j.optString("url")).append("\n\n")
        sb.append(j.optString("text")).append("\n\n")
        val ls = j.optJSONArray("links") ?: JSONArray()
        if (ls.length() > 0) {
            sb.append(t("الروابط", "Links")).append(" (").append(ls.length()).append("):\n")
            for (i in 0 until minOf(ls.length(), 60)) {
                val o = ls.optJSONObject(i) ?: continue
                sb.append("• ").append(o.optString("t").ifBlank { "-" }).append(" — ").append(o.optString("u")).append("\n")
            }
        }
        sb.toString().take(9000)
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Opens a page, runs the given JavaScript in it (click, fill inputs, submit) and returns the value it produced. */
suspend fun webJs(act: MainActivity, url: String, js: String): String = withContext(Dispatchers.Default) {
    runCatching {
        if (js.isBlank()) return@runCatching "error: js is empty"
        val u0 = browseNorm(url)
        val host = u0.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
        if (!u0.startsWith("http") || browseBlocked(host)) return@runCatching "error: only public http(s) URLs are allowed"
        val w = browseEngine(act) ?: return@runCatching "error: the browser engine is unavailable on this device"
        if (!browseLoad(w, u0)) return@runCatching "error: the page could not be loaded"
        val res = browseText(browseEval(w, js)) ?: return@runCatching "error: the script returned no value (if it submitted a form, call web_browse again to read the new page)"
        res.take(6000)
    }.getOrElse { "error: " + (it.message ?: "") }
}
