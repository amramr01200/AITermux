package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * الدماغ السحابي الحقيقي: كل مساحة تُسحب أولاً وتُدمج محلياً، وبعدها فقط تُرفع النسخة الموحدة —
 * فلا تُطمس مساحة فيها معرفة أكثر بنسخة محلية أصغر (هذا كان خطأ linkAllSpaces القديم).
 * المساحات: jsonblob + Supabase + مستودع GitHub خاص + Kaggle.
 */
object CloudMesh {

    fun status(): String {
        val sb = StringBuilder()
        sb.append("• jsonblob: ").append(spaces().size).append(" ").append(t("مساحة", "space(s)")).append("\n")
        sb.append("• Supabase: ").append(if (sbToken() != null) "✓" else "✗ " + t("سجّل الدخول", "sign in")).append("\n")
        sb.append("• GitHub: ").append(if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) "✓ " + Store.tokens["gh_repo"] else "✗ " + t("أضف رمزاً ومستودعاً", "add token + repo")).append("\n")
        sb.append("• Kaggle: ").append(if (Kaggle.ready()) "✓ " + Kaggle.dataset() else "✗ " + t("أضف kaggle.json", "add kaggle.json")).append("\n")
        sb.append("• ").append(t("ملاحظات محلية: ", "local notes: ")).append(Store.notes.size)
        return sb.toString()
    }

    suspend fun pullAll(): String = withContext(Dispatchers.IO) {
        val out = mutableListOf<String>()
        for (s in spaces()) out.add(runCatching { spacePull(s) }.getOrElse { "✗ " + s.name + ": " + (it.message ?: "") })
        if (sbToken() != null) out.add(runCatching { sbPullMemory() }.getOrElse { "✗ supabase: " + (it.message ?: "") })
        if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) out.add(runCatching { ghPull() }.getOrElse { "✗ github: " + (it.message ?: "") })
        out.add(runCatching { Kaggle.pull() }.getOrElse { "✗ kaggle: " + (it.message ?: "") })
        out.joinToString("\n")
    }

    suspend fun pushAll(): String = withContext(Dispatchers.IO) {
        val out = mutableListOf<String>()
        for (s in spaces()) out.add(runCatching { spacePush(s) }.getOrElse { "✗ " + s.name + ": " + (it.message ?: "") })
        if (sbToken() != null) out.add(runCatching { sbSync() }.getOrElse { "✗ supabase: " + (it.message ?: "") })
        if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) out.add(runCatching { ghPush() }.getOrElse { "✗ github: " + (it.message ?: "") })
        out.add(runCatching { Kaggle.push() }.getOrElse { "✗ kaggle: " + (it.message ?: "") })
        out.joinToString("\n")
    }

    suspend fun sync(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("=== ").append(t("سحب ودمج", "Pull & merge")).append(" ===\n").append(pullAll()).append("\n\n")
        sb.append("=== ").append(t("رفع النسخة الموحدة", "Push the merged brain")).append(" ===\n").append(pushAll())
        Store.tokens["mesh_last"] = System.currentTimeMillis().toString()
        Store.save()
        sb.toString()
    }

    /** النصف الناقص من sbSync: سحب جدول memory من Supabase إلى الملاحظات المحلية. */
    private fun sbPullMemory(): String {
        val tk = sbToken() ?: return "✗ " + t("سجّل الدخول أولاً", "Sign in first")
        val (c, b) = Api.callH("GET", sbUrl() + "/rest/v1/memory?select=title,body&limit=500",
            mapOf("apikey" to sbKey(), "Authorization" to "Bearer $tk", "Accept" to "application/json"))
        if (c !in 200..299) return "✗ memory HTTP $c: " + b.take(120)
        val a = runCatching { JSONArray(b) }.getOrNull() ?: return "✗ memory: bad json"
        var n = 0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val title = o.optString("title")
            if (title.isBlank()) continue
            if (Memory.all().none { it.title == title }) { Memory.add(title, o.optString("body"), "supabase"); n++ }
        }
        return "✓ supabase memory +$n"
    }

    /** مزامنة دورية والتطبيق مفتوح. */
    fun startAutoSync(act: MainActivity, minutes: Int = 15) {
        if (Store.tokens["mesh_auto"] == "0") return
        Store.appScope.launch {
            while (true) {
                delay(minutes.coerceIn(5, 720) * 60_000L)
                if (!Store.visible) continue
                runCatching { sync() }
            }
        }
    }
}
