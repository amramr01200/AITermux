package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

const val SB_DEFAULT_URL = "https://rfijihdhsceefoyhuyer.supabase.co"
const val SB_DEFAULT_KEY = "sb_publishable_p6SaNiMzo-EnLDJ1l5mpvg_80y-vCRL"

fun sbUrl(): String = (Store.tokens["sb_url"] ?: SB_DEFAULT_URL).trim().trimEnd('/').removeSuffix("/rest/v1")
fun sbKey(): String = (Store.tokens["sb_key"] ?: SB_DEFAULT_KEY).trim()

private fun baseHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> =
    mapOf("apikey" to sbKey(), "Content-Type" to "application/json") + extra

private fun saveSession(body: String): Boolean {
    val j = runCatching { JSONObject(body) }.getOrNull() ?: return false
    val at = j.optString("access_token")
    if (at.isBlank()) return false
    Store.tokens["sb_access"] = at
    Store.tokens["sb_refresh"] = j.optString("refresh_token")
    Store.tokens["sb_exp"] = (System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000 - 60000).toString()
    Store.save()
    return true
}

/** Sign up / sign in with e-mail + password (Supabase Auth). Row-level security then protects every row. */
suspend fun sbAuth(email: String, pass: String, signup: Boolean): String = withContext(Dispatchers.IO) {
    runCatching {
        Store.tokens["sb_email"] = email
        val body = JSONObject().put("email", email).put("password", pass).toString()
        val url = if (signup) sbUrl() + "/auth/v1/signup" else sbUrl() + "/auth/v1/token?grant_type=password"
        val (code, resp) = Api.callH("POST", url, baseHeaders(), body)
        if (code !in 200..299) "✗ HTTP $code: " + resp.take(200)
        else if (saveSession(resp)) "✓ " + t("تم الدخول", "Signed in")
        else "✓ " + t("تم إنشاء الحساب. إن طُلب تأكيد البريد فأكّده ثم سجّل الدخول.", "Account created. If e-mail confirmation is required, confirm it then sign in.")
    }.getOrElse { "✗ " + (it.message ?: "") }
}

/** A valid access token (refreshed when expired) or null. */
fun sbToken(): String? {
    val at = Store.tokens["sb_access"] ?: return null
    val exp = Store.tokens["sb_exp"]?.toLongOrNull() ?: 0L
    if (System.currentTimeMillis() < exp) return at
    val rt = Store.tokens["sb_refresh"] ?: return null
    val (code, resp) = runCatching { Api.callH("POST", sbUrl() + "/auth/v1/token?grant_type=refresh_token", baseHeaders(), JSONObject().put("refresh_token", rt).toString()) }.getOrNull() ?: return null
    return if (code in 200..299 && saveSession(resp)) Store.tokens["sb_access"] else null
}

private fun authed(extra: Map<String, String> = emptyMap()): Map<String, String>? {
    val tk = sbToken() ?: return null
    return baseHeaders(mapOf("Authorization" to "Bearer $tk") + extra)
}

private fun upsert(table: String, rows: JSONArray, conflict: String): String {
    if (rows.length() == 0) return "–"
    val h = authed(mapOf("Prefer" to "resolution=merge-duplicates,return=minimal")) ?: return "✗ " + t("سجّل الدخول أولاً", "Sign in first")
    val (code, resp) = Api.callH("POST", sbUrl() + "/rest/v1/$table?on_conflict=$conflict", h, rows.toString())
    return if (code in 200..299) "✓ $table (${rows.length()})" else "✗ $table HTTP $code: " + resp.take(160)
}

