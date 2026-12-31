package com.aitermux

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** Settings cards: Termux setup, Claude-BugHunter, and direct links to FreeLLMAPI / OmniRoute. */
@Composable fun SetupCards(act: MainActivity, setDiag: (String) -> Unit) {
    var email by remember { mutableStateOf(Store.tokens["fl_email"] ?: "") }
    var pass by remember { mutableStateOf(Store.tokens["fl_pass"] ?: "") }
    var omni by remember { mutableStateOf(Store.tokens["omni_token"] ?: "") }
    var addItem by remember { mutableStateOf(false) }
    var bootLogOpen by remember { mutableStateOf(false) }
    var bootSaved by remember { mutableStateOf("") }
    var bootRev by remember { mutableStateOf(0) }
    val bootLines = remember(bootRev) { BootLog.lines.toList() }
    if (addItem) Ask(t("إضافة أداة أو سكربت إلى التجهيز", "Add a tool or script to the setup"),
        listOf(t("الاسم", "Name") to "", t("أمر التثبيت", "Install command") to "", t("أمر الفحص (اختياري)", "Check command (optional)") to ""),
        { v ->
            addItem = false
            if (v[0].isNotBlank() && v[1].isNotBlank()) {
                Store.setupCustom.add(v[0].trim().replace('\t', ' ') + "\t" + v[1].trim().replace('\t', ' ') + "\t" + v[2].trim().replace('\t', ' '))
                Store.saveSetup()
                Toast.makeText(act, "✓", Toast.LENGTH_SHORT).show()
            }
        }, { addItem = false })

    G(t("تجهيز Termux (الحزم والأدوات)", "Termux setup (packages & tools)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("تلقائي بالكامل: تثبيت وجلب وتشغيل كل شيء عند فتح التطبيق", "Fully automatic: install, fetch and start everything on app launch"), 13, modifier = Modifier.weight(1f))
        Switch(Store.autoSetupAll, { Store.autoSetupAll = it; Store.saveSetup() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("تهيئة تلقائية كاملة: تثبيت أدوات الهندسة العكسية والأمان وKali وتشغيل النماذج والخدمات وإنشاء مساحة سحابية عند كل تشغيل", "Full auto-bootstrap: install reverse-engineering, security and Kali tools, start models and services, create a cloud space on every launch"), 13, modifier = Modifier.weight(1f))
        Switch(Store.autoBoot, { Store.autoBoot = it; Store.autoBootOn = it; Store.saveRecipes() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    GBtn(t("نفّذ الآن (تثبيت + جلب + تشغيل)", "Run now (install + fetch + start)"), Modifier.padding(top = 4.dp)) {
        Store.appScope.launch {
            setDiag(t("جارٍ التنفيذ الكامل…", "Running the full pipeline…"))
            runSetup(act, "missing"); installBugHunter(act); fetchTermuxTools(act); startAllRecipes(act)
            setDiag(autoBootstrap(act, true).also { bootRev++ }.lines().takeLast(40).joinToString("\n"))
        }
    }
    GBtn(t("شغّل التهيئة التلقائية الآن (أدوات + Kali + نماذج + مساحة سحابية)", "Run the auto-bootstrap now (tools + Kali + models + cloud space)"), Modifier.padding(top = 4.dp)) {
        Store.appScope.launch {
            setDiag(t("جارٍ التهيئة التلقائية… قد تستغرق دقائق في أول مرة", "Auto-bootstrap running… may take minutes the first time"))
            autoBootstrap(act, true).also { bootRev++ }
            setDiag(t("انتهت التهيئة التلقائية. اضغط «عرض السجل الكامل» للتفاصيل.", "Auto-bootstrap finished. Press “Show full log” for details."))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ إعادة تشغيل التهيئة التلقائية من الصفر…", "Re-running the auto-bootstrap from scratch…"))
                BootLog.clear()
                autoBootstrap(act, true).also { bootRev++ }
                setDiag(t("انتهت إعادة التهيئة التلقائية — اضغط «عرض السجل الكامل».", "Auto-bootstrap re-run finished — press “Show full log”."))
            }
        }) { Text(t("🔁 إعادة تشغيل التهيئة التلقائية", "🔁 Re-run the auto-bootstrap"), color = Gold) }
        TextButton({ bootLogOpen = true }) { Text(t("📜 عرض السجل الكامل", "📜 Show full log"), color = Gold) }
        TextButton({
            val (f, pub) = saveBootLogFile(act)
            val p = if (pub.isNotBlank()) pub else f.absolutePath
            bootSaved = t("✓ حُفظ السجل في: ", "✓ Log saved to: ") + p
            setDiag(bootSaved)
        }) { Text(t("💾 حفظ السجل", "💾 Save log"), color = Gold) }
    }
    if (bootLines.isNotEmpty()) {
        G(t("آخر تهيئة تلقائية (آخر 12 سطرًا):", "Last auto-bootstrap (last 12 lines):"), 12, true, Gold, Modifier.padding(top = 6.dp))
        bootLines.takeLast(12).forEach { G(it, 11) }
    }
    if (bootLogOpen) {
        AlertDialog(onDismissRequest = { bootLogOpen = false }, containerColor = Sf,
            title = { G(t("سجل التهيئة التلقائية الكامل (", "Full auto-bootstrap log (") + bootLines.size + ")", 17, true, Gold) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({
                            val (f, pub) = saveBootLogFile(act)
                            val p = if (pub.isNotBlank()) pub else f.absolutePath
                            bootSaved = t("✓ حُفظ السجل في: ", "✓ Log saved to: ") + p
                        }) { Text(t("💾 حفظ في التخزين", "💾 Save to storage"), color = Gold) }
                        TextButton({ shareBootLog(act) }) { Text(t("📤 مشاركة", "📤 Share"), color = Gold) }
                    }
                    if (bootSaved.isNotBlank()) G(bootSaved, 11, color = Gold, modifier = Modifier.padding(bottom = 4.dp))
                    if (bootLines.isEmpty()) G(t("السجل فارغ — شغّل التهيئة التلقائية أولًا.", "The log is empty — run the auto-bootstrap first."), 13)
                    else SelectionContainer {
                        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                            bootLines.toList().forEach { G(it, 12) }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ bootLogOpen = false }) { Text(t("إغلاق", "Close"), color = Gold) } })
    }
    val okN = Store.setup.values.count { it.startsWith("ok") }
    val failN = Store.setup.values.count { it.startsWith("fail") }
    G("✓ $okN · ✗ $failN · " + t("من", "of") + " " + (SETUP_ITEMS.size + Store.setupCustom.size), 14, color = Gold)
    if (vpnActive(act)) G("⚠ " + t("VPN مفعّل: أوقفه أثناء التثبيت والتحديث ثم أعد تشغيله.", "VPN is on: turn it off while installing/updating, then turn it back on."), 12)
    if (Store.setupRunning) G("⏳ " + t("جارٍ التثبيت داخل Termux… يمكنك مغادرة الشاشة.", "Installing inside Termux… you can leave this screen."), 13)
    G(t("الحالة محفوظة في ملف منفصل (setup.json) ونسخة في ‎~/.aitermux/manifest.json، فلا يُعاد التثبيت كل مرة.", "State is kept in a separate file (setup.json) and a copy in ~/.aitermux/manifest.json, so nothing is reinstalled each time."), 11)
    GBtn(t("تثبيت الناقص الآن", "Install missing now"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { runSetup(act, "missing") } }
    GBtn(t("تحديث كل الأدوات", "Update all tools"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { runSetup(act, "update") } }
    GBtn("+ " + t("أداة أو سكربت", "Tool or script"), Modifier.padding(top = 4.dp)) { addItem = true }
    Store.setup.entries.filter { it.value.startsWith("fail") }.forEach { e -> G("✗ " + e.key + ": " + e.value.substringAfter('|').take(120), 12) }

    val bh = Store.bundles["bughunter"]?.split('|', limit = 3)
    var ocJson by remember { mutableStateOf("") }
    G("OpenCode: " + t("إضافة مزود بصيغة JSON", "add a provider by JSON"), 16, true, Gold, Modifier.padding(top = 12.dp))
    G(t("الصق كتلة المزود كما تُنشَر في وثائق أي أداة متوافقة مع OpenCode (NPM provider)، وضع مفتاحك الفعلي الجديد في apiKey. يُدمَج مع إعدادات OpenCode الحالية دون حذف أي مزود آخر.", "Paste the provider block from any OpenCode-compatible tool's docs, with your own fresh apiKey. It is merged into OpenCode's existing config without removing any other provider."), 12)
    GBtn(t("قالب Jarvis AI (بلا مفتاح)", "Jarvis AI template (no key)"), Modifier.padding(top = 4.dp)) { ocJson = JARVIS_TEMPLATE }
    F(t("JSON المزود", "Provider JSON"), ocJson) { ocJson = it }
    GBtn(t("دمج مع إعدادات OpenCode", "Merge into OpenCode config"), Modifier.padding(top = 4.dp)) {
        Store.appScope.launch { setDiag(t("جارٍ الدمج…", "Merging…")); setDiag(opencodeAddProviderJson(act, ocJson)) }
    }
    var ocId by remember { mutableStateOf("jarvis") }
    var ocKey2 by remember { mutableStateOf("") }
    G(t("مفتاح إضافي لنفس المزود (تبديل تلقائي عند نفاذ أحدهما):", "Another key for the same provider (auto-switch when one runs out):"), 12, modifier = Modifier.padding(top = 8.dp))
    F(t("معرّف المزود (مثل jarvis)", "Provider id (e.g. jarvis)"), ocId) { ocId = it }
    F(t("المفتاح الإضافي الجديد", "New extra key"), ocKey2) { ocKey2 = it }
    GBtn(t("إضافة كمفتاح إضافي تلقائي", "Add as an automatic extra key"), Modifier.padding(top = 4.dp)) {
        Store.appScope.launch { setDiag(t("جارٍ الإضافة…", "Adding…")); setDiag(opencodeAddExtraKey(act, ocId.trim(), ocKey2.trim())); ocKey2 = "" }
    }
    G("Claude-BugHunter", 16, true, Gold, Modifier.padding(top = 12.dp))
    G(when {
        bh == null -> t("◌ لم تُثبَّت بعد", "◌ Not installed yet")
        bh[0] == "ok" -> t("✓ مثبّتة (", "✓ Installed (") + bh.getOrElse(2) { "" } + ")"
        bh[0] == "run" -> t("⏳ جارٍ التثبيت…", "⏳ Installing…")
        else -> "✗ " + bh.getOrElse(2) { "" }
    }, 12, color = Gold)
    G(t("تُنسخ المهارات إلى ‎~/.claude/skills داخل Ubuntu ويقرأها OpenCode. أوامر /plugin تعمل داخل Claude Code فقط. لاستخدام الأهداف المصرّح بها فقط.", "Skills are copied to ~/.claude/skills inside Ubuntu, read by OpenCode. /plugin commands only work inside Claude Code. For authorized targets only."), 11)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ التثبيت… قد يستغرق دقائق", "Installing… may take minutes")); setDiag(installBugHunter(act)) } }) { Text(t("تثبيت / تحديث", "Install / update"), color = Gold) }
        TextButton({ runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/elementalsouls/Claude-BugHunter"))) } }) { Text(t("الصفحة", "Page"), color = Gold) }
    }

    G(t("ربط مباشر بـ FreeLLMAPI", "Direct link to FreeLLMAPI"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("أدخل بريد وكلمة مرور حسابك في لوحة FreeLLMAPI (تُحفظ على الجهاز فقط). يجلب التطبيق المفتاح الموحد تلقائياً، ويضيف مفاتيح مزوديك إلى قائمته، وكل مزود جديد تضيفه بعد ذلك يُضاف إليه تلقائياً.", "Enter your FreeLLMAPI dashboard email and password (kept on the device only). The app fetches the unified key, adds your provider keys to its list, and every provider you add later is pushed automatically."), 12)
    F(t("البريد", "Email"), email) { email = it }
    F(t("كلمة المرور", "Password"), pass) { pass = it }
    GBtn(t("دخول وجلب المفتاح الموحد", "Login & fetch unified key"), Modifier.padding(top = 4.dp)) {
        Store.appScope.launch { setDiag(t("جارٍ…", "Working…")); setDiag(flSync(act, email.trim(), pass)) }
    }
    GBtn(t("إضافة مفاتيح المكتبة إلى FreeLLMAPI", "Push library keys into FreeLLMAPI"), Modifier.padding(top = 4.dp)) {
        Store.tokens["fl_email"] = email.trim(); Store.tokens["fl_pass"] = pass; Store.save()
        Store.appScope.launch { setDiag(t("جارٍ…", "Working…")); setDiag(flPush(act)) }
    }

    G(t("ربط مباشر بـ OmniRoute", "Direct link to OmniRoute"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("أنشئ في لوحة OmniRoute: الإعدادات ← Access Tokens رمزاً بصلاحية write، والصقه هنا. يُضاف كل مزود جديد إليه تلقائياً.", "In the OmniRoute dashboard create an Access Token with write scope (Settings → Access Tokens) and paste it here. Every new provider is then pushed to it automatically."), 12)
    F("oma_live_…", omni) { omni = it }
    GBtn(t("إضافة مفاتيح المكتبة إلى OmniRoute", "Push library keys into OmniRoute"), Modifier.padding(top = 4.dp)) {
        Store.tokens["omni_token"] = omni.trim(); Store.save()
        Store.appScope.launch { setDiag(t("جارٍ…", "Working…")); setDiag(omniPush(act)) }
    }
    GBtn(t("فتح لوحة OmniRoute", "Open OmniRoute dashboard"), Modifier.padding(top = 4.dp)) { runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:20128"))) } }
}
