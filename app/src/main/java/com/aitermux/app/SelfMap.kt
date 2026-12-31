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

/**
 * The assistant's self-map: everything it can really use, taken from the app itself at run time —
 * the built-in tool catalogue (the same text the model receives), the shell commands present in the
 * active environment, installed toolchains, saved recipes, and rules for combining them into code.
 */

/** Lines of the built-in tool catalogue; parsed from the very prompt the model receives (one source of truth). */
fun toolCatalogLines(): List<String> = toolsPrompt().lines().filter { it.startsWith("- ") }

/** Shell commands available: toybox applets of Android's sh in the built-in environment, \$PREFIX/bin in Termux. */
private suspend fun envCommands(act: MainActivity): String {
    val cmd = if (Env.useBuiltin(act)) "ls /system/bin /system/xbin /vendor/bin 2>/dev/null | sort -u | tr '\\n' ' '"
    else "ls \$PREFIX/bin 2>/dev/null | sed 's/-[0-9.]*\$//' | sort -u | tr '\\n' ' '"
    val x = runCatching { Termux.execWait(act, cmd, 60000) }.getOrNull() ?: return ""
    return x.second.replace(Regex("\\s+"), " ").trim().take(4000)
}

/** Languages, compilers and helpers that actually exist in the active environment, with their first version line. */
private suspend fun toolchains(act: MainActivity): String {
    val cmd = "for b in python3 python node npm npx clang gcc make cmake git curl wget pkg go jq ffmpeg sqlite3 openssl; do " +
        "command -v \$b >/dev/null 2>&1 && printf '%s | %s\\n' \$b \"\$(\$b --version 2>&1 | head -n 1 | cut -c1-70)\"; done"
    val x = runCatching { Termux.execWait(act, cmd, 90000) }.getOrNull() ?: return ""
    return x.second.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").take(2500)
}

/** Full capability map as text: tools, commands, toolchains, recipes, and how to chain them. */
suspend fun capabilitiesText(act: MainActivity): String = withContext(Dispatchers.IO) {
    val tools = toolCatalogLines()
    val env = envCommands(act)
    val tc = toolchains(act)
    val sb = StringBuilder()
    sb.append(t("خريطة القدرات — كل ما أستطيع استخدامه فعلياً الآن", "Capabilities map — everything I can really use right now")).append("\n\n")
    sb.append(t("البيئة النشطة: ", "Active environment: ")).append(Env.activeName(act)).append("\n\n")
    sb.append("## ").append(t("الأدوات المدمجة", "Built-in tools")).append(" (").append(tools.size).append(")\n")
    tools.forEach { sb.append(it).append("\n") }
    sb.append("\n## ").append(t("أوامر الصدفة المتاحة", "Shell commands available")).append("\n")
    sb.append(env.ifBlank { t("(تعذّر القراءة)", "(could not read)") }).append("\n")
    sb.append("\n## ").append(t("سلاسل الأدوات (لغة/مترجم/أداة)", "Toolchains (language/compiler/tool)")).append("\n")
    sb.append(tc.ifBlank { t("(لا شيء مُكتشف)", "(none detected)") }).append("\n")
    sb.append("\n## ").append(t("وصفات محفوظة", "Saved recipes")).append("\n")
    sb.append(Store.recipes.joinToString("\n") { r ->
        r.name + (if (r.port > 0) " :" + r.port else "") + (if (r.notes.isNotBlank()) " — " + r.notes.replace("\n", " ").take(90) else "")
    }.ifBlank { "(none)" })
    sb.append("\n\n## ").append(t("كيف أكتب كوداً بدقة بهذه الأمور", "How to write precise code with these")).append("\n")
    sb.append(t(
        "1) اختر الأداة/الأمر من القائمة أعلاه فقط ولا تفترض أمراً غير موجود. 2) نفّذ بـ termux_run في البيئة النشطة واقرأ الخرج قبل الخطوة التالية. 3) اكتب الملف بـ write_file ثم شغّله وتحقّق، أو اقرأه بـ read_file. 4) لدمج أدوات: خطوة واحدة لكل استدعاء مع حفظ مخرج كل خطوة. 5) عند الحاجة لنموذج أقوى استخدم ask_model.",
        "1) Pick the tool/command only from the list above and never assume a missing one. 2) Run it with termux_run in the active environment and read the output before the next step. 3) Write files with write_file, run them and verify, or read them back with read_file. 4) To chain tools: one call per step, keeping each step's output. 5) Delegate to a stronger model with ask_model when needed."))
    sb.toString()
}

/** Settings card: generate and show the capability map. */
@Composable fun SelfMapCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("خريطة قدراتي (يتعرّف على أدواته وأوامره)", "My capability map (learns its own tools and commands)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("تُبنى الخريطة من التطبيق نفسه وقت التشغيل: كل أدوات التطبيق المدمجة (من نص الموجّه ذاته)، أوامر الصدفة الموجودة فعلاً في البيئة النشطة (toybox داخل التطبيق أو \$PREFIX/bin في Termux)، سلاسل الأدوات المثبّتة (python/node/clang/git…) بإصداراتها، والوصفات المحفوظة — مع قواعد دمجها لكتابة كود بدقة. زر «توليد الخريطة» يعرضها، والنموذج يطلبها بأداة capabilities قبل كتابة أي كود.",
        "The map is built from the app itself at run time: every built-in tool (parsed from the very tool prompt), the shell commands that really exist in the active environment (toybox inside the app, or \$PREFIX/bin in Termux), installed toolchains (python/node/clang/git…) with their versions, and the saved recipes — plus the rules for chaining them to write precise code. “Generate map” shows it; the model requests it with the capabilities tool before writing any code."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ توليد خريطة القدرات…", "Generating the capability map…")); setDiag(capabilitiesText(act)) } }) { Text(t("توليد الخريطة", "Generate map"), color = Gold) }
    }
    G(t("+ termux_run · write_file · security_scan · artex_api · check_updates · capabilities …", "+ termux_run · write_file · security_scan · artex_api · check_updates · capabilities …"), 11)
}
