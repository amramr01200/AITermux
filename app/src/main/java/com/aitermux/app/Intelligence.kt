package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * الذكاء المكوَّن من المزودين فعلاً: للطلبات الصعبة يسأل عدة نماذج من مزودين مختلفين، ثم نموذج حكَم
 * يدمج الإجابات في إجابة واحدة — والنتيجة تُحفظ في الدماغ ليبدأ الطلب التالي أذكى.
 */
object Intelligence {

    private fun panel(task: String, n: Int = 3): List<Route> {
        val out = ArrayList<Route>()
        val seen = HashSet<String>()
        for (r in Router.candidates(task)) {
            if (!seen.add(r.p.id)) continue
            out.add(r)
            if (out.size >= n) break
        }
        return out
    }

    suspend fun council(act: MainActivity, goal: String, task: String = "reason"): String = withContext(Dispatchers.IO) {
        if (goal.isBlank()) return@withContext "✗ " + t("اكتب الطلب", "empty request")
        val rs = panel(task)
        if (rs.isEmpty()) return@withContext "✗ " + t("لا نماذج صالحة", "no usable model")
        val answers = ArrayList<Pair<String, String>>()
        for (r in rs) {
            val res = runCatching { callRoute(act, r.p, r.m, listOf(Msg("user", goal)), emptyList()) }.getOrNull() ?: continue
            res.onSuccess { if (it.isNotBlank()) answers.add((r.p.name + "/" + r.m) to it) }
        }
        if (answers.isEmpty()) return@withContext "✗ " + t("فشلت كل النماذج", "all models failed")
        if (answers.size == 1) {
            val a = answers[0]
            Memory.add("[council] " + goal.take(70), a.second.take(1200), a.first)
            return@withContext a.second
        }
        val prompt = StringBuilder()
        prompt.append(t("هذه إجابات عدة نماذج على الطلب نفسه. ادمجها في إجابة واحدة أفضل: صحّح الأخطاء، واحفظ كل ما هو صحيح، ولا تذكر أسماء النماذج.\n\n",
            "Several models answered the same request. Merge them into one better answer: fix mistakes, keep everything correct, do not mention model names.\n\n"))
        prompt.append(t("الطلب: ", "Request: ")).append(goal).append("\n\n")
        answers.forEachIndexed { i, a -> prompt.append("── ").append(i + 1).append(" (").append(a.first).append(") ──\n").append(a.second.take(3000)).append("\n\n") }
        val merged = autoCall(act, listOf(Msg("user", prompt.toString())), emptyList(), task).getOrElse { return@withContext answers[0].second }
        Memory.add("[council] " + goal.take(70), merged.take(1500), answers.joinToString(", ") { it.first })
        "🧠 " + t("مجلس ", "council of ") + answers.size + "\n\n" + merged
    }
}
