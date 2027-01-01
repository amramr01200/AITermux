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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** One cloud space holding a copy of the brain: a JSON blob on jsonblob.com (or any URL that accepts GET/PUT JSON). */
data class Space(val id: String, val name: String, val url: String)

fun spaces(): List<Space> {
    val a = runCatching { JSONArray(Store.tokens["brain_spaces"] ?: "[]") }.getOrElse { JSONArray() }
    val out = ArrayList<Space>()
    for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        out.add(Space(o.optString("id", uid()), o.optString("name"), o.optString("url")))
    }
    return out
}

private fun saveSpaces(l: List<Space>) {
    val a = JSONArray()
    for (s in l) a.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url))
    Store.tokens["brain_spaces"] = a.toString()
    Store.save()
}

fun addSpace(name: String, url: String) {
    val u = url.trim()
    if (u.isBlank()) return
    val cur = spaces()
    if (cur.any { it.url == u }) return
    saveSpaces(cur + Space(uid(), name.ifBlank { "space ${cur.size + 1}" }, u))
}

fun removeSpace(id: String) { saveSpaces(spaces().filter { it.id != id }) }

private val brainHttp = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

private fun http(method: String, url: String, body: String?, headers: Map<String, String> = emptyMap()): Triple<Int, String, String> {
    val rb = Request.Builder().url(url)
    for ((k, v) in headers) rb.header(k, v)
    if (body != null) rb.method(method, body.toRequestBody("application/json".toMediaType()))
    else rb.method(method, "".toRequestBody("application/json".toMediaType()))
    brainHttp.newCall(rb.build()).execute().use { r ->
        val text = runCatching { r.body?.string() ?: "" }.getOrDefault("")
        return Triple(r.code, text, r.header("Location") ?: "")
    }
}

/** The brain snapshot: notes, recipes, task stats, inventory, plugins (skills) and model statistics. */
fun brainJson(): String {
    val o = JSONObject(snapshotJson())
    o.put("app", "aitermux").put("brain", 1)
    val sk = JSONArray()
    for (p in plugins()) sk.put(JSONObject().put("name", p.name).put("version", p.version).put("skill", p.skill))
    o.put("skills", sk)
    return o.toString()
}

/** Merges a brain snapshot from any space into the local store (only what is missing locally). */
fun mergeBrain(text: String): String {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return "bad json"
    var n = 0; var r = 0; var k = 0
    o.optJSONArray("notes")?.let { a ->
        for (i in 0 until a.length()) {
            val l = a.getString(i); val title = l.substringBefore('\u001F')
            if (Store.notes.none { it.startsWith(title + "\u001F") }) { Store.notes.add(l); n++ }
        }
    }
    o.optJSONArray("recipes")?.let { a ->
        for (i in 0 until a.length()) {
            val x = a.getJSONObject(i)
            if (Store.recipes.none { it.name.equals(x.optString("name"), true) }) {
                Store.recipes.add(Recipe(uid(), x.optString("name"), x.optString("install"), x.optString("start"), x.optInt("port"), x.optString("check"), x.optString("notes"))); r++
            }
        }
    }
    o.optJSONArray("skills")?.let { a ->
        for (i in 0 until a.length()) {
            val x = a.getJSONObject(i); val nm = x.optString("name")
            if (nm.isNotBlank() && plugins().none { it.name == nm }) { savePlugin(Plug(nm, x.optString("version", "1.0"), x.optString("skill"), "")); k++ }
        }
    }
    Store.saveRecipes()
    return "notes +$n, recipes +$r, skills +$k"
}

private fun linkSpace(name: String, url: String): String {
    saveSpaces(spaces() + Space(uid(), name.ifBlank { "space ${spaces().size + 1}" }, url))
    return "✓ " + t("أُنشئت مساحة سحابية ورُبطت: ", "Cloud space created and linked: ") + url
}

/** Creates a cloud space and links it on jsonblob.com (reports the HTTP error when the service refuses). */
suspend fun spaceCreate(name: String): String = withContext(Dispatchers.IO) {
    val errs = ArrayList<String>()
    runCatching {
        val (c, b, loc) = http("POST", "https://jsonblob.com/api/jsonBlob", brainJson(), mapOf("Accept" to "application/json"))
        if (c in 200..299) {
            var url = loc.trim()
            if (url.isBlank()) url = "https://jsonblob.com/api/jsonBlob/" + (Regex("api/jsonBlob/([0-9]+)").find(b)?.groupValues?.get(1) ?: "")
            if (url.startsWith("http") && !url.endsWith("/")) return@runCatching linkSpace(name, url)
            errs.add("jsonblob: bad url")
        } else errs.add("jsonblob HTTP $c")
    }.onFailure { errs.add("jsonblob: " + (it.message ?: "")) }

    "✗ " + t("تعذّر إنشاء مساحة سحابية: ", "Could not create a cloud space: ") + errs.joinToString(" · ")
}

suspend fun spacePush(s: Space): String = withContext(Dispatchers.IO) {
    runCatching {
        val hdr = mapOf("X-jsonblob" to "true")
        val (c, b, _) = http("PUT", s.url, brainJson(), hdr)
        if (c in 200..299) "✓ " + s.name else "✗ " + s.name + " HTTP $c " + b.take(80)
    }.getOrElse { "✗ " + s.name + ": " + (it.message ?: "") }
}

