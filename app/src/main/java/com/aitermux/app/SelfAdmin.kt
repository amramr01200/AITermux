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

/**
 * The assistant manages the app's model list itself (add / remove providers, hide or restore models,
 * switch free-only, refresh lists) and runs big jobs with [expertTask]: a planner splits the goal into
 * steps with roles, each step runs with the best model for its role and full tool access, then the
 * results are combined into one answer.
 */

/** Model-list control: action = list | add | remove | hide | restore | free_only | refresh. */
suspend fun modelAdmin(act: MainActivity, args: JSONObject): String = withContext(Dispatchers.IO) {
    runCatching {
        val a = args.optString("action").lowercase().trim()
        when (a) {
            "list" -> Store.provs.joinToString("\n") { p ->
                p.name + " [" + p.kind + "] " + p.url + " — " + p.models.size + t(" نموذجاً", " models") +
                    (if (p.key.isNotBlank()) " (has key)" else "") + "\n  " +
                    p.models.joinToString(", ") { m -> m + (if (m in Store.hidden) " (hidden)" else "") }.take(900)
            }.ifBlank { "(no providers)" }
            "add" -> {
                val url = args.optString("url").trim()
                if (url.isBlank()) return@runCatching "error: url is required"
                val key = args.optString("key").trim()
                val name = args.optString("name").trim().ifBlank { Store.hostOf(url) }
                if (Store.provs.any { it.name.equals(name, true) }) return@runCatching "error: a provider named '$name' already exists"
                val p = Prov(uid(), name, url, key, args.optString("kind").ifBlank { "openai" }, emptyList())
                val ms = runCatching { Api.models(p) }.getOrNull() ?: emptyList()
                if (ms.isEmpty()) return@runCatching "error: no models answered from $url (check the URL and key)"
                Store.provs.add(p.copy(models = ms))
                Store.save()
                "✓ " + t("أُضيف المزوّد ", "Added provider ") + name + ": " + ms.size + t(" نموذجاً", " models") + "\n" + ms.take(20).joinToString(", ")
            }
            "remove" -> {
                val nm = args.optString("provider").trim()
                val hit = Store.provs.firstOrNull { it.name.equals(nm, true) } ?: return@runCatching "error: no provider named '$nm'"
                Store.provs.remove(hit); Store.save(); "✓ removed " + hit.name
            }
            "hide" -> {
                val req = args.optString("model").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (req.isEmpty()) return@runCatching "error: model is required"
                val done = ArrayList<String>()
                for (m in req) {
                    val real = Store.provs.flatMap { it.models }.firstOrNull { it.equals(m, true) }
                    if (real == null) continue
                    if (real !in Store.hidden) Store.hidden.add(real)
                    done.add(real)
                }
                if (done.isEmpty()) return@runCatching "error: none of those models is in a provider list"
                Store.save()
                "✓ hidden: " + done.joinToString(", ") + " (" + Store.hidden.size + " hidden in total)"
            }
            "restore" -> { val n = Store.hidden.size; Store.hidden.clear(); Store.save(); "✓ restored $n models" }
            "free_only" -> {
                val v = args.optString("value").lowercase()
                val on = v.isBlank() || v == "on" || v == "true" || v == "1"
                Store.routerFreeOnly = on
                Store.save()
                t("المجاني فقط: ", "Free only: ") + (if (on) "on" else "off")
            }
            "refresh" -> {
                val nm = args.optString("provider").trim()
                val hits = if (nm.isBlank()) Store.provs.toList() else Store.provs.filter { it.name.equals(nm, true) }
                if (hits.isEmpty()) return@runCatching "error: no provider matched"
                val sb = StringBuilder()
                for (p in hits) {
                    val ms = runCatching { Api.models(p) }.getOrNull() ?: emptyList()
                    if (ms.isNotEmpty()) {
                        val i = Store.provs.indexOfFirst { it.id == p.id }
                        if (i >= 0) Store.provs[i] = p.copy(models = ms)
                        sb.append("✓ ").append(p.name).append(": ").append(ms.size).append(t(" نموذجاً", " models")).append("\n")
                    } else sb.append("✗ ").append(p.name).append(t(": لا استجابة", ": no answer")).append("\n")
                }
                Store.save()
                sb.toString().trim()
            }
            else -> "error: unknown action; use list | add | remove | hide | restore | free_only | refresh"
        }
    }.getOrElse { "error: " + (it.message ?: "") }
}

private fun parsePlan(txt: String): List<Pair<String, String>> {
    val a = txt.indexOf('['); val b = txt.lastIndexOf(']')
    if (a < 0 || b <= a) return emptyList()
    val arr = runCatching { JSONArray(txt.substring(a, b + 1)) }.getOrNull() ?: return emptyList()
    val roles = setOf("code", "design", "reason", "translate", "summary", "chat")
    val out = ArrayList<Pair<String, String>>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val role = o.optString("role").lowercase().let { if (it in roles) it else "chat" }
        val g = o.optString("goal").ifBlank { o.optString("step") }
        if (g.isNotBlank()) out.add(role to g)
        if (out.size >= 5) break
    }
    return out
}

