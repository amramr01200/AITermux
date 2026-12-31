package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Second temporary-mail service: Guerrilla Mail JSON API (https://www.guerrillamail.com/GuerrillaMailAPI.html).
 * Creates a throwaway address and reads its messages directly over HTTP — no WebView needed.
 */
private val gmHttp = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()
private const val GM_API = "https://api.guerrillamail.com/ajax.php"

private fun gmGet(q: String): String = runCatching {
    val req = Request.Builder().url(GM_API + "?" + q).header("User-Agent", "AITermux/1.0").header("Accept", "application/json").get().build()
    gmHttp.newCall(req).execute().use { r -> if (r.code in 200..299) r.body?.string() ?: "" else "HTTP ${r.code}" }
}.getOrDefault("")

fun gmAddress(): String = Store.tokens["gm_addr"] ?: ""
fun gmSid(): String = Store.tokens["gm_sid"] ?: ""

/** Creates a fresh throwaway address and saves its session token. */
suspend fun gmNew(): String = withContext(Dispatchers.IO) {
    val s = gmGet("f=get_email_address&lang=en&site=guerrillamail.com")
    val j = runCatching { JSONObject(s) }.getOrNull() ?: return@withContext "✗ " + t("تعذّر الاتصال بخدمة البريد الثانية", "Could not reach the second mail service") + ": " + s.take(120)
    val addr = j.optString("email_addr"); val sid = j.optString("sid_token")
    if (addr.isBlank() || sid.isBlank()) return@withContext "✗ " + t("رد غير متوقع: ", "unexpected reply: ") + s.take(160)
    Store.tokens["gm_addr"] = addr
    Store.tokens["gm_sid"] = sid
    Store.save()
    "✓ " + t("عنوان مؤقت جديد: ", "New throwaway address: ") + addr
}

/** Fetches the inbox list and the newest messages' bodies; extracts verification codes and links. */
suspend fun gmInbox(): String = withContext(Dispatchers.IO) {
    val sid = gmSid()
    if (sid.isBlank()) return@withContext "✗ " + t("أنشئ عنواناً أولاً (الإعدادات ← البريد المؤقت 2 ← عنوان جديد)", "Create an address first (Settings → Temp mail 2 → New address)")
    val list = gmGet("f=check_email&seq=0&sid_token=" + URLEncoder.encode(sid, "UTF-8"))
    val j = runCatching { JSONObject(list) }.getOrNull() ?: return@withContext "✗ " + list.take(160)
    val arr = j.optJSONArray("list") ?: return@withContext t("لا رسائل بعد", "No messages yet") + " (" + gmAddress() + ")"
    if (arr.length() == 0) return@withContext t("لا رسائل بعد", "No messages yet") + " (" + gmAddress() + ")"
    val sb = StringBuilder()
    sb.append(t("العنوان: ", "Address: ")).append(gmAddress()).append("\n")
    val codes = LinkedHashSet<String>()
    val links = LinkedHashSet<String>()
    val n = minOf(arr.length(), 5)
    for (i in 0 until n) {
        val m = arr.getJSONObject(i)
        val id = m.optString("mail_id")
        val det = runCatching { JSONObject(gmGet("f=fetch_email&email_id=" + URLEncoder.encode(id, "UTF-8") + "&sid_token=" + URLEncoder.encode(sid, "UTF-8"))) }.getOrNull()
        val body = det?.optString("mail_body") ?: m.optString("mail_excerpt")
        val subj = m.optString("mail_subject").ifBlank { m.optString("subject") }
        sb.append("── ").append(m.optString("from")).append(" | ").append(subj).append("\n")
        sb.append(body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").take(900)).append("\n")
        Regex("\\b\\d{4,8}\\b").findAll(body + " " + subj).forEach { codes.add(it.value) }
        Regex("https?://[^\\s\"'<>)\\]]+").findAll(body).forEach { links.add(it.value.trimEnd('.', ',')) }
    }
    if (codes.isNotEmpty()) sb.append(t("الرموز المحتملة: ", "Possible codes: ")).append(codes.joinToString(", ")).append("\n")
    if (links.isNotEmpty()) sb.append(t("الروابط: ", "Links: ")).append(links.joinToString("\n"))
    sb.toString()
}

/** Settings card for the second temp-mail service. */
@Composable fun Mail2Card(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("بريد مؤقت 2 (Guerrilla Mail)", "Temp mail 2 (Guerrilla Mail)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("خدمة بريد مؤقت ثانية تعمل عبر واجهتها البرمجية مباشرة (بلا صفحة ويب): «عنوان جديد» يُنشئ عنواناً عشوائياً ويحفظ جلسته، و«قراءة الوارد» يجلب أحدث الرسائل ويستخرج رموز التحقق والروابط. مفيد عند حجب موقع لخدمة مهمل أو لتنويع العناوين.",
        "A second temporary-mail service working directly through its JSON API (no web page): “New address” creates a random address and saves its session; “Read inbox” fetches the newest messages and extracts verification codes and links. Useful when a site blocks the other service or for varying addresses."), 12)
    G("✉ " + gmAddress().ifBlank { t("لم يُنشأ عنوان بعد", "No address created yet") }, 12, color = Gold)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ إنشاء عنوان…", "Creating an address…")); setDiag(gmNew()) } }) { Text(t("عنوان جديد", "New address"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ قراءة الوارد…", "Reading inbox…")); setDiag(gmInbox()) } }) { Text(t("قراءة الوارد", "Read inbox"), color = Gold) }
    }
}