suspend fun spacePull(s: Space): String = withContext(Dispatchers.IO) {
    runCatching {
        val (c, b, _) = http("GET", s.url, null, mapOf("Accept" to "application/json"))
        if (c !in 200..299) return@runCatching "✗ " + s.name + " HTTP $c"
        "✓ " + s.name + " ← " + mergeBrain(b)
    }.getOrElse { "✗ " + s.name + ": " + (it.message ?: "") }
}

/** Pushes the brain to every linked space (jsonblob, Supabase, GitHub), then pulls and merges everything new. */
suspend fun brainSyncAll(): String {
    val out = mutableListOf<String>()
    for (s in spaces()) out.add(spacePush(s))
    if (sbToken() != null) out.add(runCatching { sbSync() }.getOrElse { "✗ supabase: " + (it.message ?: "") })
    if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) out.add(runCatching { ghPush() }.getOrElse { "✗ github: " + (it.message ?: "") })
    for (s in spaces()) out.add(spacePull(s))
    return if (out.isEmpty()) t("لا توجد مساحات بعد: أنشئ مساحة أو ربط Supabase/GitHub", "No spaces yet: create one or link Supabase/GitHub") else out.joinToString("\n")
}

private fun parseModelIds(b: String): List<String> {
    val a = runCatching { JSONArray(b) }.getOrNull() ?: return emptyList()
    val ids = ArrayList<String>()
    for (i in 0 until a.length()) {
        val o = a.opt(i)
        val id = when (o) {
            is String -> o
            is JSONObject -> o.optString("id").ifBlank { o.optString("name") }
            else -> ""
        }
        if (id.isNotBlank()) ids.add(id)
    }
    return ids.distinct().take(30)
}

/** Adds a keyless free provider (Pollinations) when it answers, and refreshes every provider that has a key. */
suspend fun autoSeedModels(): String = withContext(Dispatchers.IO) {
    val out = mutableListOf<String>()
    if (Store.provs.none { "pollinations" in it.url }) {
        val ids = runCatching {
            val (c, b) = Api.call("GET", "https://text.pollinations.ai/models")
            if (c != 200) emptyList() else parseModelIds(b)
        }.getOrDefault(emptyList())
        if (ids.isNotEmpty()) {
            Store.provs.add(Prov(uid(), "Pollinations (بلا مفتاح)", "https://text.pollinations.ai/openai", "", "openai", ids, emptyList(), false, ""))
            out.add("✓ Pollinations: ${ids.size} " + t("نموذج", "models"))
        }
    }
    for (p in Store.provs.toList()) {
        if (p.key.isBlank() || !p.url.startsWith("http")) continue
        val ms = runCatching { Api.models(p) }.getOrNull() ?: continue
        val i = Store.provs.indexOfFirst { it.id == p.id }
        if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
    }
    Store.save()
    out.joinToString("\n").ifBlank { "–" }
}

/** Settings card: linked cloud brain spaces, sync-all, and auto model seeding. */
@Composable fun BrainCard(act: MainActivity, setDiag: (String) -> Unit) {
    var spUrl by remember { mutableStateOf("") }
    var spName by remember { mutableStateOf("") }
    G(t("الدماغ السحابي (مساحات مترابطة)", "Cloud brain (linked spaces)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("كل مساحة تحفظ نسخة من عقله: الملاحظات والوصفات والمهارات وإحصاءات النماذج — ثم تُدمج محلياً عند السحب. «إنشاء مساحة تلقائية» يُنشئ مساحة على jsonblob.com (مجانية) ويربطها فوراً؛ ويمكنك إضافة عدة مساحات ولصق روابطها، وتُربط تلقائياً مع Supabase وGitHub عند تسجيل الدخول إليهما.",
        "Each space keeps a copy of its brain — notes, recipes, skills and model statistics — merged back locally on pull. “Create a space automatically” makes a free jsonblob.com space and links it at once; you can add several spaces and paste their URLs, and they sync together with Supabase and GitHub when signed in."), 12)
    spaces().forEach { s ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            G("☁ " + s.name + " — " + s.url, 11, modifier = Modifier.weight(1f))
            TextButton({ removeSpace(s.id) }) { Text("🗑", color = Gold) }
        }
    }
    F(t("اسم مساحة جديدة (اختياري)", "New space name (optional)"), spName) { spName = it }
    F(t("أو رابط مساحة jsonblob موجودة", "or URL of an existing jsonblob space"), spUrl) { spUrl = it }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ إنشاء مساحة سحابية…", "Creating a cloud space…")); setDiag(spaceCreate(spName.trim())) } }) { Text(t("إنشاء مساحة تلقائية", "Create space automatically"), color = Gold) }
        TextButton({ addSpace(spName.trim(), spUrl.trim()); spUrl = ""; setDiag(t("أُضيفت المساحة", "Space added")) }) { Text(t("إضافة الرابط", "Add URL"), color = Gold) }
    }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ المزامنة الشاملة…", "Syncing everything…")); setDiag(brainSyncAll()) } }) { Text(t("مزامنة الكل (رفع ثم دمج)", "Sync all (push then merge)"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ جلب النماذج تلقائياً…", "Seeding models automatically…")); setDiag(autoSeedModels()) } }) { Text(t("جلب النماذج تلقائياً", "Auto-add models"), color = Gold) }
    }
    CloudBrainCards(act, setDiag)
}
