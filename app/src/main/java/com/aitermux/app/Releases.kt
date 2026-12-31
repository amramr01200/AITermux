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
import org.json.JSONArray
import org.json.JSONObject

/** An open-source tool we track: its GitHub repo, the executable name and the flag that prints its version. */
data class RelTracked(val repo: String, val bin: String, val verArg: String = "-version")

val REL_TRACKED: List<RelTracked> = listOf(
    RelTracked("projectdiscovery/nuclei", "nuclei"),
    RelTracked("projectdiscovery/httpx", "httpx"),
    RelTracked("projectdiscovery/subfinder", "subfinder"),
    RelTracked("projectdiscovery/katana", "katana"),
    RelTracked("projectdiscovery/naabu", "naabu"),
    RelTracked("projectdiscovery/dnsx", "dnsx"),
    RelTracked("ffuf/ffuf", "ffuf", "-V"),
    RelTracked("owasp-amass/amass", "amass"),
    RelTracked("sqlmapproject/sqlmap", "sqlmap", "--version"),
    RelTracked("projectdiscovery/tlsx", "tlsx")
)

/** Latest GitHub release of one repo (unauthenticated: 60 requests/hour per IP; a saved gh_token raises that). */
suspend fun relGhLatest(repo: String): JSONObject? = withContext(Dispatchers.IO) {
    val h = mutableMapOf("Accept" to "application/vnd.github+json", "User-Agent" to "AITermux")
    (Store.tokens["gh_token"] ?: "").takeIf { it.isNotBlank() }?.let { h["Authorization"] = "Bearer $it" }
    val r = runCatching { Api.callH("GET", "https://api.github.com/repos/$repo/releases/latest", h) }.getOrNull() ?: return@withContext null
    if (r.first !in 200..299) return@withContext null
    runCatching { JSONObject(r.second) }.getOrNull()
}

private fun relVerTuple(s: String): List<Int>? {
    val m = Regex("v?(\\d+(?:\\.\\d+)+)").find(s) ?: return null
    return m.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
}

