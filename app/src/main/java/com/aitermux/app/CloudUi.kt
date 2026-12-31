package com.aitermux

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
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
                TextButton({ Store.appScope.launch { setDiag(if (r.start.isBlank()) t("جارٍ الفحص والتثبيت…", "Checking and installing…") else t("جارٍ التشغيل…", "Starting…")); setDiag(runRecipe(act, r, "start")) } }) { Text(t("تشغيل", "Start"), color = Gold) }
                TextButton({ Store.appScope.launch { setDiag(runRecipe(act, r, "check")) } }) { Text(t("فحص", "Check"), color = Gold) }
                TextButton({ Store.recipes.remove(r); Store.saveRecipes() }) { Text("🗑", color = Gold) }
            }
        }
    }
    Row {
        TextButton({
            val add = (reRecipes() + raptorRecipe() + moreRecipes() + secRecipes()).filter { n -> Store.recipes.none { it.name == n.name } }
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
        GBtn(t("إنشاء حساب تلقائياً بالبريد المؤقت (مهمل)", "Auto sign-up via the temporary inbox (mohmol)")) { keep(); Store.appScope.launch { setDiag(t("جارٍ إنشاء الحساب وانتظار رسالة التأكيد… (أبقِ شاشة البريد المؤقت مفتوحة)", "Creating the account and waiting for the confirmation e-mail… (keep the temp-inbox screen open)")); setDiag(sbSignupWithMail(act)) } }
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
            val u = normalizeMcpUrl(v[1])
            if (v[0].isNotBlank() && u != null) {
                Store.mcpServers.removeAll { it.startsWith(v[0].trim() + "\t") }
                Store.mcpServers.add(v[0].trim().replace('\t', ' ') + "\t" + u + "\t" + v[2].trim()); Store.saveRecipes()
                Store.appScope.launch { setDiag(Mcp.refresh(v[0].trim())) }
            } else Toast.makeText(act, t("رابط غير صالح — أدخل http://host:port/path", "Invalid URL — enter http://host:port/path"), Toast.LENGTH_LONG).show()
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

/** Settings card: memory spaces (Supabase + a private GitHub repo) and self-learning. */
@Composable fun StorageCard(act: MainActivity, setDiag: (String) -> Unit) {
    var ghTok by remember { mutableStateOf(Store.tokens["gh_token"] ?: "") }
    var ghRepo by remember { mutableStateOf(Store.tokens["gh_repo"] ?: "") }
    G(t("مساحات الذاكرة والتعلّم", "Memory spaces & learning"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("«🧠 الذكاء الموحد» في قائمة النماذج هو مساعدك الشخصي: يختار أفضل نموذج لكل طلب، ويعرف التطبيق كله، ويستخدم الأدوات والويب وملفاتك (بموافقتك)، ويتذكر. تُحفظ الذاكرة في Supabase، وتستطيع إضافة مساحة ثانية: مستودع GitHub خاص تملكه.", "“🧠 Unified AI” in the model list is your personal assistant: it picks the best model per request, knows the whole app, uses tools, the web and your files (with your approval), and remembers. Memory lives in Supabase, and you can add a second space: a private GitHub repo you own."), 12)
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("حفظ تلقائي للتجارب الناجحة (برمجة، تصميم، تفكير، أدوات)", "Auto-save successful experiences (code, design, reasoning, tools)"), 13, modifier = Modifier.weight(1f))
        Switch(Store.autoLearn, { Store.autoLearn = it; Store.tokens["auto_learn"] = if (it) "1" else "0"; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    F(t("رمز GitHub (صلاحية repo)", "GitHub token (repo scope)"), ghTok) { ghTok = it }
    F(t("المستودع الخاص owner/name", "Private repo owner/name"), ghRepo) { ghRepo = it }
    fun keep() { Store.tokens["gh_token"] = ghTok.trim(); Store.tokens["gh_repo"] = ghRepo.trim(); Store.save() }
    Row {
        TextButton({ keep(); Store.appScope.launch { setDiag(t("جارٍ الرفع…", "Uploading…")); setDiag(ghPush()) } }) { Text(t("رفع إلى GitHub", "Push to GitHub"), color = Gold) }
        TextButton({ keep(); Store.appScope.launch { setDiag(t("جارٍ الاسترجاع…", "Restoring…")); setDiag(ghPull()) } }) { Text(t("استرجاع", "Restore"), color = Gold) }
        TextButton({ keep(); Store.appScope.launch { setDiag(t("جارٍ المزامنة…", "Syncing…")); setDiag(sbSync() + "\n" + ghPush()) } }) { Text(t("مزامنة الكل", "Sync all"), color = Gold) }
    }
}

/** Settings card: run RAPTOR's standalone (no-Docker) security scan on a path, with a mandatory confirmation. */
@Composable fun RaptorCard(act: MainActivity, setDiag: (String) -> Unit) {
    var path by remember { mutableStateOf(Store.tokens["raptor_path"] ?: "") }
    G(t("RAPTOR (فحص أمني)", "RAPTOR (security scan)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("أداة فحص وتحليل أمني هجومي/دفاعي خارجية (MIT). تعمل هنا بوضعها المستقل بلا Docker وبلا Claude Code، داخل Ubuntu، وتستخدم نماذجك عبر FreeLLMAPI. ثقيلة وبطيئة على الهاتف، ولاستخدامها فقط على شيفرة تملكها أو مصرَّح لك باختبارها. كل تشغيل يحتاج موافقتك.", "External offensive/defensive security scanner (MIT). Runs here in its standalone mode, no Docker, no Claude Code, inside Ubuntu, using your models via FreeLLMAPI. Heavy and slow on a phone; only for code you own or are authorised to test. Every run needs your approval."), 12)
    GBtn(t("تثبيت / تحديث", "Install / update"), Modifier.padding(top = 4.dp)) {
        if (Store.recipes.none { it.name == "RAPTOR (standalone)" }) { Store.recipes.add(raptorRecipe()); Store.saveRecipes() }
        Store.appScope.launch { setDiag(t("جارٍ التثبيت… قد يستغرق دقائق", "Installing… may take minutes")); setDiag(runRecipe(act, Store.recipes.first { it.name == "RAPTOR (standalone)" }, "install")) }
    }
    F(t("المسار داخل Termux (مثل ~/project)", "Path inside Termux (e.g. ~/project)"), path) { path = it; Store.tokens["raptor_path"] = it; Store.save() }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الفحص السريع…", "Quick scan…")); setDiag(runRaptor(act, "scan", path)) } }) { Text(t("فحص سريع (Semgrep)", "Quick scan (Semgrep)"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الفحص الكامل… قد يستغرق وقتاً طويلاً", "Full scan… may take a long time")); setDiag(runRaptor(act, "agentic", path)) } }) { Text(t("فحص كامل مع تحقق النماذج", "Full scan + LLM validation"), color = Gold) }
    }
}

/** Settings card: the owner's todo list, and plugins (user-authored skills + slash commands, imported from GitHub). */
@Composable fun TodosPluginsCard(act: MainActivity, setDiag: (String) -> Unit) {
    var newTodo by remember { mutableStateOf("") }
    var pluginRepo by remember { mutableStateOf("") }
    var addPlugin by remember { mutableStateOf(false) }
    var addSlash by remember { mutableStateOf(false) }
    if (addPlugin) Ask(t("إضافة إضافة (مهارة)", "Add a plugin (skill)"),
        listOf(t("الاسم", "Name") to "", t("الإصدار", "Version") to "1.0", t("المهارة: كيف يستخدم النموذج الأداة", "Skill: how the model should use the tool") to "", t("الأداة المرتبطة (اسم وصفة أو خادم MCP، اختياري)", "Linked tool (recipe or MCP server name, optional)") to ""),
        { v -> addPlugin = false; if (v[0].isNotBlank()) savePlugin(Plug(v[0].trim(), v[1].trim().ifBlank { "1.0" }, v[2].trim(), v[3].trim())) }, { addPlugin = false })
    if (addSlash) Ask(t("إضافة أمر /", "Add a / command"),
        listOf(t("الاسم (بلا /)", "Name (without /)") to "", t("القالب ({text} = ما بعد الأمر)", "Template ({text} = what follows the command)") to ""),
        { v -> addSlash = false; if (v[0].isNotBlank()) { Store.slashCmds[v[0].trim().removePrefix("/")] = v[1]; Store.saveRecipes() } }, { addSlash = false })

    G(t("المهام", "Todos"), 17, true, Gold, Modifier.padding(top = 16.dp))
    F(t("مهمة جديدة", "New task"), newTodo) { newTodo = it }
    GBtn(t("إضافة", "Add"), Modifier.padding(top = 4.dp)) { if (newTodo.isNotBlank()) { addTodo(newTodo); newTodo = "" } }
    todos().forEach { td ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (td.done) "☑" else "☐", color = Gold, modifier = Modifier.clickable { toggleTodo(td.id) }.padding(end = 8.dp))
            G(td.text, 14, color = if (td.done) Gold.copy(alpha = .5f) else Color.White, modifier = Modifier.weight(1f))
            TextButton({ removeTodo(td.id) }) { Text("🗑", color = Gold) }
        }
    }

    G(t("الإضافات وأوامر /", "Plugins & / commands"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("الإضافة مهارة تعلّم النموذج كيف يستخدم أداة موجودة (وصفة أو خادم MCP). اكتب «/plu الاسم» في الدردشة لاستخدامها، أو عرّف أمر / خاصاً بك يستبدل نصاً جاهزاً. اكتب «/» وحدها لرؤية القائمة.", "A plugin is a skill that teaches the model to use an existing tool (recipe or MCP server). Type “/plu name” in chat to use it, or define your own / command that expands to ready-made text. Type “/” alone to see the list."), 12)
    Row {
        TextButton({ addPlugin = true }) { Text("+ " + t("إضافة", "Plugin"), color = Gold) }
        TextButton({ addSlash = true }) { Text("+ /" + t("أمر", "command"), color = Gold) }
        TextButton({ setDiag(slashHelp()) }) { Text(t("عرض القائمة", "Show list"), color = Gold) }
    }
    plugins().forEach { p -> G("🧩 /plu " + p.name + " (v" + p.version + ")" + (if (p.tool.isNotBlank()) " → " + p.tool else ""), 13) }
    Store.slashCmds.keys.sorted().forEach { k -> G("/" + k, 13) }
    F(t("مستودع GitHub للمهارات (owner/repo)", "GitHub skill repository (owner/repo)"), pluginRepo) { pluginRepo = it }
    G(t("يصلح لأي مستودع Skills حقيقي (Claude Code، OpenCode، ClawHub...) بملفات SKILL.md في أي مكان منه، وأيضاً لصيغة JSON المخصصة عندنا (plugins/*.json). يستورد النصوص فقط، لا يشغّل أي كود أو خادم.", "Works for any real Skills repo (Claude Code, OpenCode, ClawHub...) with SKILL.md files anywhere in it, and also our own plugins/*.json format. Imports text only — never runs any code or server."), 11)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ البحث عن SKILL.md…", "Scanning for SKILL.md…")); setDiag(importSkillRepo(pluginRepo)) } }) { Text(t("استيراد مهارات (SKILL.md)", "Import skills (SKILL.md)"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الاستيراد…", "Importing…")); setDiag(importPluginRepo(pluginRepo)) } }) { Text(t("استيراد JSON", "Import JSON"), color = Gold) }
    }
}

