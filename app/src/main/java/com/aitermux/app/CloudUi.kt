package com.aitermux

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
        TextButton({ addRecipe = true }) { Text("+ " + t("وصفة", "Recipe"), color = Gold) }
        TextButton({ setDiag(if (Store.cmdLog.isEmpty()) t("السجل فارغ", "Log is empty") else Store.cmdLog.takeLast(30).reversed().joinToString("\n") { l -> val p = l.split('\t'); (if (p.getOrNull(1) == "0") "✓ " else "✗ ") + p.getOrElse(2) { "" } }) }) { Text(t("سجل الأوامر", "Command log"), color = Gold) }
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
