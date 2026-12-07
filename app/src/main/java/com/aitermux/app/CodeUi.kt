package com.aitermux

import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

/** Line diff (LCS) showing only changed lines with two lines of context. */
fun lineDiff(a: List<String>, b: List<String>): List<String> {
    if (a.size > 1200 || b.size > 1200) return listOf("(" + t("الملف كبير: لا فروق مفصّلة", "large file: no detailed diff") + ")")
    val n = a.size; val m = b.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
    val out = ArrayList<String>()
    var i = 0; var j = 0
    while (i < n && j < m) {
        if (a[i] == b[j]) { out.add("  " + a[i]); i++; j++ }
        else if (dp[i + 1][j] >= dp[i][j + 1]) { out.add("- " + a[i]); i++ } else { out.add("+ " + b[j]); j++ }
    }
    while (i < n) { out.add("- " + a[i]); i++ }
    while (j < m) { out.add("+ " + b[j]); j++ }
    val keep = BooleanArray(out.size)
    for (k in out.indices) if (!out[k].startsWith("  ")) for (d in -2..2) if (k + d in out.indices) keep[k + d] = true
    val res = ArrayList<String>()
    var last = -1
    for (k in out.indices) if (keep[k]) { if (last >= 0 && k > last + 1) res.add("…"); res.add(out[k]); last = k }
    return if (res.isEmpty()) listOf(t("لا تغييرات", "No changes")) else res
}

private fun expand(path: String): String = path.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")

@Composable fun CodeScreen(act: MainActivity, back: () -> Unit) {
    var path by remember { mutableStateOf(Store.tokens["code_path"] ?: "") }
    var instr by remember { mutableStateOf("") }
    var original by remember { mutableStateOf<String?>(null) }
    var proposed by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf("") }
    var lastBackup by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val o = original
    val p = proposed
    val diff = remember(o, p) { if (o != null && p != null) lineDiff(o.lines(), p.lines()) else emptyList() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Bar(t("تعديل الأكواد", "Code editor"), back)
        Column(Modifier.padding(horizontal = 12.dp)) {
            G(t("اكتب مسار ملف داخل Termux (مثل ~/project/app.py) واطلب التعديل. يقترح أفضل نموذج برمجة لديك الملف الجديد، وتراجع الفروق، ولا يُكتب شيء قبل ضغطك «تطبيق». تُحفظ نسخة .bak قبل كل كتابة.", "Enter a file path inside Termux (e.g. ~/project/app.py) and describe the change. Your best coding model proposes the new file, you review the diff, and nothing is written until you press Apply. A .bak copy is kept."), 12)
            F(t("مسار الملف", "File path"), path) { path = it }
            GBtn(t("قراءة الملف", "Read file"), Modifier.padding(top = 4.dp)) {
                Store.tokens["code_path"] = path; Store.save()
                scope.launch {
                    msg = t("جارٍ القراءة…", "Reading…")
                    val cmd = "f=\"§P\"; if [ -f \"§f\" ]; then head -c 60001 \"§f\"; else echo __MISSING__; fi".replace("§P", expand(path)).replace('§', '$')
                    val x = Termux.execWait(act, cmd, 30000)
                    val txt = x?.second ?: ""
                    when {
                        x == null -> msg = "✗ " + t("لا رد من Termux", "No reply from Termux")
                        txt.trim() == "__MISSING__" -> msg = "✗ " + t("الملف غير موجود", "File not found")
                        txt.length > 60000 -> msg = "✗ " + t("الملف أكبر من 60KB: اختر ملفاً أصغر", "File is larger than 60KB: pick a smaller one")
                        else -> { original = txt; proposed = null; msg = "✓ " + txt.lines().size + " " + t("سطر", "lines") }
                    }
                }
            }
            F(t("ما التعديل المطلوب؟", "What should change?"), instr) { instr = it }
            GBtn(t("اقترح تعديلاً", "Propose edit"), Modifier.padding(top = 4.dp)) {
                scope.launch {
                    val src = original
                    if (src == null || instr.isBlank()) { msg = "✗ " + t("اقرأ الملف واكتب التعديل أولاً", "Read the file and describe the change first"); return@launch }
                    msg = t("جارٍ طلب التعديل من أفضل نموذج برمجة…", "Asking your best coding model…")
                    val prompt = "You are a careful code editor. Apply the instruction to the file and return the COMPLETE updated file inside ONE fenced code block, with no commentary.\n\nInstruction: $instr\n\nFile ($path):\n```\n$src\n```"
                    val r = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "code")
                    r.onSuccess { txt ->
                        proposed = Regex("(?s)```[a-zA-Z0-9_+.-]*\\n(.*?)```").find(txt)?.groupValues?.get(1)?.trimEnd('\n') ?: txt.trim()
                        msg = "✓ " + Store.lastRoute
                    }.onFailure { msg = "✗ " + (it.message ?: "") }
                }
            }
            if (msg.isNotBlank()) G(msg, 13, color = Gold, modifier = Modifier.padding(top = 6.dp))
            if (diff.isNotEmpty()) {
                G(t("الفروق", "Diff"), 15, true, Gold, Modifier.padding(top = 8.dp))
                Column(Modifier.fillMaxWidth()) {
                    diff.take(400).forEach { line ->
                        Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                            color = when { line.startsWith("+ ") -> Color(0xFF7CFC7C); line.startsWith("- ") -> Color(0xFFFF8A80); else -> Gold.copy(alpha = .6f) })
                    }
                }
                GBtn(t("تطبيق التعديل (مع نسخة احتياطية)", "Apply (with backup)"), Modifier.padding(top = 8.dp)) {
                    scope.launch {
                        val np = proposed ?: return@launch
                        val ts = System.currentTimeMillis()
                        val b64 = Base64.encodeToString(np.toByteArray(), Base64.NO_WRAP)
                        Termux.execWait(act, "mkdir -p ~/.aitermux && : > ~/.aitermux/edit.b64", 20000)
                        for (chunk in b64.chunked(50000)) Termux.execWait(act, "echo $chunk >> ~/.aitermux/edit.b64", 30000)
                        val cmd = "f=\"§P\"; cp \"§f\" \"§f.bak.$ts\" && base64 -d ~/.aitermux/edit.b64 > \"§f\" && echo WROTE".replace("§P", expand(path)).replace('§', '$')
                        val x = Termux.execWait(act, cmd, 30000)
                        if (x != null && x.second.contains("WROTE")) {
                            logCmd("edit " + path, 0, "applied, backup .bak.$ts")
                            lastBackup = expand(path) + ".bak." + ts
                            original = np; proposed = null
                            msg = "✓ " + t("طُبّق. النسخة الاحتياطية: ", "Applied. Backup: ") + path + ".bak." + ts
                        } else msg = "✗ " + t("فشلت الكتابة", "Write failed") + " " + (x?.second ?: "").takeLast(120)
                    }
                }
            }
            lastBackup?.let { bak ->
                GBtn(t("تراجع إلى النسخة الاحتياطية", "Undo (restore backup)"), Modifier.padding(top = 6.dp)) {
                    scope.launch {
                        val cmd = "cp \"§B\" \"§P\" && echo RESTORED".replace("§B", bak).replace("§P", expand(path)).replace('§', '$')
                        val x = Termux.execWait(act, cmd, 30000)
                        msg = if (x != null && x.second.contains("RESTORED")) "✓ " + t("استُرجعت النسخة", "Restored") else "✗ " + t("فشل الاسترجاع", "Restore failed")
                    }
                }
            }
        }
    }
}
