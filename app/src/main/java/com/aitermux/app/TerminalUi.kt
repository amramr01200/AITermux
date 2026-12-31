package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** In-app terminal for the app's own environment (or the external Termux when that one is active). */
@Composable fun TerminalScreen(act: MainActivity, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hist = remember { mutableStateListOf<String>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { Env.ensure(act) }
        hist.add("AI+Termux shell · " + Env.activeName(act) + "\n" + t("المجلد الرئيسي HOME = ", "Home HOME = ") + Env.home(act).absolutePath)
        if (!Env.useBuiltin(act)) hist.add(t("الأوامر هنا تُنفَّذ في Termux الخارجي. اختر «داخلي فقط» من الإعدادات لتعمل الطرفية بلا Termux.", "Commands here run in the external Termux. Choose “Built-in only” in Settings to use this terminal without Termux."))
    }
    Column(Modifier.fillMaxSize()) {
        Bar(t("بيئة التطبيق (طرفية)", "App environment (terminal)"), back)
        G("● " + Env.activeName(act), 12, color = Gold, modifier = Modifier.padding(horizontal = 12.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            items(hist) { line ->
                Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = Tx, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f),
                label = { Text(t("أمر…", "command…"), color = Gold) }, singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, color = Tx, fontSize = 13.sp))
            TextButton({
                val c = input.trim()
                if (!busy && c.isNotEmpty()) {
                    input = ""
                    if (c == "clear") { hist.clear(); return@TextButton }
                    busy = true
                    scope.launch {
                        val t0 = System.currentTimeMillis()
                        val r = Termux.execWait(act, c, 120000)
                        val secs = (System.currentTimeMillis() - t0) / 1000.0
                        hist.add("» $c\n" + (if (r == null) t("لا رد (انتهت المهلة)", "no reply (timed out)") else "[" + r.first + " · " + secs + "s]\n" + r.second.takeLast(4000)))
                        busy = false
                    }
                }
            }) { Text(if (busy) "…" else t("تشغيل", "Run"), color = Gold) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("ls -la", "df -h", "uname -a", "env", "ps -A | head -n 15", "clear").forEach { q ->
                TextButton({ if (q == "clear") hist.clear() else input = q }) { Text(q, color = Gold.copy(alpha = .8f), fontSize = 10.sp) }
            }
        }
    }
}

/** Settings card: choose which environment runs commands, open the terminal, check it. */
@Composable fun EnvCard(act: MainActivity, setDiag: (String) -> Unit, go: (String) -> Unit) {
    G(t("بيئة التطبيق الداخلية (بلا Termux)", "The app's own environment (no Termux)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يشغّل التطبيق أوامر المساعد إما في تطبيق Termux الخارجي إن كان مثبتاً، أو في بيئته الداخلية الخاصة: مجلد HOME خاص به داخل التطبيق، طرفية مدمجة، وأدوات النظام (sh وls وcat وgrep وsed وfind وtar…) مع curl/wget ينفّذهما التطبيق نفسه. الذكاء يأتي من النماذج التي أضفتها في مكتبتك؛ هذه البيئة مجرد مكان تنفيذ الأوامر والملفات.",
        "The app runs the assistant's commands either in the external Termux app when installed, or in its own private built-in environment: a HOME folder inside the app, a built-in terminal, the system tools (sh, ls, cat, grep, sed, find, tar…) and curl/wget handled by the app itself. The intelligence comes from the models you added to your library; this environment is only where commands and files live."), 12)
    G("● " + Env.activeName(act), 13, true, Gold)
    Row {
        TextButton({ Store.envMode = "auto"; Store.saveSetup() }) { Text(t("تلقائي", "Auto"), color = if (Store.envMode == "auto") Gold else Gold.copy(alpha = .5f)) }
        TextButton({ Store.envMode = "builtin"; Store.saveSetup() }) { Text(t("داخلي فقط", "Built-in only"), color = if (Store.envMode == "builtin") Gold else Gold.copy(alpha = .5f)) }
        TextButton({ Store.envMode = "external"; Store.saveSetup() }) { Text("Termux", color = if (Store.envMode == "external") Gold else Gold.copy(alpha = .5f)) }
    }
    G(t("ملاحظة: python وnode وpip وpkg غير متوفرة في البيئة الداخلية (تحتاج تطبيق Termux)؛ بديلها أدوات التطبيق المدمجة: تشغيل الأوامر، قراءة/كتابة الملفات، جلب الويب، الذاكرة، وتفويض المهام للنماذج.",
        "Note: python, node, pip and pkg are not available in the built-in environment (they need the Termux app); the app's own tools replace them: run command, read/write files, web fetch, memory, and delegating tasks to models."), 11)
    Row {
        TextButton({ runCatching { Env.ensure(act) }; go("term") }) { Text(t("فتح الطرفية", "Open terminal"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ فحص البيئة…", "Checking environment…")); setDiag(runEnvCheck(act)) } }) { Text(t("فحص البيئة", "Check environment"), color = Gold) }
    }
}
