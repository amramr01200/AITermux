package com.aitermux

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch

/**
 * Authorised scope: when set, every security scan (security_scan) and every Kali command (kali_run) is refused
 * before the confirmation dialog if its target is outside the list. Also: a compact scan history from the
 * command log, and a Markdown report writer under ~/reports.
 */

private fun scopeClean(raw: String): List<String> = raw.split(',', ' ', '\n')
    .map { it.trim().lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/').trimEnd('.') }
    .filter { it.isNotEmpty() && Regex("^[a-z0-9*.\\-:]+$").matches(it) }
    .distinct()

fun scopeList(): List<String> = scopeClean(Store.tokens["sec_scope"] ?: "")

fun scopeSet(raw: String): String {
    val list = scopeClean(raw)
    Store.tokens["sec_scope"] = list.joinToString(",")
    Store.save()
    return if (list.isEmpty()) t("أُفرغ النطاق المصرّح به (سيبقى كل فحص بطلب تأكيدك فقط).", "Authorised scope cleared (scans still ask for your confirmation).")
    else "✓ " + t("النطاق المصرّح به: ", "Authorised scope: ") + list.joinToString(", ")
}

private fun scopeHost(s: String): String = s.trim().lowercase().removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':').trimEnd('.')

private fun scopeHit(h: String, entry: String): Boolean {
    val e = entry.lowercase().removePrefix(".")
    if (e.isEmpty()) return false
    if (e.startsWith("*.")) return h.endsWith(e.removePrefix("*"))
    if (h == e) return true
    return h.endsWith("." + e)
}

/** null when the target is allowed (inside the scope, or no scope set); otherwise a refusal message. */
fun scopeVerdict(target: String): String? {
    val scope = scopeList()
    if (scope.isEmpty()) return null
    val h = scopeHost(target)
    if (scope.any { scopeHit(h, it) }) return null
    return "⛔ " + t("الهدف خارج النطاق المصرّح به ($h). النطاق الحالي: ", "target is outside the authorised scope ($h). Current scope: ") +
        scope.joinToString(", ") +
        t(". أضِف الهدف إلى النطاق أولاً إن كنت تملكه أو لديك تصريح كتابي بفحصه (الإعدادات ← النطاق المصرّح به، أو أداة scope_set).",
            ". Add it to the scope first if you own it or hold written authorisation to test it (Settings → Authorised scope, or the scope_set tool).")
}

/** Checks host-like tokens inside a Kali command against the scope (null = fine). */
fun scopeScanCommand(cmd: String): String? {
    val scope = scopeList()
    if (scope.isEmpty()) return null
    val hostRx = Regex("^[a-z0-9]([a-z0-9\\-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9\\-]*[a-z0-9])?)+$")
    val fileExt = setOf("txt", "json", "py", "sh", "md", "conf", "list", "yaml", "yml", "log", "csv", "html", "php", "js",
        "png", "jpg", "jpeg", "wav", "mp4", "jar", "deb", "pkg", "tar", "gz", "zip", "db", "sql", "go", "rs", "kt", "xml",
        "ini", "cfg", "bak", "tmp", "example", "com.example")
    for (tok0 in cmd.split(' ', '\n', ';', '|', '&', '>', '<', '(', ')', '\t')) {
        val tok = tok0.trim().trim('"', '\'')
        if (tok.isEmpty() || tok.startsWith("-")) continue
        val h = if (tok.startsWith("http")) scopeHost(tok) else tok.lowercase().substringBefore('/').substringBefore(':')
        if (!hostRx.matches(h)) continue
        if (h.substringAfterLast('.') in fileExt) continue
        if (h == "127.0.0.1" || h == "localhost" || h == "0.0.0.0") continue
        if (scope.none { scopeHit(h, it) }) return scopeVerdict(h)
    }
    return null
}

/** Last security-related commands from the app's command log, formatted for reports. */
fun secHistory(n: Int = 25): String {
    val keys = listOf("sec ", "kali ", "nuclei", "httpx", "subfinder", "katana", "naabu", "dnsx", "tlsx", "ffuf", "amass", "nmap", "sqlmap", "caido", "burp")
    val lines = Store.cmdLog.filter { l ->
        val c = l.split('\t').getOrElse(2) { "" }.lowercase()
        keys.any { c.contains(it) }
    }.takeLast(n)
    return lines.joinToString("\n") { l ->
        val p = l.split('\t')
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date((p.getOrNull(0) ?: "0").toLongOrNull() ?: 0L))
        val tail = p.getOrNull(3) ?: ""
        hm + (if (p.getOrNull(1) == "0") " ✓ " else " ✗ ") + p.getOrElse(2) { "" } + (if (tail.isNotBlank()) " — " + tail else "")
    }.ifBlank { t("(لا أوامر أمنية في السجل بعد)", "(no security commands in the log yet)") }
}

/** Saves a Markdown report under ~/reports (the owner sees a diff/confirmation first, like write_file). */
suspend fun reportSave(act: MainActivity, title: String, body: String): String {
    val tx = title.trim().ifBlank { "report" }
    val slug = tx.replace(Regex("[^A-Za-z0-9\\u0600-\\u06FF]+"), "-").trim('-').ifBlank { "report" }.take(40)
    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(java.util.Date())
    val path = "~/reports/$stamp-$slug.md"
    val md = "# $tx\n\n" + body.trim() + "\n"
    return writeFileTool(act, path, md)
}

/** Settings card: authorised scope + scan history. */
@Composable fun ScopeCard(act: MainActivity, setDiag: (String) -> Unit) {
    var scope by remember { mutableStateOf(Store.tokens["sec_scope"] ?: "") }
    G(t("النطاق المصرّح به + سجل الفحص + التقارير", "Authorised scope + scan history + reports"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("اكتب النطاقات أو العناوين المسموح فحصها مفصولة بفواصل (مثل: example.com, *.example.com, 192.168.1.10). عند تعبئته يرفض التطبيق أي فحص عبر security_scan أو kali_run خارج هذا النطاق قبل أن يصل إلى نافذة التأكيد. اتركه فارغاً لتعتمد على تأكيدك لكل أمر. وأداة report_save تحفظ تقريراً Markdown في ~/reports، وأداة sec_history تعرض آخر الأوامر الأمنية.",
        "List the domains or addresses you are allowed to test, comma separated (e.g. example.com, *.example.com, 192.168.1.10). When set, the app refuses any security_scan or kali_run outside this scope before the confirmation dialog. Leave it empty to rely on your confirmation for every command. report_save writes a Markdown report under ~/reports; sec_history shows the latest security commands."), 12)
    OutlinedTextField(scope, { scope = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("النطاق (domains / IPs)", "Scope (domains / IPs)")) },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Gold, unfocusedBorderColor = Gold.copy(alpha = .5f),
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedLabelColor = Gold, unfocusedLabelColor = Gold.copy(alpha = .7f), cursorColor = Gold))
    Row {
        TextButton({ Store.appScope.launch { setDiag(scopeSet(scope)); scope = Store.tokens["sec_scope"] ?: "" } }) { Text(t("حفظ النطاق", "Save scope"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(secHistory(25)) } }) { Text(t("سجل الفحص", "Scan history"), color = Gold) }
    }
}