/** Pushes recipes, model statistics and the command log to Supabase, and pulls recipes saved there. */
suspend fun sbSync(): String = withContext(Dispatchers.IO) {
    runCatching {
        if (sbToken() == null) return@runCatching "✗ " + t("سجّل الدخول أولاً", "Sign in first")
        val out = mutableListOf<String>()
        val rec = JSONArray()
        for (r in Store.recipes) rec.put(JSONObject().put("name", r.name).put("install", r.install).put("start", r.start).put("port", r.port).put("check_cmd", r.check).put("notes", r.notes))
        out.add(upsert("recipes", rec, "user_id,name"))
        val st = JSONArray()
        for ((k, ts) in Store.okAt) {
            val pid = k.substringBefore('|'); val m = k.substringAfter('|')
            val pn = Store.provs.firstOrNull { it.id == pid }?.name ?: continue
            st.put(JSONObject().put("model_key", pn + "|" + m).put("provider", pn).put("model", m)
                .put("ok_count", Store.routeOk[k] ?: 1).put("fail_count", Store.routeFail[k] ?: 0)
                .put("last_ok", java.time.Instant.ofEpochMilli(ts).toString()))
        }
        out.add(upsert("model_stats", st, "user_id,model_key"))
        val ts = JSONArray()
        for ((k, v) in Store.taskStats) {
            val p = k.split('|', limit = 3)
            if (p.size < 3) continue
            val pn = Store.provs.firstOrNull { it.id == p[1] }?.name ?: continue
            val n = v.split(',')
            ts.put(JSONObject().put("task", p[0]).put("model_key", pn + "|" + p[2]).put("ok_count", n.getOrNull(0)?.toIntOrNull() ?: 0)
                .put("fail_count", n.getOrNull(1)?.toIntOrNull() ?: 0).put("avg_ms", n.getOrNull(2)?.toLongOrNull() ?: 0L))
        }
        out.add(upsert("task_stats", ts, "user_id,task,model_key"))
        val mem = JSONArray()
        for (n in Memory.all()) mem.put(JSONObject().put("kind", "method").put("title", n.title).put("body", n.body + (if (n.source.isNotBlank()) "\n\nSource: " + n.source else "")))
        out.add(upsert("memory", mem, "user_id,title"))
        val h = authed() ?: return@runCatching "✗ " + t("سجّل الدخول أولاً", "Sign in first")
        val runs = JSONArray()
        for (l in Store.cmdLog.takeLast(50)) {
            val p = l.split('\t')
            runs.put(JSONObject().put("ts", java.time.Instant.ofEpochMilli(p[0].toLongOrNull() ?: 0L).toString()).put("exit_code", p.getOrNull(1)?.toIntOrNull() ?: 0).put("cmd", p.getOrElse(2) { "" }).put("output", p.getOrElse(3) { "" }))
        }
        if (runs.length() > 0) {
            val (c, r) = Api.callH("POST", sbUrl() + "/rest/v1/runs", baseHeaders(mapOf("Authorization" to (h["Authorization"] ?: ""), "Prefer" to "return=minimal")), runs.toString())
            out.add(if (c in 200..299) "✓ runs (${runs.length()})" else "✗ runs HTTP $c: " + r.take(120))
        }
        val (gc, gb) = Api.callH("GET", sbUrl() + "/rest/v1/recipes?select=name,install,start,port,check_cmd,notes", h)
        if (gc in 200..299) {
            val arr = JSONArray(gb); var added = 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (Store.recipes.none { it.name == o.optString("name") }) {
                    Store.recipes.add(Recipe(uid(), o.optString("name"), o.optString("install"), o.optString("start"), o.optInt("port"), o.optString("check_cmd"), o.optString("notes"))); added++
                }
            }
            if (added > 0) Store.saveRecipes()
            out.add("↓ recipes +$added")
        } else out.add("✗ recipes HTTP $gc")
        out.joinToString("\n")
    }.getOrElse { "✗ " + (it.message ?: "") }
}