private fun relCmpVer(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

/** Reads the installed version of every tracked tool in one shell call (Termux or the built-in environment). */
private suspend fun relInstalled(act: MainActivity): Map<String, String> = withContext(Dispatchers.IO) {
    val parts = REL_TRACKED.joinToString("; ") { tr ->
        "printf '%s|' \"${tr.bin}\"; if command -v ${tr.bin} >/dev/null 2>&1; then ${tr.bin} ${tr.verArg} 2>&1 | head -n 2 | tr '\\n' ' ' | cut -c1-120; echo; else echo MISSING; fi"
    }
    val cmd = "export PATH=\$PATH:\$HOME/go/bin:\$PREFIX/bin; " + parts
    val x = runCatching { Termux.execWait(act, cmd, 120000) }.getOrNull()
    val m = LinkedHashMap<String, String>()
    (x?.second ?: "").lines().forEach { ln ->
        val i = ln.indexOf('|'); if (i > 0) {
            val k = ln.substring(0, i).trim()
            val v = ln.substring(i + 1).replace(Regex("\\u001B\\[[0-9;]*[A-Za-z]"), "").trim()
            if (k.isNotEmpty()) m[k] = v
        }
    }
    m
}

/** Compares GitHub's latest release of each tracked tool with the version installed on this phone. */
suspend fun releasesReport(act: MainActivity): String = withContext(Dispatchers.IO) {
    val inst = relInstalled(act)
    val out = StringBuilder()
    out.append(t("أحدث إصدارات GitHub مقابل المثبّت في Termux:", "Latest GitHub releases vs. installed in Termux:")).append("\n")
    var upd = 0; var fail = 0
    for (tr in REL_TRACKED) {
        val j = relGhLatest(tr.repo)
        if (j == null) {
            fail++
            out.append("? ").append(tr.bin).append(" (").append(tr.repo).append(") — ")
                .append(t("تعذّر جلب الإصدار (حد GitHub أو لا يوجد إصدار)", "could not fetch the release (GitHub limit or none)")).append("\n")
            continue
        }
        val tag = j.optString("tag_name").ifBlank { j.optString("name") }
        val date = j.optString("published_at").take(10)
        val html = j.optString("html_url")
        val have = inst[tr.bin] ?: ""
        val hv = if (have.isBlank() || have.equals("MISSING", true)) null else relVerTuple(have)
        val lv = relVerTuple(tag)
        val status = when {
            hv == null -> t("غير مثبّت", "not installed")
            lv != null && relCmpVer(hv, lv) < 0 -> { upd++; t("⬆ تحديث متاح", "⬆ update available") }
            else -> t("✓ محدّث", "✓ up to date")
        }
        val nAssets = j.optJSONArray("assets")?.length() ?: 0
        out.append(tr.bin).append(" — ").append(tag).append(" (").append(date).append(") — ").append(status).append("\n")
        out.append("   ").append(t("مثبّت: ", "installed: ")).append(hv?.joinToString(".") ?: t("لا", "no")).append(" · ").append(html).append("\n")
        if (nAssets > 0) out.append("   ").append(t("ملفات الإصدار: ", "release assets: ")).append(nAssets).append("\n")
    }
    out.append("\n").append(t("تحديثات متاحة: ", "updates available: ")).append(upd)
    if (fail > 0) out.append(" · ").append(t("تعذّر جلب: ", "fetch failed: ")).append(fail)
    out.toString()
}

/** Latest release tag, date, link and notes for a comma-separated list of owner/name repos (defaults to the toolbox). */
suspend fun latestReleasesText(repos: String): String = withContext(Dispatchers.IO) {
    val list = repos.split(',', ' ', '\n').map { it.trim() }
        .filter { Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(it) }
        .ifEmpty { REL_TRACKED.map { it.repo } }.take(12)
    val rows = ArrayList<String>()
    for (r in list) {
        val j = relGhLatest(r)
        if (j == null) { rows.add("$r — " + t("تعذّر جلب الإصدار", "could not fetch the release")); continue }
        val n = (j.optJSONArray("assets") ?: JSONArray()).length()
        rows.add("$r — ${j.optString("tag_name")} (${j.optString("published_at").take(10)})" +
            (if (n > 0) t(" · $n ملفاً", " · $n assets") else "") + "\n  " + j.optString("html_url") + "\n  " +
            j.optString("body").replace(Regex("\\s+"), " ").take(350))
    }
    rows.joinToString("\n")
}

/** Settings card: check for newer releases of the open-source tools. */
@Composable fun ReleasesCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("أحدث إصدارات الأدوات (GitHub Releases)", "Latest tool releases (GitHub Releases)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يقرأ آخر إصدار منشور على GitHub لكل أداة (nuclei، httpx، subfinder، katana، naabu، dnsx، ffuf، amass، sqlmap، tlsx) ويقارنه بالنسخة المثبّتة في Termux: «✓ محدّث» أو «⬆ تحديث متاح» أو «غير مثبّت» مع رابط الإصدار. وزر «تثبيت / تحديث الأدوات» في قسم أدوات فحص الثغرات يعيد التثبيت بأحدث إصدار. للنموذج: أداة check_updates وأداة latest_releases لأي مستودع owner/name.",
        "Reads the latest release published on GitHub for each tool (nuclei, httpx, subfinder, katana, naabu, dnsx, ffuf, amass, sqlmap, tlsx) and compares it with the version installed in Termux: “✓ up to date”, “⬆ update available” or “not installed”, with the release link. The “Install / update tools” button in the security toolbox section reinstalls the latest release. For the model: check_updates and latest_releases for any owner/name repo."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ جلب أحدث الإصدارات…", "Fetching the latest releases…")); setDiag(releasesReport(act)) } }) { Text(t("فحص التحديثات", "Check updates"), color = Gold) }
    }
    G(REL_TRACKED.joinToString(" · ") { it.bin }, 11)
}