/** Plans a big goal, runs every step with the best model for its role (with tools), then combines the results. */
suspend fun expertTask(act: MainActivity, goal: String): String {
    if (goal.isBlank()) return "error: the goal is empty"
    val planner = "You are the planner of an AI assistant running on Android with tools (shell, files, web, security, mail). " +
        "Split the owner's goal into 2 to 5 concrete steps. For each step choose the role that fits it best: " +
        "code (programming), design (UI, visuals, media), reason (planning, analysis, math), translate, summary, chat. " +
        "Reply ONLY with a JSON array, nothing else: [{\"role\":\"...\",\"goal\":\"...\"}]"
    val planTxt = autoCall(act, listOf(Msg("user", planner + "\n\nOwner's goal: " + goal)), emptyList(), "reason")
        .getOrElse { return "error: " + (it.message ?: "") }
    val steps = parsePlan(planTxt).ifEmpty { listOf("chat" to goal) }
    val sb = StringBuilder()
    var ctx = ""
    for ((idx, st) in steps.withIndex()) {
        val msgs = listOf(Msg("user",
            t("الهدف الكلي: ", "Overall goal: ") + goal + "\n\n" +
                t("نتائج الخطوات السابقة: ", "Previous step results: ") + "\n" + ctx.take(4000) + "\n\n" +
                t("خطوتك ", "Your step ") + "(${idx + 1}/${steps.size}) — " + t("الدور: ", "role: ") + st.first + "\n" + st.second))
        val res = toolLoop(act, msgs) { m -> autoCall(act, m, emptyList(), st.first) }
        val out = res.getOrElse { "error: " + (it.message ?: "") }
        sb.append("### ").append(t("الخطوة ", "Step ")).append(idx + 1).append(" [").append(st.first).append("] ").append(st.second).append("\n")
            .append(out).append("\n\n")
        ctx += "\n[step ${idx + 1}] " + out.take(1500)
    }
    val fin = autoCall(act, listOf(Msg("user",
        "Owner's goal: " + goal + "\n\nWork already done by the assistant's steps:\n" + sb.toString().take(6000) +
            "\n\nWrite the final answer for the owner in one clear message: the key result, what was produced and where, and which tools produced it.")),
        emptyList(), "chat")
    val finTxt = fin.getOrElse { t("(لم تُكمَل الخلاصة: ", "(no final summary: ") + (it.message ?: "") + ")" }
    sb.append("---\n").append(finTxt)
    return sb.toString()
}

/** Settings card: the in-app browser engine. */
@Composable fun BrowserCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("تصفّح الويب والتفاعل مع المواقع", "Browse the web and interact with sites"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("محرّك متصفّح مدمج (WebView مع JavaScript يعمل): يفتح الصفحة كما يفتحها المتصفّح، يعيد العنوان والنص وأول 60 رابطاً، ويتيح تنفيذ JavaScript داخل الصفحة (نقر زر، تعبئة حقل، إرسال نموذج). للنموذج: web_browse {url} وweb_js {url, js}. هذا أقوى من web_fetch للصفحات الحديثة التي تُبنى بـ JavaScript، ومفيد لقراءة مستودعات GitHub وتتبّع الروابط والتسجيل في المواقع.",
        "A built-in browser engine (WebView with JavaScript enabled): it opens the page like a real browser, returns the title, the text and up to 60 links, and lets JavaScript run inside the page (click a button, fill a field, submit a form). For the model: web_browse {url} and web_js {url, js}. It is stronger than web_fetch on modern JavaScript pages, and useful for reading GitHub repos, following links and signing up on sites."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ فتح الصفحة…", "Opening the page…")); setDiag(webBrowse(act, "https://example.com")) } }) { Text(t("اختبار (example.com)", "Test (example.com)"), color = Gold) }
    }
}

/** Settings card: model control + expert jobs. */
@Composable fun SelfAdminCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("تدبير النماذج والمهام الخبيرة", "Model control and expert jobs"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("للنموذج: أداة model_admin — يضيف مزوّداً {name,url,key}، أو يخفي/يسترجع نماذج، أو يشغّل/يوقف «المجاني فقط»، أو يحدّث قوائم النماذج: يتحكّم في قائمة اختيار النموذج كما يشاء. وأداة expert_task {goal} — يخطّط لمهمة كبيرة (فيديو، موقع، برنامج، تقرير)، يقسّمها خطوات بأدوار (برمجة/تصميم/تفكير/ترجمة/تلخيص/محادثة)، ينفّذ كل خطوة بأفضل نموذج لدورها مع كل الأدوات، ثم يجمع النتائج في جواب واحد.",
        "For the model: model_admin — adds a provider {name,url,key}, hides or restores models, switches “free only”, refreshes model lists: it controls the model picker as it wishes. And expert_task {goal} — plans a big goal (video, site, program, report), splits it into steps with roles (code/design/reason/translate/summary/chat), runs each step with the best model for its role with every tool, then combines the results into one answer."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ تحديث قوائم النماذج…", "Refreshing model lists…")); setDiag(modelAdmin(act, JSONObject().put("action", "refresh"))) } }) { Text(t("تحديث قوائم النماذج", "Refresh model lists"), color = Gold) }
    }
    G(Store.provs.size.toString() + t(" مزوّداً · ", " providers · ") + Store.provs.sumOf { it.models.size } + t(" نموذجاً · مخفي: ", " models · hidden: ") + Store.hidden.size, 11)
}
