package com.aitermux

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** Settings cards: tool recipes with command log, and the Supabase memory. */
@Composable fun CloudCards(act: MainActivity, setDiag: (String) -> Unit) {
    var addRecipe by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf(Store.tokens["sb_email"] ?: "") }
    var pass by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(Store.tokens["sb_url"] ?: SB_DEFAULT_URL) }
    var key by remember { mutableStateOf(Store.tokens["sb_key"] ?: SB_DEFAULT_KEY) }
    if (addRecipe) Ask(t("إضافة وصفة أداة", "Add a tool recipe"),
        listOf(t("الاسم", "Name") to "", t("أمر التثبيت (ubuntu: داخل Ubuntu)", "Install command (ubuntu: = inside Ubuntu)") to "",
            t("أمر التشغيل", "Start command") to "", t("المنفذ (اختياري)", "Port (optional)") to "", t("أمر الفحص", "Check command") to ""),
        { v ->
            addRecipe = false
            if (v[0].isNotBlank()) {
                Store.recipes.add(Recipe(uid(), v[0].trim(), v[1].trim(), v[2].trim(), v[3].trim().toIntOrNull() ?: 0, v[4].trim(), ""))
                Store.saveRecipes()
            }
        }, { addRecipe = false })

    G(t("وصفات الأدوات (الأوامر المحفوظة)", "Tool recipes (saved commands)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("كل أداة تُحفظ بأوامرها مرة واحدة، فلا تُسأل عنها ثانية. كل أمر يُسجَّل في سجل التشغيل.", "Each tool is saved once with its commands, so it is never asked for again. Every command is logged."), 12)
    val lvl = when (Store.autonomy) { "all" -> t("يسأل قبل كل أمر", "asks before every command"); "auto" -> t("تنفيذ تلقائي كامل", "fully automatic"); else -> t("يسأل قبل الأوامر الخطرة فقط", "asks only before risky commands") }
    TextButton({ Store.autonomy = when (Store.autonomy) { "risky" -> "all"; "all" -> "auto"; else -> "risky" }; Store.saveRecipes() }) { G("⚙ " + t("الاستقلالية: ", "Autonomy: ") + lvl, 13, color = Gold) }
    Store.recipes.toList().forEach { r ->
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).border(1.dp, Gold.copy(alpha = .4f), RoundedCornerShape(10.dp)).padding(8.dp)) {
            G(r.name + (if (r.port > 0) "  :${r.port}" else ""), 14, true)
            if (r.notes.isNotBlank()) G(r.notes, 11)
            Row {
                TextButton({ Store.appScope.launch { setDiag(runRecipe(act, r, "install")) } }) { Text(t("تثبيت", "Install"), color = Gold) }
                TextButton({ Store.appScope.launch { setDiag(t("جارٍ التشغيل…", "Starting…")); setDiag(runRecipe(act, r, "start")) } }) { Text(t("تشغيل", "Start"), color = Gold) }
                TextButton({ Store.appScope.launch { setDiag(runRecipe(act, r, "check")) } }) { Text(t("فحص", "Check"), color = Gold) }
                TextButton({ Store.recipes.remove(r); Store.saveRecipes() }) { Text("🗑", color = Gold) }
            }
        }
    }
    Row {
        TextButton({
            val add = reRecipes().filter { n -> Store.recipes.none { it.name == n.name } }
            Store.recipes.addAll(add); Store.saveRecipes()
            Toast.makeText(act, "+" + add.size, Toast.LENGTH_SHORT).show()
        }) { Text(t("أدوات جاهزة (هندسة عكسية، DS-Bot)", "Ready tools (reverse-eng., DS-Bot)"), color = Gold) }
        TextButton({ addRecipe = true }) { Text("+ " + t("وصفة", "Recipe"), color = Gold) }
        TextButton({ setDiag(if (Store.cmdLog.isEmpty()) t("السجل فارغ", "Log is empty") else Store.cmdLog.takeLast(30).reversed().joinToString("\n") { l -> val p = l.split('\t'); (if (p.getOrNull(1) == "0") "✓ " else "✗ ") + p.getOrElse(2) { "" } }) }) { Text(t("سجل الأوامر", "Command log"), color = Gold) }
    }

    var learn by remember { mutableStateOf(false) }
    if (learn) Ask(t("تعلّم من الويب (Stack Overflow)", "Learn from the web (Stack Overflow)"), listOf(t("ماذا تريد أن يتعلم؟", "What should it learn?") to ""),
        { v -> learn = false; if (v[0].isNotBlank()) Store.appScope.launch { setDiag(t("جارٍ البحث والتلخيص…", "Searching & summarising…")); setDiag(webLearn(act, v[0].trim())) } }, { learn = false })
    G(t("الاطلاع على البرامج والذاكرة المعرفية", "Programs & knowledge memory"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يجرد التطبيقات المثبّتة وحزم Termux ليعرف المساعد ما عندك، ويحفظ «طرقاً» تتعلمها من الويب أو من ردود النماذج (زر 💾) ويسترجعها عند الطلب المشابه. الملاحظات: ", "Scans installed apps and Termux packages so the assistant knows what you have, and keeps methods learned from the web or from model replies (💾) and recalls them. Notes: ") + Store.notes.size, 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الجرد…", "Scanning…")); setDiag(scanInventory(act)) } }) { Text(t("جرد البرامج", "Scan programs"), color = Gold) }
        TextButton({ learn = true }) { Text(t("تعلّم من الويب", "Learn from web"), color = Gold) }
        TextButton({ setDiag(if (Store.notes.isEmpty()) t("لا ملاحظات بعد", "No notes yet") else Memory.all().reversed().take(30).joinToString("\n") { "• " + it.title }) }) { Text(t("الملاحظات", "Notes"), color = Gold) }
    }
    G(t("ذاكرة Supabase", "Supabase memory"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("تُحفظ الوصفات وإحصاءات النماذج وسجل الأوامر في حسابك، وتحميها سياسات RLS فلا يراها غيرك. 1) نفّذ مخطط SQL في لوحة Supabase. 2) أنشئ حساباً بريدياً من هنا. 3) اضغط مزامنة.", "Recipes, model statistics and the command log are kept in your account, protected by RLS. 1) Run the SQL schema in the Supabase dashboard. 2) Create an e-mail account here. 3) Press sync."), 12)
    F("URL", url) { url = it }
    F("Publishable key", key) { key = it }
    F(t("البريد", "Email"), email) { email = it }
    F(t("كلمة المرور", "Password"), pass) { pass = it }
    FlowRow2(act, setDiag, url, key, email, pass)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable private fun FlowRow2(act: MainActivity, setDiag: (String) -> Unit, url: String, key: String, email: String, pass: String) {
    fun keep() { Store.tokens["sb_url"] = url.trim(); Store.tokens["sb_key"] = key.trim(); Store.tokens["sb_email"] = email.trim(); Store.save() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GBtn(t("نسخ مخطط SQL", "Copy SQL schema")) { copy(act, SB_SCHEMA) }
        GBtn(t("فتح محرر SQL", "Open SQL editor")) {
            val ref = url.trim().removePrefix("https://").substringBefore('.')
            runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://supabase.com/dashboard/project/$ref/sql/new"))) }
        }
        GBtn(t("إنشاء حساب", "Sign up")) { keep(); Store.appScope.launch { setDiag(t("جارٍ…", "Working…")); setDiag(sbAuth(email.trim(), pass, true)) } }
        GBtn(t("دخول", "Sign in")) { keep(); Store.appScope.launch { setDiag(t("جارٍ…", "Working…")); setDiag(sbAuth(email.trim(), pass, false)) } }
        GBtn(t("مزامنة الآن", "Sync now")) { keep(); Store.appScope.launch { setDiag(t("جارٍ المزامنة…", "Syncing…")); setDiag(sbSync()) } }
    }
}

/** Settings card: what the smart router would pick for each kind of request right now. */
@Composable fun RouterCard() {
    val sig = Store.okAt.size + Store.taskStats.size + Store.provs.size
    val tops = remember(sig, Store.routerFreeOnly) { Router.TASKS.associateWith { Router.candidates(it).take(3) } }
    G(t("الموجّه الذكي 🧠", "Smart router 🧠"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("اختر «🧠 تلقائي» من قائمة النماذج في الدردشة: يصنّف التطبيق طلبك ويجرّب أفضل النماذج المتاحة لنوعه ويتذكر ما نجح، وتُرفع إحصاءاته إلى Supabase عند المزامنة.", "Pick “🧠 Auto” in the chat model list: the app classifies your request, tries the best available models for it and remembers what worked; stats go to Supabase on sync."), 12)
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("المجاني فقط", "Free only"), 14, modifier = Modifier.weight(1f))
        Switch(Store.routerFreeOnly, { Store.routerFreeOnly = it; Store.saveRecipes() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    Router.TASKS.forEach { task ->
        val line = tops[task]?.joinToString(" › ") { it.p.name + "/" + it.m.takeLast(26) } ?: ""
        G(Router.label(task) + ": " + line.ifBlank { "—" }, 12)
    }
}

/** Settings card: let models use the app's tools, connect MCP servers (e.g. DS-Bot), import Termux tools. */
@Composable fun ToolsCard(act: MainActivity, setDiag: (String) -> Unit) {
    var addMcp by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf("") }
    if (addMcp) Ask(t("إضافة خادم MCP", "Add an MCP server"),
        listOf(t("الاسم", "Name") to (if (preset.isNotBlank()) "ds-bot" else ""), "URL" to preset, t("الرمز (Bearer token)", "Token (Bearer)") to ""),
        { v ->
            addMcp = false
            if (v[0].isNotBlank() && v[1].startsWith("http")) {
                Store.mcpServers.removeAll { it.startsWith(v[0].trim() + "\t") }
                Store.mcpServers.add(v[0].trim().replace('\t', ' ') + "\t" + v[1].trim() + "\t" + v[2].trim()); Store.saveRecipes()
                Store.appScope.launch { setDiag(Mcp.refresh(v[0].trim())) }
            }
        }, { addMcp = false })
    G(t("أدوات النماذج وخوادم MCP", "Model tools & MCP servers"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("عند التفعيل يستطيع أي نموذج استدعاء أدوات التطبيق (أوامر Termux، الوصفات، الملفات، الذاكرة، توجيه مهمة لنموذج آخر، المتحكم، وأدوات MCP). في المساعد 🤖 تعمل دائماً. الأوامر الخطرة تحتاج موافقتك.", "When on, any model can call the app's tools (Termux commands, recipes, files, memory, delegating to another model, the controller and MCP tools). Always on in the 🤖 assistant. Risky commands need your approval."), 12)
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("الأدوات للنماذج في كل دردشة", "Tools for models in every chat"), 14, modifier = Modifier.weight(1f))
        Switch(Store.toolsOn, { Store.toolsOn = it; Store.tokens["tools_on"] = if (it) "1" else "0"; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    Mcp.servers().forEach { s ->
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).border(1.dp, Gold.copy(alpha = .4f), RoundedCornerShape(10.dp)).padding(8.dp)) {
            G(s.first + "  " + s.second, 13, true)
            G((Mcp.tools[s.first]?.size?.let { "$it " + t("أداة", "tools") } ?: t("لم تُحمَّل بعد", "not loaded yet")), 12, color = Gold)
            Row {
                TextButton({ Store.appScope.launch { setDiag(t("جارٍ الاتصال…", "Connecting…")); setDiag(Mcp.refresh(s.first)) } }) { Text(t("اتصال وعرض الأدوات", "Connect & list tools"), color = Gold) }
                TextButton({ Store.mcpServers.removeAll { it.startsWith(s.first + "\t") }; Mcp.tools.remove(s.first); Store.saveRecipes() }) { Text("🗑", color = Gold) }
            }
        }
    }
    Row {
        TextButton({ preset = ""; addMcp = true }) { Text("+ MCP", color = Gold) }
        TextButton({ preset = "http://127.0.0.1:8797/mcp"; addMcp = true }) { Text("+ DS-Bot", color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الجلب…", "Fetching…")); setDiag(fetchTermuxTools(act)) } }) { Text(t("جلب أدوات من Termux", "Fetch Termux tools"), color = Gold) }
    }
}