val SB_SCHEMA = """
create table if not exists public.recipes (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name text not null, install text, start text, port int, check_cmd text, notes text,
  updated_at timestamptz default now(), unique (user_id, name));
create table if not exists public.runs (
  id bigserial primary key,
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  ts timestamptz default now(), cmd text, exit_code int, output text);
create table if not exists public.model_stats (
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  model_key text not null, provider text, model text,
  ok_count int default 0, fail_count int default 0, last_ok timestamptz, last_error text,
  updated_at timestamptz default now(), primary key (user_id, model_key));
create table if not exists public.memory (
  id bigserial primary key,
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  kind text, title text, body text, tags text[], created_at timestamptz default now(), unique (user_id, title));
create table if not exists public.task_stats (
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  task text not null, model_key text not null, ok_count int default 0, fail_count int default 0, avg_ms bigint default 0,
  updated_at timestamptz default now(), primary key (user_id, task, model_key));
alter table public.task_stats enable row level security;
drop policy if exists "own task stats" on public.task_stats;
create policy "own task stats" on public.task_stats for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
do $$ begin
  alter table public.memory add constraint memory_user_title_key unique (user_id, title);
exception when duplicate_object or duplicate_table then null; end $$;
alter table public.recipes enable row level security;
alter table public.runs enable row level security;
alter table public.model_stats enable row level security;
alter table public.memory enable row level security;
drop policy if exists "own recipes" on public.recipes;
create policy "own recipes" on public.recipes for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
drop policy if exists "own runs" on public.runs;
create policy "own runs" on public.runs for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
drop policy if exists "own stats" on public.model_stats;
create policy "own stats" on public.model_stats for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
drop policy if exists "own memory" on public.memory;
create policy "own memory" on public.memory for all using (auth.uid() = user_id) with check (auth.uid() = user_id);
""".trimIndent()

/** Creates a Supabase account with the mohmol.org temporary address, then waits for its confirmation e-mail and signs in. */
suspend fun sbSignupWithMail(act: MainActivity): String = withContext(Dispatchers.IO) {
    val mail = TempMail.address.value.ifBlank { Store.tokens["mail_address"] ?: "" }.trim()
    if (mail.isBlank() || "@" !in mail) return@withContext "✗ " + t("افتح شاشة «البريد المؤقت» وأنشئ عنواناً أولاً ثم أعد المحاولة", "Open the “Temp inbox” screen and create an address first, then retry")
    val pass = Store.tokens["sb_mail_pass"]?.takeIf { it.length >= 10 } ?: (uid() + uid().uppercase() + "Aa1!")
    Store.tokens["sb_mail_pass"] = pass
    Store.tokens["sb_email"] = mail
    Store.save()
    val reg = sbAuth(mail, pass, true)
    if (reg.startsWith("✗")) return@withContext reg
    val linkRx = Regex("https?://[^\\s\"'<>)\\]]+")
    for (i in 1..20) {
        delay(3000)
        val l = linkRx.findAll(TempMail.pageText.value).map { it.value.trimEnd('.', ',') }
            .firstOrNull { ("verify" in it || "confirm" in it || "token=" in it) && "mohmol.org" !in it } ?: continue
        runCatching { Api.call("GET", l) }
        val login = sbAuth(mail, pass, false)
        return@withContext if (login.startsWith("✓")) "✓ " + t("أُنشئ الحساب وتأكّد البريد ودخلت تلقائياً: ", "Account created, e-mail confirmed and signed in automatically: ") + mail
        else login + "\n" + t("(افتح الرابط يدوياً إن لم ينجح الدخول: ", "(open the link manually if sign-in fails: ") + l + ")"
    }
    "✓ " + t("أُنشئ الحساب: ", "Account created: ") + mail + " / " + pass + "\n" +
        t("لم تصل رسالة التأكيد خلال دقيقة؛ إن كان التأكيد مطلوباً فانتظرها في شاشة البريد المؤقت ثم أعد المحاولة.", "No confirmation e-mail within a minute; if confirmation is required, wait for it in the temp-inbox screen and retry.")
}

/** Searches GitHub for skill repositories and imports their SKILL.md files as plugins. */
suspend fun learnSkillsFromGithub(query: String, limit: Int = 3): String = withContext(Dispatchers.IO) {
    runCatching {
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val (c, b) = Api.callH("GET", "https://api.github.com/search/repositories?q=$q&sort=stars&per_page=${limit.coerceIn(1, 5)}",
            mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "AITermux"))
        if (c !in 200..299) return@runCatching "✗ GitHub HTTP $c"
        val arr = JSONObject(b).optJSONArray("items") ?: JSONArray()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val full = arr.getJSONObject(i).optString("full_name")
            if (full.isBlank()) continue
            out.add("• " + full + " → " + importSkillRepo(full))
        }
        if (out.isEmpty()) "✗ " + t("لا نتائج", "no results") else out.joinToString("\n")
    }.getOrElse { "✗ " + (it.message ?: "") }
}