/** Settings card: wireless ADB pair/connect (Android 11+), for your own devices only. */
@Composable fun AdbCard(act: MainActivity, setDiag: (String) -> Unit) {
    var pairAddr by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connAddr by remember { mutableStateOf("") }
    G(t("ADB (تصحيح لاسلكي)", "ADB (wireless debugging)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("من إعدادات أندرويد ← خيارات المطور ← تصحيح الأخطاء اللاسلكي: افتح «إقران جهاز برمز QR أو رمز الإقران»، وستظهر عنواناً ورمزاً. استخدمهما هنا مرة واحدة، ثم استخدم عنوان الاتصال الظاهر أعلى تلك الشاشة في كل مرة.", "From Android Settings → Developer options → Wireless debugging: open “Pair device with pairing code”, which shows an address and a code. Use them here once, then use the connect address shown at the top of that screen each time."), 12)
    GBtn(t("تثبيت أداة adb", "Install adb tool"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { setDiag(runRecipe(act, Store.recipes.firstOrNull { it.name.startsWith("android-tools") } ?: adbRecipe().also { Store.recipes.add(it); Store.saveRecipes() }, "install")) } }
    F(t("عنوان الإقران (IP:منفذ)", "Pairing address (IP:port)"), pairAddr) { pairAddr = it }
    F(t("رمز الإقران", "Pairing code"), pairCode) { pairCode = it }
    GBtn(t("إقران", "Pair"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { setDiag(t("جارٍ الإقران…", "Pairing…")); setDiag(adbPair(act, pairAddr, pairCode)) } }
    F(t("عنوان الاتصال (IP:منفذ)", "Connect address (IP:port)"), connAddr) { connAddr = it }
    Row {
        TextButton({ Store.appScope.launch { setDiag(adbConnect(act, connAddr)) } }) { Text(t("اتصال", "Connect"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(adbDevices(act)) } }) { Text(t("الأجهزة المتصلة", "Connected devices"), color = Gold) }
    }
}

/** Settings card: Appearance — a separate section from general Settings, with accent color and text size (AntiGem-style split). */
@Composable fun AppearanceCard() {
    val scale = UiState.zoom
    G(t("المظهر", "Appearance"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("لون التمييز وحجم النص، منفصلان عن بقية الإعدادات.", "Accent color and text size, kept separate from the rest of Settings."), 12)
    FlowRow3()
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("حجم النص: ", "Text size: ") + "%.0f%%".format(scale * 100), 14, modifier = Modifier.weight(1f))
        TextButton({ UiState.zoom = (UiState.zoom - 0.1f).coerceAtLeast(0.8f) }) { Text("−", color = Gold) }
        TextButton({ UiState.zoom = (UiState.zoom + 0.1f).coerceAtMost(1.6f) }) { Text("+", color = Gold) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable private fun FlowRow3() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ACCENTS.keys.forEach { name ->
            val c = ACCENTS.getValue(name)
            val on = Store.tokens["accent"] == name || (Store.tokens["accent"] == null && name == "gold")
            Box(Modifier.size(34.dp).clip(CircleShape).background(c).border(if (on) 3.dp else 1.dp, if (on) Color.White else Color.Black, CircleShape)
                .clickable { Store.tokens["accent"] = name; Store.save(); applyAccent(name) })
        }
    }
}

/** Lets the owner add/remove extra keys for one provider; all of them are tried automatically and rotated when one
 * runs out of quota, is unpaid, or becomes invalid — the next working key is used without any extra steps. */
@Composable fun KeysDialog(p: Prov, onClose: () -> Unit) {
    var newKey by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, containerColor = Sf,
        title = { G(t("مفاتيح ", "Keys for ") + p.name, 17, true, Gold) },
        text = {
            Column {
                G(t("أضف أكثر من مفتاح لهذا المزود. عند نفاذ صلاحية أحدها (أو رفضه) ينتقل التطبيق تلقائياً للمفتاح التالي دون أن تفعل شيئاً.", "Add more than one key for this provider. When one runs out (or is rejected), the app moves to the next one automatically — nothing for you to do."), 12)
                KeyPool.all(p).forEachIndexed { ix, k ->
                    val cool = KeyPool.isCool(p, k)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        G((if (ix == 0) t("الأساسي: ", "Main: ") else t("إضافي: ", "Extra: ")) + k.take(6) + "…" + k.takeLast(4) + (if (cool) "  ⏳" else "  ✓"), 13, modifier = Modifier.weight(1f))
                        if (ix > 0) TextButton({ KeyPool.remove(p, k) }) { Text("🗑", color = Gold) }
                    }
                }
                F(t("مفتاح جديد", "New key"), newKey) { newKey = it }
            }
        },
        confirmButton = { TextButton({ if (newKey.isNotBlank()) { KeyPool.add(p, newKey); newKey = "" } }) { Text(t("إضافة", "Add"), color = Gold) } },
        dismissButton = { TextButton(onClose) { Text(t("إغلاق", "Close"), color = Gold) } })
}
