package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * ARTEX client: the self-hosted multi-agent pentest platform (Go binary + PostgreSQL + Docker; it cannot run inside
 * Termux — you run it on a server/VPS and the app talks to its HTTP API with your token).
 * https://github.com/BaaRai/ARTEX
 */
const val ARTEX_DEFAULT_URL = "http://127.0.0.1:8787"
const val ARTEX_REPO_URL = "https://github.com/BaaRai/ARTEX"

fun artexUrl(): String = (Store.tokens["artex_url"] ?: ARTEX_DEFAULT_URL).trim().trimEnd('/')
fun artexToken(): String = (Store.tokens["artex_token"] ?: "").trim()

private val artexHttp = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()

/** Calls any ARTEX API endpoint with the saved URL/token. GET or any method with an optional JSON body. */
suspend fun artexApi(method: String, path: String, body: String = ""): String = withContext(Dispatchers.IO) {
    runCatching {
        val m = method.uppercase().trim().ifBlank { "GET" }
        val p0 = path.trim()
        val p = if (p0.startsWith("http")) p0 else artexUrl() + (if (p0.startsWith("/")) p0 else "/" + p0)
        val rb = Request.Builder().url(p).header("Accept", "application/json")
        if (artexToken().isNotBlank()) rb.header("Authorization", "Bearer " + artexToken())
        if (m == "GET") rb.get() else rb.method(m, body.ifBlank { "{}" }.toRequestBody("application/json".toMediaType()))
        artexHttp.newCall(rb.build()).execute().use { r ->
            val text = runCatching { r.body?.string() ?: "" }.getOrDefault("")
            "HTTP " + r.code + "\n" + text.take(4000)
        }
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Logs in to ARTEX (POST /api/auth/login with JSON username/password) and saves the returned JWT as the token. */
suspend fun artexLogin(username: String, password: String): String = withContext(Dispatchers.IO) {
    runCatching {
        if (username.isBlank() || password.isBlank()) return@runCatching "✗ " + t("أدخل اسم المستخدم وكلمة المرور أولاً", "Enter the username and password first")
        val body = org.json.JSONObject().put("username", username.trim()).put("password", password).toString()
        val rb = Request.Builder().url(artexUrl() + "/api/auth/login").header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
        artexHttp.newCall(rb.build()).execute().use { r ->
            val text = runCatching { r.body?.string() ?: "" }.getOrDefault("")
            if (r.code !in 200..299) return@runCatching "✗ HTTP ${r.code}: " + text.take(200)
            val j = runCatching { org.json.JSONObject(text) }.getOrNull()
            val tok = (j?.optString("token") ?: "").ifBlank { j?.optString("access_token") ?: "" }.ifBlank { j?.optString("jwt") ?: "" }
            if (tok.isBlank()) return@runCatching "✗ " + t("لم أجد توكن في الرد: ", "no token in the response: ") + text.take(160)
            Store.tokens["artex_token"] = tok
            Store.tokens["artex_user"] = username.trim()
            Store.save()
            "✓ " + t("تم تسجيل الدخول إلى ARTEX وحُفظ الرمز", "Logged in to ARTEX and saved the token")
        }
    }.getOrElse { "✗ " + (it.message ?: "") }
}

/** Asks the owner before any non-GET ARTEX request (creating a task, starting a retest, changing a finding…). */
suspend fun allowArtex(method: String, path: String, body: String): Boolean {
    if (method.uppercase().trim().ifBlank { "GET" } == "GET") return true
    val d = kotlinx.coroutines.CompletableDeferred<Boolean>()
    Store.confirm = Pair(t("طلب على ARTEX: ", "ARTEX request: ") + method.uppercase() + " " + path + (if (body.isNotBlank()) "\n" + body.take(600) else ""), d)
    val ok = kotlinx.coroutines.withTimeoutOrNull(120000) { d.await() } ?: false
    Store.confirm = null
    return ok
}

/** Built-in skill (plugin "artex") that teaches the model how to use ARTEX and the app's own tools together. */
const val ARTEX_SKILL = """# استخدام ARTEX مع AI+Termux

ARTEX منصة اختبار اختراق ذاتية متعددة الوكلاء (Go + PostgreSQL + Docker، لوحة ويب على المنفذ 8787). لا تعمل داخل Termux لأنها تحتاج Docker؛ شغّلها على خادم/VPS ثم صِل التطبيق بها:
1. على الخادم: git clone https://github.com/BaaRai/ARTEX.git && cd ARTEX && cp .env.example .env (اضبط POSTGRES_PASSWORD وARTEX_RUNNER_TOKEN)، ثم docker compose build artex artex-runner && docker compose --profile build-only build artex-worker artex-egress-proxy && docker compose up -d
2. افتح http://<الخادم>:8787 وسجّل الدخول برمز الإعداد: docker compose logs artex | grep "Setup token".
3. من System → LLM أضف ملفاً لنموذج OpenAI-compatible (مفتاح مزودك أو Ollama محلي)، ثم أنشئ رمز API واحفظه في التطبيق: الإعدادات ← ARTEX.
4. واجهة ARTEX الحقيقية (يتطلب Authorization: Bearer <JWT> من /api/auth/login أو من اللوحة):
   - GET /api/health — فحص الحياة
   - GET /api/tasks (و?company_id=) · GET /api/tasks/{id}
   - GET /api/companies
   - GET /api/exploration/findings · GET /api/exploration/findings/{id}
   - GET /api/exploration/findings/{id}/retests · GET /api/exploration/findings/retests/active
   - GET /api/tasks/{id}/coverage/frontier (وأيضاً تغطية/حدود/سجل الخروج/تقرير المهمة كما تستدعيها أدوات MCP أدناه)
   - POST /api/tasks — إنشاء مهمة (أرسل JSON: الهدف/الوصف وcompany_ids إن وُجدت، واجعل turbo:false لتبقى الموافقات اليدوية)
   - أدوات MCP المكافئة في ARTEX: artex_health, artex_list_companies, artex_list_tasks, artex_get_task, artex_list_findings, artex_get_task_coverage, artex_get_task_frontier, artex_get_task_egress, artex_get_task_report, artex_list_finding_retests, artex_list_active_retests, artex_create_task, artex_start_finding_retest, artex_set_finding_status
   في هذا التطبيق تُستدعى بأداة artex_api {method, path, body}؛ ابدأ بـ GET /api/health ثم GET /api/tasks، وإن أعادت الخدمة 400/401/404 فاقرأ نص الخطأ وصحّح الطلب. أي طلب غير GET يحتاج تأكيد المالك قبل إرساله.

القواعد: استخدم ARTEX فقط على أهداف تملكها أو لديك تصريح كتابي بفحصها. لا توسّع النطاق تلقائياً. كل مهمة/فحص يُطلب تأكيد المالك أولاً، واذكر دائماً المصادر والأدلة من نتائج ARTEX دون اختراع نتائج.

How to work with your tools: decide the goal, then call exactly ONE tool per reply as JSON {"tool":"...","args":{...}}; read its result; repeat as needed; finally give a clear answer that says which tools you used. Prefer: termux_run for shell in the active environment, write_file/read_file for files, web_fetch/web_search for the web, skill_learn to grow skills, security_scan for authorised scans, artex_api for the ARTEX platform, memory_save for durable notes, ask_model to delegate to another model."""

/** Registers the built-in "artex" skill once (usable via "/plu artex"). */
fun ensureArtexSkill() {
    if (plugins().any { it.name == "artex" }) return
    savePlugin(Plug("artex", "1.0", ARTEX_SKILL, "artex_api"))
}

/** Settings card: ARTEX server URL/token, connection test, open the panel, install the skill. */
@Composable fun ArtexCard(act: MainActivity, setDiag: (String) -> Unit) {
    var url by remember { mutableStateOf(Store.tokens["artex_url"] ?: ARTEX_DEFAULT_URL) }
    var tok by remember { mutableStateOf(Store.tokens["artex_token"] ?: "") }
    var user by remember { mutableStateOf(Store.tokens["artex_user"] ?: "") }
    var pass by remember { mutableStateOf("") }
    G("ARTEX — " + t("منصة اختبار اختراق ذاتية", "self-hosted autonomous pentest platform"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("ARTEX (Go + PostgreSQL + Docker، لوحة على المنفذ 8787): مخطط يوزّع المهام ووكلاء يشغّلون أدوات حقيقية ويكتبون النتائج في مخططين مترابطين، مع أدلة طلب/استجابة. لا تعمل داخل Termux (تحتاج Docker)؛ شغّلها على خادم/VPS ثم أدخل الرابط ورمز API هنا. التطبيق يكلّمها بأداة artex_api، والمهارة المدمجة «artex» تشرح للنموذج طريقة الاستخدام والأدوات.",
        "ARTEX (Go + PostgreSQL + Docker, panel on port 8787): a planner splits goals, workers run real tools and write results into two linked graphs with request/response evidence. It cannot run inside Termux (needs Docker); run it on a server/VPS, then enter its URL and API token here. The app talks to it with the artex_api tool and the built-in “artex” skill teaches the model how to use it and its tools."), 12)
    F(t("رابط خادم ARTEX", "ARTEX server URL"), url) { url = it }
    F(t("رمز API", "API token"), tok, pw = true) { tok = it }
    F(t("اسم مستخدم ARTEX (اختياري: لجلب الرمز آلياً)", "ARTEX username (optional: to get the token automatically)"), user) { user = it }
    F(t("كلمة المرور", "Password"), pass, pw = true) { pass = it }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ تسجيل الدخول…", "Logging in…")); setDiag(artexLogin(user, pass)); pass = "" } }) { Text(t("دخول (يحفظ الرمز)", "Log in (saves token)"), color = Gold) }
        TextButton({
            Store.tokens["artex_url"] = url.trim(); Store.tokens["artex_token"] = tok.trim(); Store.save(); ensureArtexSkill()
            setDiag(t("✓ حُفظت الإعدادات وأُضيفت مهارة artex — اكتب /plu artex في الدردشة.", "✓ Saved and the artex skill is installed — type /plu artex in chat."))
        }) { Text(t("حفظ", "Save"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ فحص الاتصال…", "Checking connection…")); setDiag(artexApi("GET", "/api/tasks")) } }) { Text(t("فحص الاتصال", "Test connection"), color = Gold) }
        TextButton({ runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.trim().ifBlank { ARTEX_DEFAULT_URL }))) } }) { Text(t("فتح اللوحة", "Open panel"), color = Gold) }
        TextButton({ runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ARTEX_REPO_URL))) } }) { Text(t("المستودع", "Repository"), color = Gold) }
    }
    G(t("للأهداف التي تملكها أو لديك تصريح بفحصها فقط. كل مهمة تُطلب موافقتك عليها عبر أداة artex_api.", "Only targets you own or are authorised to test. Every task needs your approval through the artex_api tool."), 11)
}
